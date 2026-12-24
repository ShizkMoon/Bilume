package app.bilume.core.network.anime

import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.network.arrayOrNull
import app.bilume.core.network.asStringOrNull
import app.bilume.core.network.doubleOrNull
import app.bilume.core.network.intOrNull
import app.bilume.core.network.longOrNull
import app.bilume.core.network.obj
import app.bilume.core.network.objects
import app.bilume.core.network.string
import app.bilume.core.network.stringOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

const val ANIME_USER_AGENT = "Bilume/1.0 (Android)"

/**
 * Bangumi 公共条目接口：搜索、放送日历与条目详情。
 */
interface BangumiEndpoint {
    suspend fun searchSubjects(keyword: String, limit: Int = 20): AppResult<List<AnimeSubject>>

    suspend fun calendar(): AppResult<List<AnimeCalendarDay>>

    suspend fun subjectDetail(subjectId: Long): AppResult<AnimeSubjectDetail>
}

class HttpBangumiEndpoint(
    private val httpClient: OkHttpClient,
    private val baseUrl: HttpUrl = "https://api.bgm.tv".toHttpUrl(),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    },
) : BangumiEndpoint {
    override suspend fun searchSubjects(keyword: String, limit: Int): AppResult<List<AnimeSubject>> =
        runCatchingApp {
            withContext(Dispatchers.IO) {
                val url = baseUrl.newBuilder()
                    .addPathSegments("v0/search/subjects")
                    .addQueryParameter("limit", limit.toString())
                    .addQueryParameter("offset", "0")
                    .build()
                val body = buildJsonObject {
                    put("keyword", keyword)
                    put("sort", "match")
                    putJsonObject("filter") {
                        putJsonArray("type") { add(2) }
                        put("nsfw", false)
                    }
                }.toString()
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", ANIME_USER_AGENT)
                    .header("Accept", "application/json")
                    .post(body.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                parseSearchSubjects(fetchText(request, SEARCH_PATH))
            }
        }

    override suspend fun calendar(): AppResult<List<AnimeCalendarDay>> = runCatchingApp {
        withContext(Dispatchers.IO) {
            val url = baseUrl.newBuilder()
                .addPathSegments("calendar")
                .build()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", ANIME_USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()
            parseCalendar(fetchText(request, CALENDAR_PATH))
        }
    }

    override suspend fun subjectDetail(subjectId: Long): AppResult<AnimeSubjectDetail> =
        runCatchingApp {
            withContext(Dispatchers.IO) {
                val url = baseUrl.newBuilder()
                    .addPathSegments("v0/subjects")
                    .addPathSegment(subjectId.toString())
                    .build()
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", ANIME_USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build()
                val root = parseJsonElement(fetchText(request, SUBJECT_PATH), SUBJECT_PATH) as? JsonObject
                    ?: throw AppException(AppError.Parse(SUBJECT_PATH, "响应不是 JSON 对象"))
                val parsedSubject = parseSubject(root, fallbackNameCn = true)
                val episodes = loadEpisodes(subjectId)
                val subject = parsedSubject.copy(
                    totalEpisodes = parsedSubject.totalEpisodes ?: episodes.size,
                )
                AnimeSubjectDetail(subject = subject, episodes = episodes)
            }
        }

    private suspend fun loadEpisodes(subjectId: Long): List<AnimeEpisode> {
        val episodes = mutableListOf<AnimeEpisode>()
        var offset = 0
        var pageIndex = 0
        var total: Int? = null
        while (pageIndex < MAX_EPISODE_PAGES) {
            val url = baseUrl.newBuilder()
                .addPathSegments("v0/episodes")
                .addQueryParameter("subject_id", subjectId.toString())
                .addQueryParameter("type", "0")
                .addQueryParameter("limit", EPISODE_PAGE_SIZE.toString())
                .addQueryParameter("offset", offset.toString())
                .build()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", ANIME_USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()
            val page = parseEpisodesPage(fetchText(request, EPISODES_PATH), subjectId)
            episodes += page.episodes
            if (page.total != null) total = page.total
            pageIndex++
            val fetchedUntil = offset + EPISODE_PAGE_SIZE
            val knownTotal = total
            if (page.episodes.isEmpty() || knownTotal == null || knownTotal <= fetchedUntil) break
            offset += EPISODE_PAGE_SIZE
        }
        return episodes.sortedBy { it.sort }.take(MAX_EPISODES)
    }

    private suspend fun fetchText(request: Request, path: String): String =
        httpClient.fetchBoundedText(
            request = request,
            maxBytes = MAX_RESPONSE_BYTES,
            path = path,
            errorPrefix = "Bangumi 请求失败",
        )

    private fun parseJsonElement(text: String, path: String): JsonElement {
        if (text.isBlank()) {
            throw AppException(AppError.Parse(path, "响应体为空"))
        }
        return try {
            json.parseToJsonElement(text)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            throw AppException(
                AppError.Parse(path, throwable.message ?: throwable::class.simpleName.orEmpty()),
                throwable,
            )
        }
    }

    private fun parseSearchSubjects(text: String): List<AnimeSubject> {
        val root = parseJsonElement(text, SEARCH_PATH) as? JsonObject
            ?: throw AppException(AppError.Parse(SEARCH_PATH, "响应不是 JSON 对象"))
        val data = root.arrayOrNull("data")
            ?: throw AppException(AppError.Parse(SEARCH_PATH, "响应缺少 data"))
        return data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            parseSubject(obj, fallbackNameCn = false)
        }
    }

    private fun parseCalendar(text: String): List<AnimeCalendarDay> {
        val root = parseJsonElement(text, CALENDAR_PATH) as? JsonArray
            ?: throw AppException(AppError.Parse(CALENDAR_PATH, "响应不是 JSON 数组"))
        return root.mapIndexedNotNull { index, element ->
            val obj = element as? JsonObject ?: return@mapIndexedNotNull null
            val weekdayObj = obj.obj("weekday")
            val weekday = weekdayObj?.intOrNull("id") ?: (index + 1)
            AnimeCalendarDay(
                weekday = weekday,
                label = calendarLabel(weekdayObj, weekday),
                subjects = obj.objects("items").map { parseSubject(it, fallbackNameCn = false) },
            )
        }
    }

    private fun calendarLabel(weekday: JsonObject?, weekdayId: Int): String {
        val cn = weekday?.stringOrNull("cn")?.trim().orEmpty()
        if (cn.isNotEmpty()) return cn
        val en = weekday?.stringOrNull("en")?.trim().orEmpty()
        if (en.isNotEmpty()) return en
        val ja = weekday?.stringOrNull("ja")?.trim().orEmpty()
        if (ja.isNotEmpty()) return ja
        return WEEKDAY_LABELS.getOrNull(weekdayId - 1) ?: "周$weekdayId"
    }

    private fun parseEpisodesPage(text: String, subjectId: Long): EpisodesPage {
        val root = parseJsonElement(text, EPISODES_PATH) as? JsonObject
            ?: throw AppException(AppError.Parse(EPISODES_PATH, "响应不是 JSON 对象"))
        val data = root.arrayOrNull("data")
            ?: throw AppException(AppError.Parse(EPISODES_PATH, "响应缺少 data"))
        val episodes = data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val type = obj.intOrNull("type")
            if (type != null && type != 0) return@mapNotNull null
            parseEpisode(obj, subjectId)
        }
        return EpisodesPage(total = root.intOrNull("total"), episodes = episodes)
    }

    private fun parseEpisode(obj: JsonObject, subjectId: Long): AnimeEpisode = AnimeEpisode(
        id = obj.longOrNull("id") ?: 0L,
        subjectId = subjectId,
        sort = obj.doubleOrNull("sort") ?: obj.doubleOrNull("ep") ?: 0.0,
        title = obj.string("name"),
        titleCn = obj.string("name_cn"),
        airDate = obj.stringOrNull("air_date")
            ?: obj.stringOrNull("airDate")
            ?: obj.stringOrNull("airdate")
            ?: "",
        duration = obj.stringOrNull("duration") ?: "",
        description = obj.stringOrNull("desc")
            ?: obj.stringOrNull("description")
            ?: obj.stringOrNull("summary")
            ?: "",
    )

    private fun parseSubject(obj: JsonObject, fallbackNameCn: Boolean): AnimeSubject {
        val name = obj.string("name")
        val rawNameCn = obj.string("name_cn")
        val nameCn = if (fallbackNameCn && rawNameCn.isBlank()) name else rawNameCn
        val ratingObj = obj.obj("rating")
        val totalEpisodes = obj.intOrNull("eps")?.takeIf { it > 0 }
            ?: obj.intOrNull("total_episodes")?.takeIf { it > 0 }
        return AnimeSubject(
            id = obj.longOrNull("id") ?: 0L,
            name = name,
            nameCn = nameCn,
            summary = obj.string("summary"),
            coverUrl = parseCover(obj),
            rating = ratingObj?.doubleOrNull("score"),
            rank = ratingObj?.intOrNull("rank")?.takeIf { it > 0 },
            tags = parseTags(obj),
            totalEpisodes = totalEpisodes,
            airDate = obj.stringOrNull("date")
                ?: obj.stringOrNull("air_date")
                ?: "",
            airWeekday = obj.intOrNull("air_weekday") ?: obj.intOrNull("airWeekday"),
        )
    }

    private fun parseCover(obj: JsonObject): String {
        val images = obj["images"]
        if (images is JsonPrimitive) {
            val value = images.asStringOrNull()?.trim().orEmpty()
            if (value.isNotEmpty()) return normalizeCoverUrl(value)
        }
        val imageObj = obj.obj("images") ?: return ""
        for (key in COVER_KEYS) {
            val value = imageObj.stringOrNull(key)?.trim().orEmpty()
            if (value.isNotEmpty()) return normalizeCoverUrl(value)
        }
        return ""
    }

    private fun normalizeCoverUrl(url: String): String =
        if (url.startsWith("http://", ignoreCase = true)) {
            "https://" + url.substring("http://".length)
        } else {
            url
        }

    private fun parseTags(obj: JsonObject): List<String> {
        val tags = obj.arrayOrNull("tags") ?: return emptyList()
        return tags.mapNotNull { element ->
            when (element) {
                is JsonObject -> element.stringOrNull("name")
                is JsonPrimitive -> element.asStringOrNull()
                else -> null
            }?.trim()?.takeIf { it.isNotEmpty() }
        }.take(MAX_TAGS)
    }

    private data class EpisodesPage(
        val total: Int?,
        val episodes: List<AnimeEpisode>,
    )

    companion object {
        private const val SEARCH_PATH = "bangumi.search"
        private const val CALENDAR_PATH = "bangumi.calendar"
        private const val SUBJECT_PATH = "bangumi.subject"
        private const val EPISODES_PATH = "bangumi.episodes"
        private const val EPISODE_PAGE_SIZE = 200
        private const val MAX_EPISODE_PAGES = 5
        private const val MAX_EPISODES = 1000
        private const val MAX_TAGS = 12

        /** Bangumi 单次响应体上限：4 MiB，防止恶意或异常大响应占满内存。 */
        internal const val MAX_RESPONSE_BYTES: Long = 4L * 1024L * 1024L
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val COVER_KEYS = listOf("large", "common", "medium", "small", "grid")
        private val WEEKDAY_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    }
}
