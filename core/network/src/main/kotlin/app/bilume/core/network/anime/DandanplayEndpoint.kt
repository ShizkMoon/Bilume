package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.network.BiliJson
import app.bilume.core.network.arrayOrNull
import app.bilume.core.network.asStringOrNull
import app.bilume.core.network.objects
import app.bilume.core.network.longOrNull
import app.bilume.core.network.stringOrNull
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** 弹弹play 搜索命中的单个剧集。 */
data class DandanplayEpisode(
    val episodeId: Long,
    val animeTitle: String,
    val episodeTitle: String,
)

/** 弹弹play 单条弹幕；[timeSec] 为相对视频开头的秒数。 */
data class DandanplayComment(
    val cid: Long,
    val timeSec: Double,
    val mode: Int,
    val color: Int,
    val text: String,
)

/**
 * 弹弹play 开放平台签名与路径规则。
 *
 * 签名原文为 `AppId + Timestamp + Path + AppSecret`，其中 Path 不含域名与查询参数且转小写。
 */
object DandanplaySigner {
    fun pathForSearch(): String = "/api/v2/search/episodes"

    fun pathForComments(episodeId: Long): String = "/api/v2/comment/$episodeId"

    fun normalizePath(path: String): String {
        val withoutQuery = path.substringBefore('?').substringBefore('#')
        val pathOnly = if (withoutQuery.contains("://")) {
            val afterScheme = withoutQuery.substringAfter("://")
            val slash = afterScheme.indexOf('/')
            if (slash >= 0) afterScheme.substring(slash) else "/"
        } else {
            withoutQuery
        }
        return "/" + pathOnly.trimStart('/')
    }

    fun sign(appId: String, timestampSec: Long, path: String, appSecret: String): String {
        val normalizedPath = normalizePath(path).lowercase(Locale.ROOT)
        val payload = "$appId$timestampSec$normalizedPath$appSecret"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }
}

interface DandanplayEndpoint {
    suspend fun search(
        anime: String,
        episode: String,
        appId: String,
        appSecret: String,
    ): AppResult<List<DandanplayEpisode>>

    suspend fun comments(
        episodeId: Long,
        appId: String,
        appSecret: String,
    ): AppResult<List<DandanplayComment>>
}

class HttpDandanplayEndpoint(
    private val httpClient: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val timestampProvider: () -> Long = { System.currentTimeMillis() / 1000L },
) : DandanplayEndpoint {
    override suspend fun search(
        anime: String,
        episode: String,
        appId: String,
        appSecret: String,
    ): AppResult<List<DandanplayEpisode>> = callDandanplay {
        val credentials = requireCredentials(appId, appSecret)
        val base = requireBaseUrl()
        val path = DandanplaySigner.pathForSearch()
        val url = base.newBuilder()
            .addPathSegments("api/v2/search/episodes")
            .addQueryParameter("anime", anime.trim())
            .addQueryParameter("episode", episode.trim())
            .build()
        val obj = fetchJson(url, pathForSign = path, credentials, "dandanplay.search", "弹弹play 搜索失败")
        throwIfApiError(obj, "dandanplay.search")
        val episodes = ArrayList<DandanplayEpisode>()
        for (animeObj in obj.objects("animes")) {
            val animeTitle = animeObj.stringOrNull("animeTitle").orEmpty()
            for (episodeObj in animeObj.objects("episodes")) {
                val episodeId = episodeObj.longOrNull("episodeId")?.takeIf { it > 0L } ?: continue
                episodes += DandanplayEpisode(
                    episodeId = episodeId,
                    animeTitle = animeTitle,
                    episodeTitle = episodeObj.stringOrNull("episodeTitle").orEmpty(),
                )
            }
        }
        episodes
    }

    override suspend fun comments(
        episodeId: Long,
        appId: String,
        appSecret: String,
    ): AppResult<List<DandanplayComment>> = callDandanplay {
        val credentials = requireCredentials(appId, appSecret)
        if (episodeId <= 0L) throw configError("弹弹play 剧集 ID 无效")
        val base = requireBaseUrl()
        val path = DandanplaySigner.pathForComments(episodeId)
        val url = base.newBuilder()
            .addPathSegments("api/v2/comment/$episodeId")
            .addQueryParameter("withRelated", "true")
            .build()
        val obj = fetchJson(url, pathForSign = path, credentials, "dandanplay.comments", "弹弹play 弹幕加载失败")
        throwIfApiError(obj, "dandanplay.comments")
        val array = obj.arrayOrNull("comments") ?: return@callDandanplay emptyList()
        array.mapNotNull { element ->
            parseComment(element as? JsonObject ?: return@mapNotNull null)
        }
    }

    private suspend fun fetchJson(
        url: HttpUrl,
        pathForSign: String,
        credentials: Pair<String, String>,
        path: String,
        errorPrefix: String,
    ): JsonObject {
        val (appId, appSecret) = credentials
        val timestamp = timestampProvider()
        val signature = DandanplaySigner.sign(appId, timestamp, pathForSign, appSecret)
        val request = Request.Builder()
            .url(url)
            .header("X-AppId", appId)
            .header("X-Timestamp", timestamp.toString())
            .header("X-Signature", signature)
            .header("Accept", "application/json")
            .get()
            .build()
        val text = httpClient.fetchBoundedText(
            request = request,
            maxBytes = MAX_RESPONSE_BYTES,
            path = path,
            errorPrefix = errorPrefix,
        )
        val element: JsonElement = try {
            BiliJson.parseToJsonElement(text)
        } catch (throwable: Throwable) {
            if (throwable is AppException) throw throwable
            throw AppException(AppError.Parse(path, "响应 JSON 解析失败"), throwable)
        }
        return element as? JsonObject
            ?: throw AppException(AppError.Parse(path, "响应 JSON 结构无效"))
    }

    private fun throwIfApiError(obj: JsonObject, path: String) {
        val code = obj.longOrNull("errorCode")?.toInt() ?: return
        if (code == 0) return
        val message = obj.stringOrNull("errorMessage")?.takeIf { it.isNotBlank() }
        if (code == 401 || code == 403) {
            throw AppException(
                AppError.Api(
                    code = code,
                    message = "弹弹play 凭证无效或未获授权",
                    kind = if (code == 401) ApiErrorKind.Unauthorized else ApiErrorKind.Forbidden,
                ),
            )
        }
        throw AppException(
            AppError.Api(
                code = code,
                message = message ?: "弹弹play 请求失败 (错误码 $code)",
                kind = ApiErrorKind.Unknown,
            ),
        )
    }

    private suspend fun <T> callDandanplay(block: suspend () -> T): AppResult<T> = runCatchingApp {
        try {
            block()
        } catch (exception: AppException) {
            throw exception.mapAuthMessage()
        }
    }

    private fun parseComment(obj: JsonObject): DandanplayComment? {
        val text = obj.stringOrNull("m")?.takeIf { it.isNotBlank() } ?: return null
        val p = obj.stringOrNull("p") ?: return null
        val parts = p.split(',')
        val timeSec = parts.getOrNull(0)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val mode = parts.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it in 1..9 } ?: 1
        val color = parts.getOrNull(2)?.trim()?.toLongOrNull()?.let { (it and 0xFFFFFFL).toInt() } ?: 0xFFFFFF
        val cid = obj.longOrNull("cid")?.takeIf { it > 0L } ?: 0L
        return DandanplayComment(cid = cid, timeSec = timeSec, mode = mode, color = color, text = text)
    }

    private fun requireCredentials(appId: String, appSecret: String): Pair<String, String> {
        val id = appId.trim()
        if (id.isEmpty()) throw configError("弹弹play AppId 不能为空")
        val secret = appSecret.trim()
        if (secret.isEmpty()) throw configError("弹弹play AppSecret 不能为空")
        return id to secret
    }

    private fun requireBaseUrl(): HttpUrl {
        val normalized = baseUrl.trim().trimEnd('/')
        val url = normalized.toHttpUrlOrNull()
            ?: throw configError("弹弹play 服务地址无效")
        if (url.scheme != "http" && url.scheme != "https") {
            throw configError("弹弹play 服务地址无效，仅支持 http 或 https 地址")
        }
        return url
    }

    private fun AppException.mapAuthMessage(): AppException {
        val apiError = error as? AppError.Api ?: return this
        if (apiError.code != 401 && apiError.code != 403) return this
        return AppException(
            apiError.copy(
                message = "弹弹play 凭证无效或未获授权",
                kind = if (apiError.code == 401) ApiErrorKind.Unauthorized else ApiErrorKind.Forbidden,
            ),
            this,
        )
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024
        const val DEFAULT_BASE_URL = "https://api.dandanplay.net"
    }
}

private fun configError(message: String): AppException =
    AppException(AppError.Unknown(IllegalArgumentException(message)))
