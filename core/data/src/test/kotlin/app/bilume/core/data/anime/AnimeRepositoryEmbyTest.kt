package app.bilume.core.data.anime

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.FakeSettingsRepository
import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.model.AnimeSource
import app.bilume.core.network.anime.EmbyConnection
import app.bilume.core.network.anime.EmbyEpisode
import app.bilume.core.network.anime.EmbySeries
import app.bilume.core.network.anime.EmbySeriesPage
import app.bilume.core.network.anime.EmbyUrls
import kotlin.test.assertIs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeRepositoryEmbyTest {
    private val baseUrl = "http://emby.local:8096"
    private val apiKey = "emby-key"
    private val embyFixture = EmbyConfig(
        baseUrl = baseUrl,
        apiKey = apiKey,
        userId = "user-1",
        userName = "客厅",
        serverName = "家庭影院",
    )

    private suspend fun FakeSettingsRepository.withEmby() {
        assertTrue(saveEmbyConfig(embyFixture))
    }

    @Test
    fun saveEmbyConfig_validatesTestsAndPersistsThenClears() = runTest {
        val settings = FakeSettingsRepository()
        val emby = RecordingEmbyEndpoint()
        val repo = animeRepository(settings = settings, emby = emby)

        assertNull(repo.observeEmbyConfig().first())

        val badUrl = assertIsFailure(repo.saveEmbyConfig("ftp://emby.local", "key"))
        assertTrue(failureMessage(badUrl).contains("仅支持 http 或 https"))
        val blankKey = assertIsFailure(repo.saveEmbyConfig(baseUrl, "   "))
        assertTrue(failureMessage(blankKey).contains("API Key 不能为空"))
        assertTrue(emby.testConnectionCalls.isEmpty())
        assertNull(settings.embyConfig.firstValue())

        emby.testConnectionHandler = { _, _ ->
            AppResult.Success(EmbyConnection(userId = "u-9", userName = "客厅", serverName = "家庭影院"))
        }
        val saved = assertIsSuccess(repo.saveEmbyConfig("emby.example.com/", "  key-9  "))

        assertEquals("https://emby.example.com", saved.baseUrl)
        assertEquals("u-9", saved.userId)
        assertEquals("客厅", saved.userName)
        assertEquals("家庭影院", saved.serverName)
        assertEquals(listOf("https://emby.example.com" to "key-9"), emby.testConnectionCalls)
        val stored = settings.embyConfig.firstValue()
        assertNotNull(stored)
        assertEquals("key-9", stored?.apiKey)
        assertEquals("u-9", stored?.userId)
        assertEquals(saved, repo.observeEmbyConfig().first())

        assertEquals(AppResult.Success(Unit), repo.clearEmbyConfig())
        assertNull(settings.embyConfig.firstValue())
        assertNull(repo.observeEmbyConfig().first())
    }

    @Test
    fun saveEmbyConfig_connectionOrStorageFailureKeepsOldConfig() = runTest {
        val settings = FakeSettingsRepository()
        val emby = RecordingEmbyEndpoint()
        val repo = animeRepository(settings = settings, emby = emby)
        emby.testConnectionHandler = { _, _ ->
            AppResult.Success(EmbyConnection("u-old", "旧用户", "旧服务器"))
        }
        assertIsSuccess(repo.saveEmbyConfig(baseUrl, "old-key"))
        val old = settings.embyConfig.firstValue()

        emby.testConnectionHandler = { _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        val connectionFailure = assertIsFailure(repo.saveEmbyConfig("http://new.local", "new-key"))
        assertEquals(AppError.NetworkUnavailable, (connectionFailure as AppResult.Failure).error)
        assertEquals(old, settings.embyConfig.firstValue())

        emby.testConnectionHandler = { _, _ ->
            AppResult.Success(EmbyConnection("u-new", "新用户", "新服务器"))
        }
        settings.failSourceConfigSave = true
        val saveFailure = assertIsFailure(repo.saveEmbyConfig("http://new.local", "new-key"))
        assertTrue(failureMessage(saveFailure).contains("保存失败"))
        assertEquals(old, settings.embyConfig.firstValue())

        settings.failSourceConfigSave = true
        assertIsFailure(repo.clearEmbyConfig())
        assertEquals(old, settings.embyConfig.firstValue())
    }

    @Test
    fun embyMethods_missingConfigReturnClearFailureWithoutEndpointCalls() = runTest {
        val settings = FakeSettingsRepository()
        val emby = RecordingEmbyEndpoint()
        val repo = animeRepository(settings = settings, emby = emby)

        val popular = assertIsFailure(repo.embyPopular())
        assertTrue(failureMessage(popular).contains("尚未配置 Emby 源"))
        val search = assertIsFailure(repo.embySearch("番剧"))
        assertTrue(failureMessage(search).contains("尚未配置 Emby 源"))
        val detail = assertIsFailure(repo.embyDetail("s1"))
        assertTrue(failureMessage(detail).contains("尚未配置 Emby 源"))
        val play = assertIsFailure(repo.embyPlayRequest("e1"))
        assertTrue(failureMessage(play).contains("尚未配置 Emby 源"))
        assertTrue(emby.listSeriesCalls.isEmpty())
        assertTrue(emby.searchSeriesCalls.isEmpty())
        assertTrue(emby.seriesDetailCalls.isEmpty())
        assertTrue(emby.testConnectionCalls.isEmpty())
    }

    @Test
    fun embyPopular_mapsSubjectFieldsPaginationAndCoverUrl() = runTest {
        val settings = FakeSettingsRepository().also { it.withEmby() }
        val emby = RecordingEmbyEndpoint()
        emby.listSeriesHandler = { _, _, _, _, _ ->
            AppResult.Success(
                EmbySeriesPage(
                    items = listOf(
                        EmbySeries(
                            id = "series-1",
                            name = "葬送的芙莉莲",
                            overview = "简介",
                            productionYear = 2023,
                            communityRating = 9.2,
                            genres = listOf("动画", "奇幻"),
                            imageTag = "tag-1",
                            backdropImageTag = "bd-1",
                        ),
                    ),
                    total = 30,
                    hasMore = true,
                ),
            )
        }
        val repo = animeRepository(settings = settings, emby = emby)

        val page = assertIsSuccess(repo.embyPopular(page = 2, pageSize = 10))

        assertEquals(2, page.page)
        assertTrue(page.hasNext)
        val subject = page.items.single()
        assertTrue(subject.id > 0L)
        assertEquals(AnimeSource.EMBY, subject.source)
        assertEquals("series-1", subject.externalId)
        assertEquals("葬送的芙莉莲", subject.name)
        assertEquals("", subject.nameCn)
        assertEquals("简介", subject.summary)
        assertEquals(EmbyUrls.coverUrl(baseUrl, "series-1", apiKey, "tag-1"), subject.coverUrl)
        assertEquals(9.2, subject.rating!!, 0.0001)
        assertEquals(listOf("动画", "奇幻"), subject.tags)
        assertNull(subject.rank)
        assertNull(subject.totalEpisodes)
        assertEquals("", subject.airDate)
        assertNull(subject.airWeekday)
        assertEquals("", subject.subtitle)
        assertEquals("", subject.indexShow)
        assertEquals("", subject.badge)
        assertTrue(subject.areas.isEmpty())

        val call = emby.listSeriesCalls.single()
        assertEquals(baseUrl, call.baseUrl)
        assertEquals(apiKey, call.apiKey)
        assertEquals("user-1", call.userId)
        assertEquals(10, call.startIndex)
        assertEquals(10, call.limit)

        // 相同 externalId 的映射 id 稳定。
        val again = assertIsSuccess(repo.embyPopular(page = 2, pageSize = 10))
        assertEquals(subject.id, again.items.single().id)
    }

    @Test
    fun embyPopular_clampsInvalidPageAndPageSize() = runTest {
        val settings = FakeSettingsRepository().also { it.withEmby() }
        val emby = RecordingEmbyEndpoint()
        val repo = animeRepository(settings = settings, emby = emby)

        val page = assertIsSuccess(repo.embyPopular(page = 0, pageSize = 500))

        assertEquals(1, page.page)
        assertFalse(page.hasNext)
        assertTrue(page.items.isEmpty())
        val call = emby.listSeriesCalls.single()
        assertEquals(0, call.startIndex)
        assertEquals(AnimeRepository.MAX_EMBY_PAGE_SIZE, call.limit)
    }

    @Test
    fun embySearch_blankReturnsEmptyAndMappedQuerySendsTrimmedParams() = runTest {
        val settings = FakeSettingsRepository().also { it.withEmby() }
        val emby = RecordingEmbyEndpoint()
        emby.searchSeriesHandler = { _, _, _, query, _, _ ->
            AppResult.Success(
                EmbySeriesPage(
                    items = listOf(EmbySeries(id = "s-$query", name = "命中 $query")),
                    total = 1,
                    hasMore = false,
                ),
            )
        }
        val repo = animeRepository(settings = settings, emby = emby)

        assertEquals(AppResult.Success(emptyList<app.bilume.core.model.AnimeSubject>()), repo.embySearch("   "))
        assertTrue(emby.searchSeriesCalls.isEmpty())

        val results = assertIsSuccess(repo.embySearch("  巨人  ", page = 2, pageSize = 5))
        val subject = results.single()
        assertEquals("s-巨人", subject.externalId)
        assertEquals("命中 巨人", subject.name)
        assertEquals(AnimeSource.EMBY, subject.source)
        val call = emby.searchSeriesCalls.single()
        assertEquals("巨人", call.query)
        assertEquals(5, call.startIndex)
        assertEquals(5, call.limit)
    }

    @Test
    fun embyDetail_mapsSeriesAndEpisodes() = runTest {
        val settings = FakeSettingsRepository().also { it.withEmby() }
        val emby = RecordingEmbyEndpoint()
        emby.seriesDetailHandler = { _, _, _, _ ->
            AppResult.Success(
                EmbySeries(
                    id = "s1",
                    name = "番剧",
                    overview = "简介",
                    communityRating = 8.7,
                    genres = listOf("奇幻"),
                    imageTag = "img-tag",
                ),
            )
        }
        emby.episodesHandler = { _, _, _, _ ->
            AppResult.Success(
                listOf(
                    EmbyEpisode(
                        id = "ep-1",
                        name = "第1话",
                        seriesId = "s1",
                        seasonNumber = 1,
                        episodeNumber = 2,
                        overview = "概述",
                        durationMs = 1_440_000L,
                        container = "mp4",
                    ),
                    EmbyEpisode(id = "ep-2", name = "", seriesId = "s1"),
                ),
            )
        }
        val repo = animeRepository(settings = settings, emby = emby)

        val detail = assertIsSuccess(repo.embyDetail("  s1  "))

        assertEquals("s1", detail.subject.externalId)
        assertEquals(AnimeSource.EMBY, detail.subject.source)
        assertEquals(2, detail.episodes.size)
        val first = detail.episodes[0]
        assertTrue(first.id > 0L)
        assertEquals(detail.subject.id, first.subjectId)
        assertEquals(2.0, first.sort, 0.0001)
        assertEquals("第1话", first.title)
        assertEquals("", first.titleCn)
        assertEquals("概述", first.description)
        assertEquals("24:00", first.duration)
        assertEquals("ep-1", first.externalId)
        assertEquals("", first.bvid)
        assertEquals(0L, first.cid)
        assertTrue(first.playable)
        val second = detail.episodes[1]
        assertEquals(0.0, second.sort, 0.0001)
        assertEquals("", second.duration)
        assertEquals("ep-2", second.externalId)
        assertTrue(second.playable)
        assertEquals("s1", emby.seriesDetailCalls.single().third)
        assertEquals("s1", emby.episodesCalls.single().third)
    }

    @Test
    fun embyDetail_passesEndpointFailuresThrough() = runTest {
        val settings = FakeSettingsRepository().also { it.withEmby() }
        val emby = RecordingEmbyEndpoint()
        emby.seriesDetailHandler = { _, _, _, _ -> AppResult.Failure(AppError.Timeout) }
        assertEquals(AppResult.Failure(AppError.Timeout), animeRepository(settings = settings, emby = emby).embyDetail("s1"))

        emby.seriesDetailHandler = { _, _, _, id -> AppResult.Success(EmbySeries(id = id, name = "番剧")) }
        emby.episodesHandler = { _, _, _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        assertEquals(
            AppResult.Failure(AppError.NetworkUnavailable),
            animeRepository(settings = settings, emby = emby).embyDetail("s1"),
        )
    }

    @Test
    fun embyPlayRequest_buildsHeaderAuthUrlAndMediaType() = runTest {
        val settings = FakeSettingsRepository().also { it.withEmby() }
        val repo = animeRepository(settings = settings, emby = RecordingEmbyEndpoint())

        val progressive = assertIsSuccess(repo.embyPlayRequest("ep-1"))
        assertEquals(EmbyUrls.streamUrl(baseUrl, "ep-1"), progressive.url)
        assertEquals(mapOf("X-Emby-Token" to apiKey), progressive.headers)
        assertEquals(EmbyPlayMediaType.Progressive, progressive.mediaType)
        assertTrue(progressive.url.contains("Static=true"))
        assertTrue(progressive.url.contains("MediaSourceId=ep-1"))
        assertFalse(progressive.url.contains("api_key"))
        assertFalse(progressive.url.contains(apiKey))

        assertEquals(
            EmbyPlayMediaType.Hls,
            assertIsSuccess(repo.embyPlayRequest("ep-2", container = "M3U8")).mediaType,
        )
        assertEquals(
            EmbyPlayMediaType.Hls,
            assertIsSuccess(repo.embyPlayRequest("video.m3u8?x=1", container = "mp4")).mediaType,
        )
        assertEquals(
            EmbyPlayMediaType.Progressive,
            assertIsSuccess(repo.embyPlayRequest("ep-2", container = "mp4")).mediaType,
        )
        val blank = assertIsFailure(repo.embyPlayRequest("   "))
        assertTrue(failureMessage(blank).contains("剧集 ID 不能为空"))
    }

    @Test
    fun animeSubjectCodec_roundTripsEmbyFieldsAndDefaultsLegacyPayload() {
        val subject = app.bilume.core.model.AnimeSubject(
            id = 123L,
            name = "Emby 条目",
            nameCn = "",
            source = AnimeSource.EMBY,
            subtitle = "副标题",
            indexShow = "全12话",
            badge = "徽章",
            areas = listOf("日本"),
            externalId = "series-1",
        )
        assertEquals(subject, AnimeSubjectCodec.decode(AnimeSubjectCodec.encode(subject)))

        val legacy = AnimeSubjectCodec.decode("""{"id":9,"name":"旧番","nameCn":"旧番"}""")
        assertNotNull(legacy)
        assertEquals(AnimeSource.BANGUMI, legacy?.source)
        assertEquals("", legacy?.externalId)
        assertTrue(legacy?.areas?.isEmpty() == true)
    }
}

private fun <T> assertIsSuccess(result: AppResult<T>): T {
    val success = result as? AppResult.Success<T> ?: error("Expected success but was $result")
    return success.value
}

private fun assertIsFailure(result: AppResult<*>): AppResult.Failure =
    result as? AppResult.Failure ?: error("Expected failure but was $result")

private fun failureMessage(failure: AppResult.Failure): String = when (val error = failure.error) {
    is AppError.Api -> error.message
    is AppError.Parse -> error.cause
    is AppError.Unknown -> error.cause?.message.orEmpty()
    else -> error.toString()
}

private suspend fun Flow<EmbyConfig?>.firstValue(): EmbyConfig? = first()
