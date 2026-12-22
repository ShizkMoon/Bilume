package app.bilume.core.datastore

import android.content.Context
import app.bilume.core.network.CookieStore
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.StoredCookie
import app.bilume.core.network.WbiKeyStore
import app.bilume.core.network.WbiKeys
import java.io.File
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
 * 同步 API：首次读取时从加密文件加载一次，之后只访问内存快照；写入先更新内存再原子写盘。
 * 解密或解析失败时删除损坏文件并降级为空；写盘失败时保留内存状态，不抛出异常。
 */
class EncryptedCookieStore(
    file: File,
    cipher: SecretCipher,
) : CookieStore {
    private val blobStore = EncryptedBlobStore(file, cipher)
    private val lock = Any()
    private var loaded = false
    private var cache: List<StoredCookie> = emptyList()

    override fun readAll(): List<StoredCookie> = synchronized(lock) {
        ensureLoaded()
        cache.toList()
    }

    override fun writeAll(cookies: List<StoredCookie>) {
        synchronized(lock) {
            val snapshot = cookies.toList()
            loaded = true
            cache = snapshot
            if (snapshot.isEmpty()) {
                blobStore.clear()
            } else {
                blobStore.write(CookieSnapshotCodec.encode(snapshot).toByteArray(Charsets.UTF_8))
            }
        }
    }

    fun clear() {
        writeAll(emptyList())
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val bytes = blobStore.read() ?: return
        val decoded = CookieSnapshotCodec.decode(bytes.toString(Charsets.UTF_8))
        if (decoded == null) {
            blobStore.clear()
            cache = emptyList()
        } else {
            cache = decoded
        }
    }

    companion object {
        const val FILE_NAME = KeystoreAesGcmCipher.FILE_COOKIES

        fun create(
            context: Context,
            cipher: SecretCipher = KeystoreAesGcmCipher(),
        ): EncryptedCookieStore {
            val file = File(context.applicationContext.noBackupFilesDir, FILE_NAME)
            return EncryptedCookieStore(file, cipher)
        }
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
) : WbiKeyStore {
    private val blobStore = EncryptedBlobStore(file, cipher)
    private val lock = Any()
    private var loaded = false
    private var cache: WbiKeys? = null

    override fun get(): WbiKeys? = synchronized(lock) {
        ensureLoaded()
        val keys = cache ?: return null
        if (!keys.isFresh(nowMs(), maxAgeMs)) {
            cache = null
            blobStore.clear()
            return null
        }
        return keys
    }

    override fun save(keys: WbiKeys) {
        synchronized(lock) {
            loaded = true
            cache = keys
            blobStore.write(WbiKeysCodec.encode(keys).toByteArray(Charsets.UTF_8))
        }
    }

    override fun clear() {
        synchronized(lock) {
            loaded = true
            cache = null
            blobStore.clear()
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val bytes = blobStore.read() ?: return
        val decoded = WbiKeysCodec.decode(bytes.toString(Charsets.UTF_8))
        if (decoded == null) {
            blobStore.clear()
            cache = null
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
) : SessionStore {
    private val blobStore = EncryptedBlobStore(file, cipher)
    private val lock = Any()
    private var loaded = false
    private var cache: SessionData? = null

    override fun load(): SessionData? = synchronized(lock) {
        ensureLoaded()
        cache
    }

    override fun save(session: SessionData) {
        synchronized(lock) {
            loaded = true
            cache = session
            blobStore.write(SessionDataCodec.encode(session).toByteArray(Charsets.UTF_8))
        }
    }

    override fun clear() {
        synchronized(lock) {
            loaded = true
            cache = null
            blobStore.clear()
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val bytes = blobStore.read() ?: return
        val decoded = SessionDataCodec.decode(bytes.toString(Charsets.UTF_8))
        if (decoded == null) {
            blobStore.clear()
            cache = null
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
