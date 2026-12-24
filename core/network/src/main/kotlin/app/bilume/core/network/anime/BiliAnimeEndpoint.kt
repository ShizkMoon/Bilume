package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.AnimeSubjectPage
import app.bilume.core.network.BiliEnvelope
import app.bilume.core.network.BiliEnvelopeParser
import app.bilume.core.network.BiliErrorMapper
import app.bilume.core.network.arrayOrNull
import app.bilume.core.network.asStringOrNull
import app.bilume.core.network.boolOrNull
import app.bilume.core.network.doubleOrNull
import app.bilume.core.network.intOrNull
import app.bilume.core.network.longOrNull
import app.bilume.core.network.obj
import app.bilume.core.network.objects
import app.bilume.core.network.string
import app.bilume.core.network.stringOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * B 站自有番剧接口：热门列表、时间表、搜索与详情。
 *
 * 数据均来自公开接口，无需登录；返回模型复用 [AnimeSubject] / [AnimeEpisode]，
 * 以 [AnimeSource.BILIBILI] 与既有 Bangumi 来源区分。
 */
interface BiliAnimeEndpoint {
    suspend fun popular(page: Int = 1): AppResult<AnimeSubjectPage>

    suspend fun timeline(): AppResult<List<AnimeCalendarDay>>

    suspend fun search(keyword: String, page: Int = 1): AppResult<List<AnimeSubject>>

    suspend fun detail(seasonId: Long): AppResult<AnimeSubjectDetail>
}

class HttpBiliAnimeEndpoint(
    private val httpClient: OkHttpClient,
    private val baseUrl: HttpUrl = "https://api.bilibili.com".toHttpUrl(),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    },
) : BiliAnimeEndpoint {
    override suspend fun popular(page: Int): AppResult<AnimeSubjectPage> = runCatchingApp {
        val safePage = page.coerceAtLeast(1)
        withContext(Dispatchers.IO) {
            val url = baseUrl.newBuilder()
                .addPathSegments("pgc/season/index/result")
                .addQueryParameter("season_type", "1")
                .addQueryParameter("page", safePage.toString())
                .addQueryParameter("pagesize", PAGE_SIZE.toString())
                .addQueryParameter("type", "1")
                .addQueryParameter("st", "1")
                .addQueryParameter("sort", "3")
                .build()
            val envelope = parseEnvelope(fetchText(request(url), POPULAR_PATH), POPULAR_PATH)
            val data = envelope.payloadObject
                ?: throw parseError(POPULAR_PATH, "响应缺少 data")
            val list = data.arrayOrNull("list")
                ?: throw parseError(POPULAR_PATH, "响应缺少 data.list")
            val items = list.mapNotNull { element ->
                (element as? JsonObject)?.let(::parsePopularSubject)
            }
            val hasNext = data.intOrNull("has_next") == 1 || data.boolOrNull("has_next") == true
            AnimeSubjectPage(items = items, page = safePage, hasNext = hasNext)
        }
    }

    override suspend fun timeline(): AppResult<List<AnimeCalendarDay>> = runCatchingApp {
        withContext(Dispatchers.IO) {
            val url = baseUrl.newBuilder()
                .addPathSegments("pgc/web/timeline")
                .addQueryParameter("types", "1")
                .addQueryParameter("before", "6")
                .addQueryParameter("after", "6")
                .build()
            val envelope = parseEnvelope(fetchText(request(url), TIMELINE_PATH), TIMELINE_PATH)
            val days = envelope.payload as? JsonArray
                ?: throw parseError(TIMELINE_PATH, "响应缺少 result")
            days.mapNotNull { element ->
                (element as? JsonObject)?.let(::parseTimelineDay)
            }
        }
    }

    override suspend fun search(keyword: String, page: Int): AppResult<List<AnimeSubject>> = runCatchingApp {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return@runCatchingApp emptyList()
        val safePage = page.coerceAtLeast(1)
        withContext(Dispatchers.IO) {
            val url = baseUrl.newBuilder()
                .addPathSegments("x/web-interface/search/type")
                .addQueryParameter("search_type", "media_bangumi")
                .addQueryParameter("keyword", trimmed)
                .addQueryParameter("page", safePage.toString())
                .addQueryParameter("page_size", PAGE_SIZE.toString())
                .build()
            val envelope = parseEnvelope(fetchText(request(url), SEARCH_PATH), SEARCH_PATH)
            val data = envelope.payloadObject
                ?: throw parseError(SEARCH_PATH, "响应缺少 data")
            val result = data.arrayOrNull("result") ?: return@withContext emptyList()
            result.mapNotNull { element ->
                (element as? JsonObject)?.let(::parseSearchSubject)
            }
        }
    }

    override suspend fun detail(seasonId: Long): AppResult<AnimeSubjectDetail> = runCatchingApp {
        if (seasonId <= 0L) {
            throw IllegalArgumentException("无效的番剧条目 ID: $seasonId")
        }
        withContext(Dispatchers.IO) {
            val url = baseUrl.newBuilder()
                .addPathSegments("pgc/view/web/season")
                .addQueryParameter("season_id", seasonId.toString())
                .build()
            val envelope = parseEnvelope(fetchText(request(url), DETAIL_PATH), DETAIL_PATH)
            val result = envelope.payloadObject
                ?: throw parseError(DETAIL_PATH, "响应缺少 result")
            parseDetail(result, seasonId)
        }
    }

    private fun request(url: HttpUrl): Request = Request.Builder()
        .url(url)
        .header("User-Agent", BILI_ANIME_USER_AGENT)
        .header("Referer", BILI_REFERER)
        .header("Accept", "application/json")
        .get()
        .build()

    private suspend fun fetchText(request: Request, path: String): String =
        httpClient.fetchBoundedText(
            request = request,
            maxBytes = MAX_RESPONSE_BYTES,
            path = path,
            errorPrefix = "B站番剧请求失败",
        )

    private fun parseEnvelope(text: String, path: String): BiliEnvelope {
        val envelope = when (val parsed = BiliEnvelopeParser.parse(text, path)) {
            is AppResult.Failure -> throw AppException(parsed.error)
            is AppResult.Success -> parsed.value
        }
        if (envelope.code != 0) {
            val mapped = BiliErrorMapper.map(envelope.code, envelope.message)
                ?: AppError.Api(envelope.code, envelope.message, ApiErrorKind.Unknown)
            throw AppException(mapped)
        }
        return envelope
    }

    private fun parsePopularSubject(obj: JsonObject): AnimeSubject? {
        val seasonId = obj.longOrNull("season_id") ?: return null
        if (seasonId <= 0L) return null
        val title = stripHtml(obj.string("title")).ifBlank { stripHtml(obj.string("subTitle")) }
        val firstEp = obj.obj("first_ep")
        val cover = firstNonBlankCover(obj.stringOrNull("cover"), firstEp?.stringOrNull("cover"))
        val score = obj.doubleOrNull("score")?.takeIf { it > 0.0 }
        val indexShow = cleanText(obj.stringOrNull("index_show"))
        val total = parseTotalEpisodes(indexShow)
        val badge = cleanText(obj.obj("badge_info")?.stringOrNull("text"))
            .ifBlank { cleanText(obj.stringOrNull("badge")) }
        return AnimeSubject(
            id = seasonId,
            name = title.ifBlank { "未命名番剧" },
            nameCn = title.ifBlank { "未命名番剧" },
            coverUrl = cover,
            rating = score,
            totalEpisodes = total,
            source = AnimeSource.BILIBILI,
            subtitle = cleanText(obj.stringOrNull("subTitle")),
            indexShow = indexShow,
            badge = badge,
        )
    }

    private fun parseTimelineDay(obj: JsonObject): AnimeCalendarDay? {
        val date = cleanText(obj.stringOrNull("date"))
        val weekday = obj.intOrNull("day_of_week")?.takeIf { it in 1..7 } ?: 1
        val isToday = obj.boolOrNull("is_today") == true
        val label = when {
            date.isEmpty() && isToday -> "今天"
            date.isEmpty() -> WEEKDAY_LABELS[weekday - 1]
            isToday -> "今天 $date"
            else -> "$date ${WEEKDAY_LABELS[weekday - 1]}"
        }
        val episodes = obj.objects("episodes").mapNotNull(::parseTimelineSubject)
        return AnimeCalendarDay(weekday = weekday, label = label, subjects = episodes)
    }

    private fun parseTimelineSubject(obj: JsonObject): AnimeSubject? {
        val seasonId = obj.longOrNull("season_id") ?: return null
        if (seasonId <= 0L) return null
        val title = stripHtml(obj.string("title")).ifBlank { "未命名番剧" }
        val cover = firstNonBlankCover(
            obj.stringOrNull("square_cover"),
            obj.stringOrNull("cover"),
            obj.stringOrNull("ep_cover"),
        )
        val pubIndex = cleanText(obj.stringOrNull("pub_index"))
        val pubTime = cleanText(obj.stringOrNull("pub_time"))
        val indexShow = listOf(pubIndex, pubTime)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
        return AnimeSubject(
            id = seasonId,
            name = title,
            nameCn = title,
            coverUrl = cover,
            source = AnimeSource.BILIBILI,
            indexShow = indexShow,
            badge = if (obj.boolOrNull("published") == false) "未播出" else "",
        )
    }

    private fun parseSearchSubject(obj: JsonObject): AnimeSubject? {
        val seasonId = obj.longOrNull("season_id") ?: obj.longOrNull("pgc_season_id") ?: return null
        if (seasonId <= 0L) return null
        val title = stripHtml(obj.string("title"))
        val originalTitle = stripHtml(obj.string("org_title"))
        val displayName = title.ifBlank { originalTitle }.ifBlank { "未命名番剧" }
        val score = obj.obj("media_score")?.doubleOrNull("score")?.takeIf { it > 0.0 }
            ?: obj.obj("rating")?.doubleOrNull("score")?.takeIf { it > 0.0 }
        val badge = obj.arrayOrNull("badges")
            ?.asSequence()
            ?.mapNotNull { (it as? JsonObject)?.stringOrNull("text") }
            ?.map(::cleanText)
            ?.firstOrNull { it.isNotEmpty() }
            ?: ""
        return AnimeSubject(
            id = seasonId,
            name = originalTitle.ifBlank { displayName },
            nameCn = displayName,
            summary = stripHtml(obj.string("desc")),
            coverUrl = firstNonBlankCover(obj.stringOrNull("cover")),
            rating = score,
            tags = parseTextList(obj["styles"]),
            totalEpisodes = obj.intOrNull("ep_size")?.takeIf { it > 0 },
            source = AnimeSource.BILIBILI,
            indexShow = cleanText(obj.stringOrNull("index_show")),
            badge = badge,
            areas = parseTextList(obj["areas"]),
        )
    }

    private fun parseDetail(result: JsonObject, requestedSeasonId: Long): AnimeSubjectDetail {
        val seasonId = result.longOrNull("season_id")?.takeIf { it > 0L } ?: requestedSeasonId
        val title = stripHtml(result.string("title"))
        val seasonTitle = stripHtml(result.string("season_title"))
        val displayName = title.ifBlank { seasonTitle }.ifBlank { "未命名番剧" }
        val episodes = result.objects("episodes")
            .mapIndexedNotNull { index, obj ->
                if (isExtraEpisode(obj)) null else parseDetailEpisode(obj, seasonId, index)
            }
        val score = result.obj("rating")?.doubleOrNull("score")?.takeIf { it > 0.0 }
            ?: result.obj("media_score")?.doubleOrNull("score")?.takeIf { it > 0.0 }
        val total = result.intOrNull("total")?.takeIf { it > 0 } ?: episodes.size.takeIf { it > 0 }
        val subject = AnimeSubject(
            id = seasonId,
            name = seasonTitle.ifBlank { displayName },
            nameCn = displayName,
            summary = stripHtml(result.string("evaluate")),
            coverUrl = firstNonBlankCover(result.stringOrNull("cover"), result.stringOrNull("square_cover")),
            rating = score,
            tags = parseTextList(result["styles"]),
            totalEpisodes = total,
            source = AnimeSource.BILIBILI,
            subtitle = seasonTitle.takeIf { it.isNotBlank() && it != displayName }.orEmpty(),
            indexShow = stripHtml(result.obj("new_ep")?.stringOrNull("desc").orEmpty()),
            areas = parseTextList(result["areas"]),
        )
        return AnimeSubjectDetail(subject = subject, episodes = episodes)
    }

    private fun isExtraEpisode(obj: JsonObject): Boolean {
        if (obj.intOrNull("pv") == 1) return true
        val sectionType = obj.intOrNull("section_type")
        return sectionType != null && sectionType != 0
    }

    private fun parseDetailEpisode(obj: JsonObject, seasonId: Long, index: Int): AnimeEpisode? {
        val epId = obj.longOrNull("ep_id") ?: obj.longOrNull("id") ?: return null
        if (epId <= 0L) return null
        val rawTitle = stripHtml(obj.stringOrNull("title").orEmpty())
        val longTitle = stripHtml(obj.stringOrNull("long_title").orEmpty())
        val sort = rawTitle.toDoubleOrNull() ?: (index + 1).toDouble()
        val durationMs = obj.longOrNull("duration")?.takeIf { it > 0L } ?: 0L
        val pubTimeSec = obj.longOrNull("pub_time")?.takeIf { it > 0L } ?: 0L
        val badge = cleanText(obj.obj("badge_info")?.stringOrNull("text"))
            .ifBlank { cleanText(obj.stringOrNull("badge")) }
        return AnimeEpisode(
            id = epId,
            subjectId = seasonId,
            sort = sort,
            title = rawTitle.ifBlank { (index + 1).toString() },
            titleCn = longTitle,
            airDate = formatDate(pubTimeSec),
            duration = formatDuration(durationMs),
            bvid = obj.stringOrNull("bvid")?.trim().orEmpty(),
            cid = obj.longOrNull("cid")?.takeIf { it > 0L } ?: 0L,
            badge = badge,
            pubTimeSec = pubTimeSec,
        )
    }

    private fun parseTextList(element: JsonElement?): List<String> {
        val values = when (element) {
            is JsonArray -> element.mapNotNull { item ->
                when (item) {
                    is JsonObject -> item.stringOrNull("name") ?: item.stringOrNull("text")
                    else -> item.asStringOrNull()
                }
            }
            is JsonPrimitive -> element.asStringOrNull()?.split('/', '、', ',') ?: emptyList()
            else -> emptyList()
        }
        return values
            .mapNotNull { raw -> cleanText(raw).takeIf { it.isNotEmpty() } }
            .distinct()
            .take(MAX_TAGS)
    }

    private fun firstNonBlankCover(vararg candidates: String?): String {
        val raw = candidates.asSequence()
            .mapNotNull { it?.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        return normalizeCoverUrl(raw)
    }

    private fun normalizeCoverUrl(url: String): String = when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://", ignoreCase = true) -> "https://" + url.substring("http://".length)
        else -> url
    }

    private fun parseTotalEpisodes(indexShow: String): Int? {
        val match = TOTAL_EPISODES_REGEX.find(indexShow) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
    }

    private fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return ""
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private fun formatDate(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("Asia/Shanghai") }
            .format(Date(epochSec * 1000L))
    }

    private fun cleanText(raw: String?): String = stripHtml(raw.orEmpty())

    private fun stripHtml(raw: String): String {
        val withoutTags = raw.replace(HTML_TAG_REGEX, "")
        val decoded = decodeHtmlEntities(withoutTags)
        return decoded.trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        if ('&' !in input) return input
        return HTML_ENTITY_REGEX.replace(input) { match ->
            val body = match.groupValues[1]
            when {
                body.startsWith("#x", ignoreCase = true) ->
                    decodeCodePoint(body.substring(2).toIntOrNull(16)) ?: match.value
                body.startsWith("#") ->
                    decodeCodePoint(body.substring(1).toIntOrNull()) ?: match.value
                else -> when (body.lowercase(Locale.US)) {
                    "amp" -> "&"
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos", "#39" -> "'"
                    "nbsp" -> " "
                    "mdash" -> "—"
                    "ndash" -> "–"
                    "hellip" -> "…"
                    "ldquo" -> "“"
                    "rdquo" -> "”"
                    "lsquo" -> "‘"
                    "rsquo" -> "’"
                    else -> match.value
                }
            }
        }
    }

    private fun decodeCodePoint(codePoint: Int?): String? {
        if (codePoint == null) return null
        if (codePoint !in 0..0x10FFFF) return null
        if (codePoint in 0xD800..0xDFFF) return null
        return String(Character.toChars(codePoint))
    }

    private fun parseError(path: String, message: String): AppException =
        AppException(AppError.Parse(path, message))

    companion object {
        const val BILI_ANIME_USER_AGENT = "Mozilla/5.0 (Linux; Android 15) Bilume/1.0"
        const val BILI_REFERER = "https://www.bilibili.com/"

        private const val POPULAR_PATH = "bili.anime.popular"
        private const val TIMELINE_PATH = "bili.anime.timeline"
        private const val SEARCH_PATH = "bili.anime.search"
        private const val DETAIL_PATH = "bili.anime.detail"
        private const val PAGE_SIZE = 20
        private const val MAX_TAGS = 12

        /** B 站单次响应体上限：4 MiB，防止异常大响应占满内存。 */
        internal const val MAX_RESPONSE_BYTES: Long = 4L * 1024L * 1024L

        private val HTML_TAG_REGEX = Regex("<[^>]*>")
        private val HTML_ENTITY_REGEX = Regex("&(#[xX]?[0-9a-fA-F]+|[a-zA-Z]+);")
        private val TOTAL_EPISODES_REGEX = Regex("(\\d+)\\s*话")
        private val WEEKDAY_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    }
}
