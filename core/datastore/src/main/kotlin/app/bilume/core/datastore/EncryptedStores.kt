package app.bilume.core.datastore

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import app.bilume.core.network.CookieStore
import app.bilume.core.network.CookieStoreSnapshot
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.StoredCookie
import app.bilume.core.network.WbiKeyStore
import app.bilume.core.network.WbiKeys
import java.io.File
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * 加密持久化的 [CookieStore]（SEC-01、AUTH-02）。
 *
 * 首次读取时从加密文件加载一次，之后只访问内存快照。[writeAll] 同步更新内存并原子写盘，
 * 供登出、恢复等关键路径使用；[writeAllDeferred] 立即更新内存，在短窗口内合并后台写盘，
 * 避免 OkHttp 请求线程同步执行 Keystore 加解密与 fsync。[flush] 立即写盘待写入快照。
 * 解密或解析失败时删除损坏文件并降级为空；写盘失败时保留内存状态，不抛出异常。
 */
class EncryptedCookieStore(
    file: File,
    cipher: SecretCipher,
    private val writeDebounceMs: Long = DEFAULT_WRITE_DEBOUNCE_MS,
    scheduler: ScheduledExecutorService? = null,
    deleteFile: (File) -> Boolean = { it.delete() },
) : CookieStore {
    private val blobStore = EncryptedBlobStore(file, cipher, deleteFile)
    private val scheduler = scheduler ?: sharedCookieScheduler
    private val stateLock = Any()
    private val ioLock = Any()
    private var loaded = false
    private var cache: List<StoredCookie> = emptyList()
    private var dirty = false
    private var scheduled = false
    private var versionCounter: Long = 0L

    override val version: Long get() = synchronized(stateLock) { versionCounter }

    override fun readAll(): List<StoredCookie> = synchronized(stateLock) {
        ensureLoadedLocked()
        cache.toList()
    }

    override fun snapshot(): CookieStoreSnapshot = synchronized(stateLock) {
        ensureLoadedLocked()
        CookieStoreSnapshot(cache.toList(), versionCounter)
    }

    override fun writeAll(cookies: List<StoredCookie>) {
        synchronized(ioLock) {
            val snapshot = cookies.toList()
            synchronized(stateLock) {
                loaded = true
                cache = snapshot
                dirty = false
                versionCounter++
            }
            val persisted = persist(snapshot)
            if (!persisted) {
                synchronized(stateLock) {
                    dirty = true
                    scheduleLocked()
                }
            }
        }
    }

    override fun writeAllDeferred(cookies: List<StoredCookie>) {
        synchronized(stateLock) {
            loaded = true
            cache = cookies.toList()
            dirty = true
            versionCounter++
            scheduleLocked()
        }
    }

    override fun updateDeferred(
        transform: (List<StoredCookie>) -> List<StoredCookie>,
    ): CookieStoreSnapshot = synchronized(stateLock) {
        ensureLoadedLocked()
        val current = cache.toList()
        val next = transform(current).toList()
        if (next == current) {
            return CookieStoreSnapshot(current, versionCounter)
        }
        cache = next
        dirty = true
        versionCounter++
        scheduleLocked()
        CookieStoreSnapshot(next, versionCounter)
    }

    override fun flush() {
        synchronized(ioLock) {
            val snapshot = synchronized(stateLock) {
                if (!dirty) return
                dirty = false
                cache
            }
            val persisted = persist(snapshot)
            if (!persisted) {
                synchronized(stateLock) {
                    dirty = true
                    scheduleLocked()
                }
            }
        }
    }

    fun clear() {
        writeAll(emptyList())
    }

    private fun scheduleLocked() {
        if (scheduled) return
        scheduled = true
        try {
            scheduler.schedule(::runScheduledPersist, writeDebounceMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            scheduled = false
        }
    }

    private fun runScheduledPersist() {
        synchronized(ioLock) {
            val snapshot = synchronized(stateLock) {
                scheduled = false
                if (!dirty) return
                dirty = false
                cache
            }
            val persisted = persist(snapshot)
            if (!persisted) {
                synchronized(stateLock) {
                    dirty = true
                    scheduleLocked()
                }
            }
        }
    }

    private fun persist(snapshot: List<StoredCookie>): Boolean {
        if (snapshot.isEmpty()) {
            return blobStore.clear()
        }
        return blobStore.write(CookieSnapshotCodec.encode(snapshot).toByteArray(Charsets.UTF_8))
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val bytes = blobStore.read()
        if (bytes == null) {
            if (blobStore.hasResidue()) {
                dirty = true
                scheduleLocked()
            }
            return
        }
        val decoded = CookieSnapshotCodec.decode(bytes.toString(Charsets.UTF_8))
        if (decoded == null) {
            if (!blobStore.clear()) {
                dirty = true
                scheduleLocked()
            }
            cache = emptyList()
        } else {
            cache = decoded
        }
    }

    companion object {
        const val FILE_NAME = KeystoreAesGcmCipher.FILE_COOKIES
        const val DEFAULT_WRITE_DEBOUNCE_MS = 250L

        fun create(
            context: Context,
            cipher: SecretCipher = KeystoreAesGcmCipher(),
        ): EncryptedCookieStore {
            val file = File(context.applicationContext.noBackupFilesDir, FILE_NAME)
            val store = EncryptedCookieStore(file, cipher)
            val application = context.applicationContext as? Application
            if (application != null) {
                application.registerComponentCallbacks(store.backgroundFlushCallbacks)
            }
            return store
        }

        private val sharedCookieScheduler: ScheduledExecutorService by lazy {
            ScheduledThreadPoolExecutor(1) { runnable ->
                Thread(runnable, "bilume-cookie-writer").apply { isDaemon = true }
            }.apply { removeOnCancelPolicy = true }
        }
    }

    private val backgroundFlushCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) flush()
        }

        override fun onLowMemory() {
            flush()
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit
    }
}

/**
 * 加密持久化的 [WbiKeyStore]（docs/technical-design.md §5.1）。
 *
 * 缓存超过 [maxAgeMs]（默认 24h，与 [ProtocolConfig.WBI_KEY_TTL_MS] 一致）后 [get] 返回 null
 * 并清理持久化内容，调用方应重新请求 nav 获取新 key。
 */
class EncryptedWbiKeyStore(
    file: File,
    cipher: SecretCipher,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = ProtocolConfig.WBI_KEY_TTL_MS,
    private val writeRetryMs: Long = DEFAULT_WRITE_RETRY_MS,
    scheduler: ScheduledExecutorService? = null,
    deleteFile: (File) -> Boolean = { it.delete() },
) : WbiKeyStore {
    private val blobStore = EncryptedBlobStore(
        file = file,
        cipher = cipher,
        deleteFile = deleteFile,
        invalidateOnWriteFailure = true,
    )
    private val scheduler = scheduler ?: sharedConfidentialScheduler
    private val lock = Any()
    private var loaded = false
    private var cache: WbiKeys? = null
    private var dirty = false
    private var scheduled = false

    override fun get(): WbiKeys? = synchronized(lock) {
        ensureLoadedLocked()
        val keys = cache ?: return null
        if (!keys.isFresh(nowMs(), maxAgeMs)) {
            cache = null
            persistOrScheduleLocked()
            return null
        }
        return keys
    }

    override fun save(keys: WbiKeys) {
        synchronized(lock) {
            loaded = true
            cache = keys
            persistOrScheduleLocked()
        }
    }

    override fun clear() {
        synchronized(lock) {
            loaded = true
            cache = null
            persistOrScheduleLocked()
        }
    }

    fun flush() {
        synchronized(lock) {
            if (!dirty) return
            persistOrScheduleLocked()
        }
    }

    private fun persistOrScheduleLocked(): Boolean {
        val persisted = cache?.let { keys ->
            blobStore.write(WbiKeysCodec.encode(keys).toByteArray(Charsets.UTF_8))
        } ?: blobStore.clear()
        dirty = !persisted
        if (!persisted) scheduleLocked()
        return persisted
    }

    private fun scheduleLocked() {
        if (scheduled) return
        scheduled = true
        try {
            scheduler.schedule(::runScheduledRetry, writeRetryMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            scheduled = false
        }
    }

    private fun runScheduledRetry() {
        synchronized(lock) {
            scheduled = false
            if (!loaded || !dirty) return
            persistOrScheduleLocked()
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val bytes = blobStore.read()
        if (bytes == null) {
            if (blobStore.hasResidue()) {
                dirty = true
                scheduleLocked()
            }
            return
        }
        val decoded = WbiKeysCodec.decode(bytes.toString(Charsets.UTF_8))
        if (decoded == null) {
            cache = null
            persistOrScheduleLocked()
        } else {
            cache = decoded
        }
    }

    companion object {
        const val FILE_NAME = KeystoreAesGcmCipher.FILE_WBI

        fun create(
            context: Context,
            cipher: SecretCipher = KeystoreAesGcmCipher(),
            nowMs: () -> Long = System::currentTimeMillis,
            maxAgeMs: Long = ProtocolConfig.WBI_KEY_TTL_MS,
        ): EncryptedWbiKeyStore {
            val file = File(context.applicationContext.noBackupFilesDir, FILE_NAME)
            return EncryptedWbiKeyStore(file, cipher, nowMs, maxAgeMs)
        }
    }
}

/**
 * 加密持久化的 [SessionStore]（SEC-01、AUTH-02）。
 *
 * 解密失败（密钥失效、文件损坏）时清空密文并返回 null，由登录层按未登录处理。
 */
class EncryptedSessionStore(
    file: File,
    cipher: SecretCipher,
    private val writeRetryMs: Long = DEFAULT_WRITE_RETRY_MS,
    scheduler: ScheduledExecutorService? = null,
    deleteFile: (File) -> Boolean = { it.delete() },
) : SessionStore {
    private val blobStore = EncryptedBlobStore(
        file = file,
        cipher = cipher,
        deleteFile = deleteFile,
        invalidateOnWriteFailure = true,
    )
    private val scheduler = scheduler ?: sharedConfidentialScheduler
    private val lock = Any()
    private var loaded = false
    private var cache: SessionData? = null
    private var dirty = false
    private var scheduled = false

    override fun load(): SessionData? = synchronized(lock) {
        ensureLoadedLocked()
        return cache
    }

    override fun save(session: SessionData) {
        synchronized(lock) {
            loaded = true
            cache = session
            persistOrScheduleLocked()
        }
    }

    override fun clear() {
        synchronized(lock) {
            loaded = true
            cache = null
            persistOrScheduleLocked()
        }
    }

    fun flush() {
        synchronized(lock) {
            if (!dirty) return
            persistOrScheduleLocked()
        }
    }

    private fun persistOrScheduleLocked(): Boolean {
        val persisted = cache?.let { session ->
            blobStore.write(SessionDataCodec.encode(session).toByteArray(Charsets.UTF_8))
        } ?: blobStore.clear()
        dirty = !persisted
        if (!persisted) scheduleLocked()
        return persisted
    }

    private fun scheduleLocked() {
        if (scheduled) return
        scheduled = true
        try {
            scheduler.schedule(::runScheduledRetry, writeRetryMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            scheduled = false
        }
    }

    private fun runScheduledRetry() {
        synchronized(lock) {
            scheduled = false
            if (!loaded || !dirty) return
            persistOrScheduleLocked()
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val bytes = blobStore.read()
        if (bytes == null) {
            if (blobStore.hasResidue()) {
                dirty = true
                scheduleLocked()
            }
            return
        }
        val decoded = SessionDataCodec.decode(bytes.toString(Charsets.UTF_8))
        if (decoded == null) {
            cache = null
            persistOrScheduleLocked()
        } else {
            cache = decoded
        }
    }

    companion object {
        const val FILE_NAME = KeystoreAesGcmCipher.FILE_SESSION

        fun create(
            context: Context,
            cipher: SecretCipher = KeystoreAesGcmCipher(),
        ): EncryptedSessionStore {
            val file = File(context.applicationContext.noBackupFilesDir, FILE_NAME)
            return EncryptedSessionStore(file, cipher)
        }
    }
}

private const val DEFAULT_WRITE_RETRY_MS: Long = 100L

private val sharedConfidentialScheduler: ScheduledExecutorService by lazy {
    ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "bilume-confidential-writer").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }
}

internal object CookieSnapshotCodec {
    fun encode(cookies: List<StoredCookie>): String =
        JsonArray(cookies.map { encodeCookie(it) }).toString()

    fun decode(text: String): List<StoredCookie>? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonArray ?: return null
        val cookies = ArrayList<StoredCookie>(root.size)
        for (element in root) {
            val decoded = decodeCookie(element) ?: return null
            cookies += decoded
        }
        return cookies
    }

    fun encodeCookie(cookie: StoredCookie): JsonObject = buildJsonObject {
        put("name", cookie.name)
        put("value", cookie.value)
        put("domain", cookie.domain)
        put("path", cookie.path)
        put("expiresAtEpochMs", cookie.expiresAtEpochMs?.let { JsonPrimitive(it) } ?: JsonNull)
        put("hostOnly", cookie.hostOnly)
        put("secure", cookie.secure)
        put("httpOnly", cookie.httpOnly)
    }

    fun decodeCookie(element: Any?): StoredCookie? {
        val obj = element as? JsonObject ?: return null
        return StoredCookie(
            name = obj.stringOrNull("name") ?: return null,
            value = obj.stringOrNull("value") ?: return null,
            domain = obj.stringOrNull("domain") ?: return null,
            path = obj.stringOrNull("path") ?: "/",
            expiresAtEpochMs = obj.longOrNull("expiresAtEpochMs"),
            hostOnly = obj.booleanOrNull("hostOnly") ?: false,
            secure = obj.booleanOrNull("secure") ?: false,
            httpOnly = obj.booleanOrNull("httpOnly") ?: false,
        )
    }
}

internal object SessionDataCodec {
    fun encode(session: SessionData): String = buildJsonObject {
        put("mid", session.mid)
        put("uname", session.uname)
        put("avatarUrl", session.avatarUrl)
        put("accessKey", session.accessKey?.let { JsonPrimitive(it) } ?: JsonNull)
        put("refreshToken", session.refreshToken?.let { JsonPrimitive(it) } ?: JsonNull)
        put(
            "cookies",
            buildJsonArray {
                for (cookie in session.cookies) {
                    add(CookieSnapshotCodec.encodeCookie(cookie))
                }
            },
        )
    }.toString()

    fun decode(text: String): SessionData? {
        val obj = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val cookiesElement = obj["cookies"]
        val cookies = when (cookiesElement) {
            null, JsonNull -> emptyList()
            is JsonArray -> {
                val list = ArrayList<StoredCookie>(cookiesElement.size)
                for (element in cookiesElement) {
                    list += CookieSnapshotCodec.decodeCookie(element) ?: return null
                }
                list
            }
            else -> return null
        }
        return SessionData(
            mid = obj.longOrNull("mid") ?: 0L,
            uname = obj.stringOrNull("uname") ?: "",
            avatarUrl = obj.stringOrNull("avatarUrl") ?: "",
            accessKey = obj.stringOrNull("accessKey"),
            refreshToken = obj.stringOrNull("refreshToken"),
            cookies = cookies,
        )
    }
}

internal object WbiKeysCodec {
    fun encode(keys: WbiKeys): String = buildJsonObject {
        put("imgKey", keys.imgKey)
        put("subKey", keys.subKey)
        put("fetchedAtEpochMs", keys.fetchedAtEpochMs)
    }.toString()

    fun decode(text: String): WbiKeys? {
        val obj = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        return WbiKeys(
            imgKey = obj.stringOrNull("imgKey") ?: return null,
            subKey = obj.stringOrNull("subKey") ?: return null,
            fetchedAtEpochMs = obj.longOrNull("fetchedAtEpochMs") ?: 0L,
        )
    }
}

private fun JsonObject.stringOrNull(key: String): String? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return primitive.contentOrNull
}

private fun JsonObject.longOrNull(key: String): Long? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return primitive.longOrNull
}

private fun JsonObject.booleanOrNull(key: String): Boolean? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return primitive.booleanOrNull
}
