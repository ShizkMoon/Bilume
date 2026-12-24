package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.network.BiliJson
import app.bilume.core.network.asStringOrNull
import app.bilume.core.network.arrayOrNull
import app.bilume.core.network.doubleOrNull
import app.bilume.core.network.intOrNull
import app.bilume.core.network.longOrNull
import app.bilume.core.network.obj
import app.bilume.core.network.objects
import app.bilume.core.network.stringOrNull
import app.bilume.core.network.strings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** 连接测试结果：服务端名称与默认用户。 */
data class EmbyConnection(
    val userId: String,
    val userName: String,
    val serverName: String,
)

/** Emby 的 Series 条目字段；未提供的可选字段保持空值，不编造。 */
data class EmbySeries(
    val id: String,
    val name: String,
    val overview: String = "",
    val productionYear: Int? = null,
    val communityRating: Double? = null,
    val genres: List<String> = emptyList(),
    val imageTag: String = "",
    val backdropImageTag: String = "",
)

data class EmbySeriesPage(
    val items: List<EmbySeries>,
    val total: Int,
    val hasMore: Boolean,
)

/** Emby 剧集字段；[durationMs] 已由 100ns ticks 换算为毫秒。 */
data class EmbyEpisode(
    val id: String,
    val name: String,
    val seriesId: String,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val overview: String = "",
    val durationMs: Long = 0L,
    val container: String = "",
)

/** Emby 媒体访问地址与认证头的纯构建函数，播放请求不把 API Key 放进查询串。 */
object EmbyUrls {
    fun coverUrl(baseUrl: String, itemId: String, apiKey: String, imageTag: String = ""): String {
        val builder = embyApiBuilder(requireEmbyBaseUrl(baseUrl))
            .addPathSegment("Items")
            .addPathSegment(itemId)
            .addPathSegment("Images")
            .addPathSegment("Primary")
            .addQueryParameter("maxHeight", "480")
            .addQueryParameter("quality", "90")
        if (imageTag.isNotBlank()) builder.addQueryParameter("tag", imageTag)
        builder.addQueryParameter("api_key", apiKey)
        return builder.build().toString()
    }

    fun streamUrl(baseUrl: String, itemId: String): String =
        embyApiBuilder(requireEmbyBaseUrl(baseUrl))
            .addPathSegment("Videos")
            .addPathSegment(itemId)
            .addPathSegment("stream")
            .addQueryParameter("Static", "true")
            .addQueryParameter("MediaSourceId", itemId)
            .build()
            .toString()

    fun streamHeaders(apiKey: String): Map<String, String> = mapOf("X-Emby-Token" to apiKey)
}

interface EmbyEndpoint {
    suspend fun testConnection(baseUrl: String, apiKey: String): AppResult<EmbyConnection>

    suspend fun listSeries(
        baseUrl: String,
        apiKey: String,
        userId: String,
        startIndex: Int = 0,
        limit: Int = 30,
    ): AppResult<EmbySeriesPage>

    suspend fun searchSeries(
        baseUrl: String,
        apiKey: String,
        userId: String,
        query: String,
        startIndex: Int = 0,
        limit: Int = 30,
    ): AppResult<EmbySeriesPage>

    suspend fun seriesDetail(
        baseUrl: String,
        apiKey: String,
        userId: String,
        seriesId: String,
    ): AppResult<EmbySeries>

    suspend fun episodes(
        baseUrl: String,
        apiKey: String,
        userId: String,
        seriesId: String,
    ): AppResult<List<EmbyEpisode>>
}

class HttpEmbyEndpoint(
    private val httpClient: OkHttpClient,
) : EmbyEndpoint {
    override suspend fun testConnection(baseUrl: String, apiKey: String): AppResult<EmbyConnection> =
        callEmby {
            val base = requireEmbyBaseUrl(baseUrl)
            val key = requireEmbyKey(apiKey)
            val info = fetchObject(
                base = base,
                apiKey = key,
                pathSegments = listOf("System", "Info"),
                path = "emby.systemInfo",
                errorPrefix = "Emby 服务器信息加载失败",
            )
            val serverName = info.stringOrNull("ServerName") ?: info.stringOrNull("Name") ?: ""
            val users = fetchArray(
                base = base,
                apiKey = key,
                pathSegments = listOf("Users"),
                path = "emby.users",
                errorPrefix = "Emby 用户列表加载失败",
            )
            val first = users.firstOrNull { it is JsonObject } as? JsonObject
            val userId = first?.stringOrNull("Id")?.takeIf { it.isNotBlank() }
                ?: throw configError("Emby 服务器未找到可用用户")
            EmbyConnection(
                userId = userId,
                userName = first.stringOrNull("Name").orEmpty(),
                serverName = serverName,
            )
        }

    override suspend fun listSeries(
        baseUrl: String,
        apiKey: String,
        userId: String,
        startIndex: Int,
        limit: Int,
    ): AppResult<EmbySeriesPage> = callEmby {
        fetchSeriesPage(
            baseUrl = baseUrl,
            apiKey = apiKey,
            userId = userId,
            query = null,
            startIndex = startIndex,
            limit = limit,
        )
    }

    override suspend fun searchSeries(
        baseUrl: String,
        apiKey: String,
        userId: String,
        query: String,
        startIndex: Int,
        limit: Int,
    ): AppResult<EmbySeriesPage> = callEmby {
        fetchSeriesPage(
            baseUrl = baseUrl,
            apiKey = apiKey,
            userId = userId,
            query = query.trim().takeIf { it.isNotEmpty() },
            startIndex = startIndex,
            limit = limit,
        )
    }

    override suspend fun seriesDetail(
        baseUrl: String,
        apiKey: String,
        userId: String,
        seriesId: String,
    ): AppResult<EmbySeries> = callEmby {
        val base = requireEmbyBaseUrl(baseUrl)
        val key = requireEmbyKey(apiKey)
        val uid = requireEmbyUserId(userId)
        val sid = requireEmbyId(seriesId, "Emby 剧集 ID 不能为空")
        val url = embyApiBuilder(base)
            .addPathSegment("Users")
            .addPathSegment(uid)
            .addPathSegment("Items")
            .addPathSegment(sid)
            .addQueryParameter("Fields", SERIES_FIELDS)
            .build()
        val obj = fetchObject(url, key, "emby.seriesDetail", "Emby 条目详情加载失败")
        parseSeries(obj) ?: EmbySeries(id = sid, name = obj.stringOrNull("Name").orEmpty())
    }

    override suspend fun episodes(
        baseUrl: String,
        apiKey: String,
        userId: String,
        seriesId: String,
    ): AppResult<List<EmbyEpisode>> = callEmby {
        val base = requireEmbyBaseUrl(baseUrl)
        val key = requireEmbyKey(apiKey)
        val uid = requireEmbyUserId(userId)
        val sid = requireEmbyId(seriesId, "Emby 剧集 ID 不能为空")
        val url = embyApiBuilder(base)
            .addPathSegment("Shows")
            .addPathSegment(sid)
            .addPathSegment("Episodes")
            .addQueryParameter("UserId", uid)
            .addQueryParameter("Fields", "Overview,RunTimeTicks,IndexNumber,ParentIndexNumber")
            .addQueryParameter("SortBy", "ParentIndexNumber,IndexNumber")
            .build()
        val element = fetchJson(url, key, "emby.episodes", "Emby 分集列表加载失败")
        val array: JsonArray = when (element) {
            is JsonArray -> element
            is JsonObject -> element.arrayOrNull("Items") ?: JsonArray(emptyList())
            else -> throw AppException(AppError.Parse("emby.episodes", "响应 JSON 结构无效"))
        }
        array.mapNotNull { parseEpisode(it as? JsonObject, sid) }
    }

    private suspend fun fetchSeriesPage(
        baseUrl: String,
        apiKey: String,
        userId: String,
        query: String?,
        startIndex: Int,
        limit: Int,
    ): EmbySeriesPage {
        val base = requireEmbyBaseUrl(baseUrl)
        val key = requireEmbyKey(apiKey)
        val uid = requireEmbyUserId(userId)
        val safeStart = startIndex.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, 200)
        val builder = embyApiBuilder(base)
            .addPathSegment("Users")
            .addPathSegment(uid)
            .addPathSegment("Items")
            .addQueryParameter("IncludeItemTypes", "Series")
            .addQueryParameter("Recursive", "true")
            .addQueryParameter("StartIndex", safeStart.toString())
            .addQueryParameter("Limit", safeLimit.toString())
            .addQueryParameter("Fields", SERIES_FIELDS)
            .addQueryParameter("SortBy", "SortName")
            .addQueryParameter("SortOrder", "Ascending")
        if (query != null) builder.addQueryParameter("SearchTerm", query)
        val element = fetchJson(
            url = builder.build(),
            apiKey = key,
            path = "emby.series",
            errorPrefix = "Emby 媒体库加载失败",
        )
        val obj = element as? JsonObject
            ?: throw AppException(AppError.Parse("emby.series", "响应 JSON 结构无效"))
        val items = obj.objects("Items").mapNotNull(::parseSeries)
        val rawTotal = obj.longOrNull("TotalRecordCount")?.coerceAtLeast(0L)?.toInt()
        val total = if (rawTotal != null && rawTotal > 0) {
            maxOf(rawTotal, safeStart + items.size)
        } else {
            safeStart + items.size
        }
        val hasMore = if (rawTotal != null) {
            safeStart + items.size < total
        } else {
            items.isNotEmpty() && items.size >= safeLimit
        }
        return EmbySeriesPage(items = items, total = total, hasMore = hasMore)
    }

    private suspend fun fetchJson(
        url: HttpUrl,
        apiKey: String,
        path: String,
        errorPrefix: String,
    ): kotlinx.serialization.json.JsonElement {
        val request = Request.Builder()
            .url(url)
            .header("X-Emby-Token", apiKey)
            .header("Accept", "application/json")
            .get()
            .build()
        val text = httpClient.fetchBoundedText(
            request = request,
            maxBytes = MAX_RESPONSE_BYTES,
            path = path,
            errorPrefix = errorPrefix,
        )
        return try {
            BiliJson.parseToJsonElement(text)
        } catch (throwable: Throwable) {
            if (throwable is AppException) throw throwable
            throw AppException(AppError.Parse(path, "响应 JSON 解析失败"), throwable)
        }
    }

    private suspend fun fetchObject(
        base: HttpUrl,
        apiKey: String,
        pathSegments: List<String>,
        path: String,
        errorPrefix: String,
    ): JsonObject {
        val builder = embyApiBuilder(base)
        pathSegments.forEach { builder.addPathSegment(it) }
        return fetchObject(builder.build(), apiKey, path, errorPrefix)
    }

    private suspend fun fetchObject(
        url: HttpUrl,
        apiKey: String,
        path: String,
        errorPrefix: String,
    ): JsonObject = fetchJson(url, apiKey, path, errorPrefix) as? JsonObject
        ?: throw AppException(AppError.Parse(path, "响应 JSON 结构无效"))

    private suspend fun fetchArray(
        base: HttpUrl,
        apiKey: String,
        pathSegments: List<String>,
        path: String,
        errorPrefix: String,
    ): JsonArray {
        val builder = embyApiBuilder(base)
        pathSegments.forEach { builder.addPathSegment(it) }
        val element = fetchJson(builder.build(), apiKey, path, errorPrefix)
        return element as? JsonArray
            ?: throw AppException(AppError.Parse(path, "响应 JSON 结构无效"))
    }

    private fun parseSeries(obj: JsonObject): EmbySeries? {
        val id = obj.stringOrNull("Id")?.takeIf { it.isNotBlank() } ?: return null
        val imageTag = obj.obj("ImageTags")?.stringOrNull("Primary").orEmpty()
        val backdropTag = obj.arrayOrNull("BackdropImageTags")
            ?.firstOrNull()
            ?.asStringOrNull()
            .orEmpty()
        return EmbySeries(
            id = id,
            name = obj.stringOrNull("Name").orEmpty(),
            overview = obj.stringOrNull("Overview").orEmpty(),
            productionYear = obj.intOrNull("ProductionYear"),
            communityRating = obj.doubleOrNull("CommunityRating"),
            genres = obj.strings("Genres"),
            imageTag = imageTag,
            backdropImageTag = backdropTag,
        )
    }

    private fun parseEpisode(obj: JsonObject?, seriesId: String): EmbyEpisode? {
        val item = obj ?: return null
        val id = item.stringOrNull("Id")?.takeIf { it.isNotBlank() } ?: return null
        val ticks = item.longOrNull("RunTimeTicks")?.takeIf { it > 0L }
        return EmbyEpisode(
            id = id,
            name = item.stringOrNull("Name").orEmpty(),
            seriesId = item.stringOrNull("SeriesId")?.takeIf { it.isNotBlank() } ?: seriesId,
            seasonNumber = item.intOrNull("ParentIndexNumber"),
            episodeNumber = item.intOrNull("IndexNumber"),
            overview = item.stringOrNull("Overview").orEmpty(),
            durationMs = ticks?.let { it / 10_000L } ?: 0L,
            container = item.stringOrNull("Container").orEmpty(),
        )
    }

    private suspend fun <T> callEmby(block: suspend () -> T): AppResult<T> = runCatchingApp {
        try {
            block()
        } catch (exception: AppException) {
            throw exception.mapAuthMessage()
        }
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024
        const val SERIES_FIELDS = "Overview,ProductionYear,CommunityRating,Genres,ImageTags,BackdropImageTags"
    }
}

private fun AppException.mapAuthMessage(): AppException {
    val apiError = error as? AppError.Api ?: return this
    if (apiError.code != 401 && apiError.code != 403) return this
    return AppException(
        apiError.copy(
            message = "Emby 鉴权失败，请检查 API Key 或用户权限",
            kind = if (apiError.code == 401) ApiErrorKind.Unauthorized else ApiErrorKind.Forbidden,
        ),
        this,
    )
}

private fun configError(message: String): AppException =
    AppException(AppError.Unknown(IllegalArgumentException(message)))

private fun requireEmbyBaseUrl(baseUrl: String): HttpUrl {
    val normalized = baseUrl.trim().trimEnd('/')
    if (normalized.isEmpty()) throw configError("Emby 服务器地址不能为空")
    val url = normalized.toHttpUrlOrNull()
        ?: throw configError("Emby 服务器地址无效，仅支持 http 或 https 地址")
    if (url.scheme != "http" && url.scheme != "https") {
        throw configError("Emby 服务器地址无效，仅支持 http 或 https 地址")
    }
    return url
}

private fun requireEmbyKey(apiKey: String): String =
    apiKey.trim().takeIf { it.isNotEmpty() } ?: throw configError("Emby API Key 不能为空")

private fun requireEmbyUserId(userId: String): String =
    userId.trim().takeIf { it.isNotEmpty() } ?: throw configError("Emby 用户 ID 不能为空")

private fun requireEmbyId(id: String, message: String): String =
    id.trim().takeIf { it.isNotEmpty() } ?: throw configError(message)

/** 在 `{base}` 后追加 `/emby/...`；若 base 路径已以 `/emby` 结尾则避免重复。 */
private fun embyApiBuilder(base: HttpUrl): HttpUrl.Builder {
    val builder = base.newBuilder().query(null).fragment(null)
    val lastSegment = base.pathSegments.lastOrNull { it.isNotEmpty() }
    if (lastSegment != "emby") builder.addPathSegment("emby")
    return builder
}
