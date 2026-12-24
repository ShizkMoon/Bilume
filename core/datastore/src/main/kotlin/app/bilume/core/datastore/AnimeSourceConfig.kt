package app.bilume.core.datastore

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.net.URI
import java.util.Locale

/**
 * 用户自建 Emby 源配置；保存前由仓库层验证连接并写入 [userId]/[userName]/[serverName]。
 */
data class EmbyConfig(
    val baseUrl: String,
    val apiKey: String,
    val userId: String = "",
    val userName: String = "",
    val serverName: String = "",
) {
    val configured: Boolean
        get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && userId.isNotBlank()
}

/**
 * 弹弹play 开放平台凭证；[appSecret] 只在加密文件中落盘，不进入普通 DataStore。
 */
data class DandanplayConfig(
    val appId: String,
    val appSecret: String,
    val enabled: Boolean = true,
) {
    val configured: Boolean
        get() = appId.isNotBlank() && appSecret.isNotBlank()
}

/** 外源凭证的加密存储契约；生产实现见 [EncryptedAnimeSourceConfigStore]。 */
interface AnimeSourceConfigStore {
    fun readEmby(): EmbyConfig?

    fun writeEmby(config: EmbyConfig?): Boolean

    fun readDandanplay(): DandanplayConfig?

    fun writeDandanplay(config: DandanplayConfig?): Boolean
}

object AnimeSourceConfigRules {
    private val SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

    /**
     * 补全缺失的 https 协议、去掉末尾斜杠与查询/片段，仅接受 http/https 且带主机名的地址。
     */
    fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        val withScheme = if (SCHEME_REGEX.containsMatchIn(trimmed)) trimmed else "https://$trimmed"
        val uri = try {
            URI(withScheme)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.rawUserInfo != null) return null
        val host = uri.host
        if (host.isNullOrBlank()) return null
        val hostPart = if (host.contains(':')) "[$host]" else host
        val portPart = if (uri.port != -1) ":${uri.port}" else ""
        val path = uri.rawPath?.trimEnd('/') ?: ""
        return "$scheme://$hostPart$portPart$path"
    }

    /** 返回中文校验错误；通过时返回 null。 */
    fun validateEmby(baseUrl: String, apiKey: String): String? {
        if (baseUrl.isBlank()) return "Emby 服务器地址不能为空"
        if (normalizeBaseUrl(baseUrl) == null) return "Emby 服务器地址无效，仅支持 http 或 https 地址"
        if (apiKey.isBlank()) return "Emby API Key 不能为空"
        return null
    }

    /** 返回中文校验错误；通过时返回 null。 */
    fun validateDandanplay(appId: String, appSecret: String): String? {
        if (appId.isBlank()) return "弹弹play AppId 不能为空"
        if (appSecret.isBlank()) return "弹弹play AppSecret 不能为空"
        return null
    }
}

/**
 * Emby 与弹弹play 配置的加密文件存储。
 *
 * 每个源各一个文件，复用 [EncryptedBlobStore] 的原子写入与损坏即删除降级；
 * 解密失败返回 null，避免把损坏数据当作已配置。
 */
class EncryptedAnimeSourceConfigStore(
    embyFile: File,
    dandanplayFile: File,
    cipher: SecretCipher,
) : AnimeSourceConfigStore {
    private val embyBlob = EncryptedBlobStore(embyFile, cipher)
    private val dandanplayBlob = EncryptedBlobStore(dandanplayFile, cipher)
    private val embyFile = embyFile
    private val dandanplayFile = dandanplayFile

    override fun readEmby(): EmbyConfig? {
        val bytes = embyBlob.read() ?: return null
        val decoded = EmbyConfigCodec.decode(bytes.toString(Charsets.UTF_8))
        if (decoded == null) {
            embyBlob.clear()
            return null
        }
        return decoded
    }

    override fun writeEmby(config: EmbyConfig?): Boolean {
        if (config == null) {
            embyBlob.clear()
            return !embyFile.exists()
        }
        return embyBlob.write(EmbyConfigCodec.encode(config).toByteArray(Charsets.UTF_8))
    }

    override fun readDandanplay(): DandanplayConfig? {
        val bytes = dandanplayBlob.read() ?: return null
        val decoded = DandanplayConfigCodec.decode(bytes.toString(Charsets.UTF_8))
        if (decoded == null) {
            dandanplayBlob.clear()
            return null
        }
        return decoded
    }

    override fun writeDandanplay(config: DandanplayConfig?): Boolean {
        if (config == null) {
            dandanplayBlob.clear()
            return !dandanplayFile.exists()
        }
        return dandanplayBlob.write(DandanplayConfigCodec.encode(config).toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val FILE_EMBY = "bilume_emby_source.enc"
        const val FILE_DANDANPLAY = "bilume_dandanplay_source.enc"

        fun create(
            context: Context,
            cipher: SecretCipher = KeystoreAesGcmCipher(),
        ): EncryptedAnimeSourceConfigStore {
            val directory = context.applicationContext.noBackupFilesDir
            return EncryptedAnimeSourceConfigStore(
                embyFile = File(directory, FILE_EMBY),
                dandanplayFile = File(directory, FILE_DANDANPLAY),
                cipher = cipher,
            )
        }
    }
}

internal object EmbyConfigCodec {
    fun encode(config: EmbyConfig): String = buildJsonObject {
        put("baseUrl", config.baseUrl)
        put("apiKey", config.apiKey)
        put("userId", config.userId)
        put("userName", config.userName)
        put("serverName", config.serverName)
    }.toString()

    fun decode(text: String): EmbyConfig? {
        val obj = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val baseUrl = obj.stringField("baseUrl")?.trim().orEmpty()
        val apiKey = obj.stringField("apiKey")?.trim().orEmpty()
        if (baseUrl.isEmpty() || apiKey.isEmpty()) return null
        return EmbyConfig(
            baseUrl = baseUrl,
            apiKey = apiKey,
            userId = obj.stringField("userId")?.trim().orEmpty(),
            userName = obj.stringField("userName")?.trim().orEmpty(),
            serverName = obj.stringField("serverName")?.trim().orEmpty(),
        )
    }
}

internal object DandanplayConfigCodec {
    fun encode(config: DandanplayConfig): String = buildJsonObject {
        put("appId", config.appId)
        put("appSecret", config.appSecret)
        put("enabled", config.enabled)
    }.toString()

    fun decode(text: String): DandanplayConfig? {
        val obj = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val appId = obj.stringField("appId")?.trim().orEmpty()
        val appSecret = obj.stringField("appSecret")?.trim().orEmpty()
        if (appId.isEmpty() || appSecret.isEmpty()) return null
        return DandanplayConfig(
            appId = appId,
            appSecret = appSecret,
            enabled = obj.booleanField("enabled") ?: true,
        )
    }
}

private fun JsonObject.stringField(name: String): String? {
    val primitive = this[name] as? JsonPrimitive ?: return null
    return primitive.contentOrNull
}

private fun JsonObject.booleanField(name: String): Boolean? {
    val primitive = this[name] as? JsonPrimitive ?: return null
    return primitive.booleanOrNull
}
