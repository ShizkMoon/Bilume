package app.bilume.core.data.anime

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import app.bilume.core.model.SearchResult
import app.bilume.core.network.anime.AnimeRuleFetcher
import app.bilume.core.network.anime.BangumiEndpoint
import app.bilume.core.network.anime.DandanplayComment
import app.bilume.core.network.anime.DandanplayEndpoint
import app.bilume.core.network.anime.DandanplayEpisode
import app.bilume.core.network.anime.EmbyConnection
import app.bilume.core.network.anime.EmbyEndpoint
import app.bilume.core.network.anime.EmbyEpisode
import app.bilume.core.network.anime.EmbySeries
import app.bilume.core.network.anime.EmbySeriesPage
import java.util.Collections

data class EmbySeriesCall(
    val baseUrl: String,
    val apiKey: String,
    val userId: String,
    val startIndex: Int,
    val limit: Int,
    val query: String? = null,
)

internal class RecordingEmbyEndpoint : EmbyEndpoint {
    val testConnectionCalls = Collections.synchronizedList(ArrayList<Pair<String, String>>())
    val listSeriesCalls = Collections.synchronizedList(ArrayList<EmbySeriesCall>())
    val searchSeriesCalls = Collections.synchronizedList(ArrayList<EmbySeriesCall>())
    val seriesDetailCalls = Collections.synchronizedList(ArrayList<Triple<String, String, String>>())
    val episodesCalls = Collections.synchronizedList(ArrayList<Triple<String, String, String>>())

    var testConnectionHandler: suspend (String, String) -> AppResult<EmbyConnection> = { _, _ ->
        AppResult.Success(EmbyConnection(userId = "user-1", userName = "客厅", serverName = "家庭影院"))
    }
    var listSeriesHandler: suspend (String, String, String, Int, Int) -> AppResult<EmbySeriesPage> =
        { _, _, _, _, _ -> AppResult.Success(EmbySeriesPage(emptyList(), 0, false)) }
    var searchSeriesHandler: suspend (String, String, String, String, Int, Int) -> AppResult<EmbySeriesPage> =
        { _, _, _, _, _, _ -> AppResult.Success(EmbySeriesPage(emptyList(), 0, false)) }
    var seriesDetailHandler: suspend (String, String, String, String) -> AppResult<EmbySeries> = { _, _, _, id ->
        AppResult.Success(EmbySeries(id = id, name = "详情"))
    }
    var episodesHandler: suspend (String, String, String, String) -> AppResult<List<EmbyEpisode>> =
        { _, _, _, _ -> AppResult.Success(emptyList()) }

    override suspend fun testConnection(baseUrl: String, apiKey: String): AppResult<EmbyConnection> {
        testConnectionCalls += baseUrl to apiKey
        return testConnectionHandler(baseUrl, apiKey)
    }

    override suspend fun listSeries(
        baseUrl: String,
        apiKey: String,
        userId: String,
        startIndex: Int,
        limit: Int,
    ): AppResult<EmbySeriesPage> {
        listSeriesCalls += EmbySeriesCall(baseUrl, apiKey, userId, startIndex, limit)
        return listSeriesHandler(baseUrl, apiKey, userId, startIndex, limit)
    }

    override suspend fun searchSeries(
        baseUrl: String,
        apiKey: String,
        userId: String,
        query: String,
        startIndex: Int,
        limit: Int,
    ): AppResult<EmbySeriesPage> {
        searchSeriesCalls += EmbySeriesCall(baseUrl, apiKey, userId, startIndex, limit, query)
        return searchSeriesHandler(baseUrl, apiKey, userId, query, startIndex, limit)
    }

    override suspend fun seriesDetail(
        baseUrl: String,
        apiKey: String,
        userId: String,
        seriesId: String,
    ): AppResult<EmbySeries> {
        seriesDetailCalls += Triple(baseUrl, apiKey, seriesId)
        return seriesDetailHandler(baseUrl, apiKey, userId, seriesId)
    }

    override suspend fun episodes(
        baseUrl: String,
        apiKey: String,
        userId: String,
        seriesId: String,
    ): AppResult<List<EmbyEpisode>> {
        episodesCalls += Triple(baseUrl, apiKey, seriesId)
        return episodesHandler(baseUrl, apiKey, userId, seriesId)
    }
}

data class DandanplaySearchCall(
    val anime: String,
    val episode: String,
    val appId: String,
    val appSecret: String,
)

data class DandanplayCommentsCall(
    val episodeId: Long,
    val appId: String,
    val appSecret: String,
)

internal class RecordingDandanplayEndpoint : DandanplayEndpoint {
    val searchCalls = Collections.synchronizedList(ArrayList<DandanplaySearchCall>())
    val commentsCalls = Collections.synchronizedList(ArrayList<DandanplayCommentsCall>())

    var searchHandler: suspend (String, String, String, String) -> AppResult<List<DandanplayEpisode>> =
        { _, _, _, _ -> AppResult.Success(emptyList()) }
    var commentsHandler: suspend (Long, String, String) -> AppResult<List<DandanplayComment>> =
        { _, _, _ -> AppResult.Success(emptyList()) }

    override suspend fun search(
        anime: String,
        episode: String,
        appId: String,
        appSecret: String,
    ): AppResult<List<DandanplayEpisode>> {
        searchCalls += DandanplaySearchCall(anime, episode, appId, appSecret)
        return searchHandler(anime, episode, appId, appSecret)
    }

    override suspend fun comments(
        episodeId: Long,
        appId: String,
        appSecret: String,
    ): AppResult<List<DandanplayComment>> {
        commentsCalls += DandanplayCommentsCall(episodeId, appId, appSecret)
        return commentsHandler(episodeId, appId, appSecret)
    }
}

internal class RecordingDanmakuPort : AnimeDanmakuPort {
    val searchCalls = Collections.synchronizedList(ArrayList<String>())
    val cidCalls = Collections.synchronizedList(ArrayList<String>())
    val segmentCalls = Collections.synchronizedList(ArrayList<Pair<Long, Int>>())

    var searchHandler: suspend (String) -> AppResult<SearchResult> = { keyword ->
        AppResult.Success(SearchResult(keyword = keyword, type = app.bilume.core.model.SearchType.Video))
    }
    var cidHandler: suspend (String) -> AppResult<Long> = { AppResult.Success(0L) }
    var segmentHandler: suspend (Long, Int) -> AppResult<DanmakuSegment> = { cid, segmentIndex ->
        AppResult.Success(DanmakuSegment(cid = cid, segmentIndex = segmentIndex, items = emptyList(), fetchedAtMs = 0L))
    }

    override suspend fun searchVideos(keyword: String): AppResult<SearchResult> {
        searchCalls += keyword
        return searchHandler(keyword)
    }

    override suspend fun videoCid(bvid: String): AppResult<Long> {
        cidCalls += bvid
        return cidHandler(bvid)
    }

    override suspend fun loadSegment(cid: Long, segmentIndex: Int): AppResult<DanmakuSegment> {
        segmentCalls += cid to segmentIndex
        return segmentHandler(cid, segmentIndex)
    }
}

internal class StubBangumiEndpoint : BangumiEndpoint {
    override suspend fun searchSubjects(keyword: String, limit: Int): AppResult<List<AnimeSubject>> =
        AppResult.Success(emptyList())

    override suspend fun calendar(): AppResult<List<AnimeCalendarDay>> = AppResult.Success(emptyList())

    override suspend fun subjectDetail(subjectId: Long): AppResult<AnimeSubjectDetail> =
        AppResult.Failure(AppError.Unknown(IllegalStateException("stub")))
}

internal class StubAnimeRuleEngine : AnimeRuleEngine {
    override suspend fun search(ruleJson: String, keyword: String): AppResult<List<RuleSearchItem>> =
        AppResult.Success(emptyList())

    override suspend fun chapters(ruleJson: String, detailUrl: String): AppResult<List<RuleChapterRoad>> =
        AppResult.Success(emptyList())
}

internal class StubAnimeRuleFetcher : AnimeRuleFetcher {
    override suspend fun fetch(url: String): AppResult<String> = AppResult.Success("{}")
}

internal fun kotlinx.coroutines.test.TestScope.animeRepository(
    settings: app.bilume.core.datastore.SettingsRepository? = app.bilume.core.data.support.FakeSettingsRepository(),
    emby: EmbyEndpoint? = RecordingEmbyEndpoint(),
    dandanplay: DandanplayEndpoint? = RecordingDandanplayEndpoint(),
    danmaku: AnimeDanmakuPort = RecordingDanmakuPort(),
    clockMs: () -> Long = { System.currentTimeMillis() },
): AnimeRepository = AnimeRepository(
    bangumiEndpoint = StubBangumiEndpoint(),
    ruleEngine = StubAnimeRuleEngine(),
    ruleFetcher = StubAnimeRuleFetcher(),
    danmaku = danmaku,
    database = null,
    dispatchers = testDispatchers(),
    clockMs = clockMs,
    biliAnimeEndpoint = null,
    settingsRepository = settings,
    embyEndpoint = emby,
    dandanplayEndpoint = dandanplay,
    danmakuScope = this,
)
