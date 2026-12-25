package app.bilume.core.data.anime

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.danmaku.DanmakuSession
import app.bilume.core.danmaku.DanmakuViewport
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.data.support.FakeSettingsRepository
import app.bilume.core.data.support.testVideo
import app.bilume.core.datastore.DandanplayConfig
import app.bilume.core.model.SearchItem
import app.bilume.core.model.SearchResult
import app.bilume.core.model.SearchType
import app.bilume.core.network.anime.DandanplayComment
import app.bilume.core.network.anime.DandanplayEpisode
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertIs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeRepositoryDandanplayTest {
    private val enabledConfig = DandanplayConfig(appId = "app", appSecret = "secret", enabled = true)
    private val dandanCandidate = DanmakuCandidate(
        cid = 0L,
        bvid = "",
        title = "第1话",
        author = "弹弹play",
        provider = DANMAKU_PROVIDER_DANDANPLAY,
        episodeId = 12345L,
    )

    private suspend fun FakeSettingsRepository.enableDandanplay() {
        assertTrue(saveDandanplayConfig(enabledConfig))
    }

    @Test
    fun saveDandanplayConfig_validatesSavesTogglesAndClears() = runTest {
        val settings = FakeSettingsRepository()
        val repo = animeRepository(settings = settings)

        val blankId = assertIsFailure(repo.saveDandanplayConfig(" ", "secret"))
        assertTrue(failureMessage(blankId).contains("AppId 不能为空"))
        val blankSecret = assertIsFailure(repo.saveDandanplayConfig("app", " "))
        assertTrue(failureMessage(blankSecret).contains("AppSecret 不能为空"))
        assertTrue(settings.dandanplayConfig.first() == null)

        val summary = assertIsSuccess(repo.saveDandanplayConfig("  app-1  ", "  secret-1  ", enabled = true))
        assertEquals("app-1", summary.appId)
        assertTrue(summary.enabled)
        assertTrue(summary.configured)
        val stored = settings.dandanplayConfig.first()
        assertEquals(enabledConfig.copy(appId = "app-1", appSecret = "secret-1"), stored)
        assertEquals(summary, repo.observeDandanplayConfig().first())

        val disabled = assertIsSuccess(repo.setDandanplayEnabled(false))
        assertFalse(disabled.enabled)
        assertFalse(settings.dandanplayConfig.first()!!.enabled)
        assertFalse(repo.observeDandanplayConfig().first()!!.enabled)

        val enabledAgain = assertIsSuccess(repo.setDandanplayEnabled(true))
        assertTrue(enabledAgain.enabled)

        assertEquals(AppResult.Success(Unit), repo.clearDandanplayConfig())
        assertTrue(settings.dandanplayConfig.first() == null)
        assertTrue(repo.observeDandanplayConfig().first() == null)

        val noConfig = assertIsFailure(repo.setDandanplayEnabled(true))
        assertTrue(failureMessage(noConfig).contains("尚未配置弹弹play"))
    }

    @Test
    fun saveDandanplayConfig_writeFailureKeepsOldConfig() = runTest {
        val settings = FakeSettingsRepository()
        val repo = animeRepository(settings = settings)
        assertIsSuccess(repo.saveDandanplayConfig("app", "secret"))

        settings.failSourceConfigSave = true

        val failure = assertIsFailure(repo.saveDandanplayConfig("new-app", "new-secret"))
        assertTrue(failureMessage(failure).contains("保存失败"))
        assertEquals(enabledConfig, settings.dandanplayConfig.first())
        assertIsFailure(repo.setDandanplayEnabled(false))
        assertIsFailure(repo.clearDandanplayConfig())
        assertEquals(enabledConfig, settings.dandanplayConfig.first())
    }

    @Test
    fun matchDanmaku_prefersEnabledDandanplayAndDeduplicatesLimits() = runTest {
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        settings.saveDandanplayConfig(DandanplayConfig(" app ", " secret ", enabled = true))
        val dandan = RecordingDandanplayEndpoint()
        val danmaku = RecordingDanmakuPort()
        val episodes = listOf(
            DandanplayEpisode(101L, "番剧", "第1话"),
            DandanplayEpisode(102L, "番剧", "第2话"),
            DandanplayEpisode(101L, "番剧", "重复"),
        ) + (103L..110L).map { DandanplayEpisode(it, "番剧", "第${it}话") }
        dandan.searchHandler = { _, _, _, _ -> AppResult.Success(episodes) }
        val repo = animeRepository(settings = settings, dandanplay = dandan, danmaku = danmaku)

        val candidates = assertIsSuccess(repo.matchDanmaku(" 番剧 ", " 第1话 "))

        assertEquals(AnimeRepository.MAX_DANMAKU_CANDIDATES, candidates.size)
        assertEquals(listOf(101L, 102L, 103L, 104L, 105L), candidates.map { it.episodeId })
        val firstCandidate = candidates.first()
        assertEquals(DANMAKU_PROVIDER_DANDANPLAY, firstCandidate.provider)
        assertEquals(0L, firstCandidate.cid)
        assertEquals("", firstCandidate.bvid)
        assertEquals("第1话", firstCandidate.title)
        assertEquals("弹弹play", firstCandidate.author)
        val call = dandan.searchCalls.single()
        assertEquals("番剧", call.anime)
        assertEquals("第1话", call.episode)
        assertEquals("app", call.appId)
        assertEquals("secret", call.appSecret)
        assertTrue(danmaku.searchCalls.isEmpty())
    }

    @Test
    fun matchDanmaku_fallsBackToBiliOnFailureEmptyOrDisabledDandanplay() = runTest {
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        val dandan = RecordingDandanplayEndpoint()
        val danmaku = RecordingDanmakuPort()
        danmaku.searchHandler = { keyword ->
            AppResult.Success(
                SearchResult(
                    keyword = keyword,
                    type = SearchType.Video,
                    items = listOf(
                        SearchItem.Video(testVideo(bvid = "BV1", cid = 55L, title = "番剧 第1话", upName = "UP")),
                    ),
                ),
            )
        }
        val repo = animeRepository(settings = settings, dandanplay = dandan, danmaku = danmaku)

        dandan.searchHandler = { _, _, _, _ -> AppResult.Failure(AppError.Api(401, "弹弹play 凭证无效或未获授权", app.bilume.core.common.ApiErrorKind.Unauthorized)) }
        val fallback = assertIsSuccess(repo.matchDanmaku("番剧", "第1话"))
        assertEquals(DANMAKU_PROVIDER_BILI, fallback.single().provider)
        assertEquals(55L, fallback.single().cid)
        assertEquals(listOf("番剧 第1话"), danmaku.searchCalls)
        assertEquals("app", dandan.searchCalls.single().appId)

        danmaku.searchCalls.clear()
        dandan.searchHandler = { _, _, _, _ -> AppResult.Success(emptyList()) }
        val emptyDandan = assertIsSuccess(repo.matchDanmaku("番剧", "第1话"))
        assertEquals(DANMAKU_PROVIDER_BILI, emptyDandan.single().provider)
        assertEquals(2, dandan.searchCalls.size)

        // 配置禁用或未配置时不调用弹弹play，直接走 B 站路径。
        val disabledSettings = FakeSettingsRepository().also {
            assertTrue(it.saveDandanplayConfig(enabledConfig.copy(enabled = false)))
        }
        val disabledRepo = animeRepository(settings = disabledSettings, dandanplay = dandan, danmaku = danmaku)
        val disabledResult = assertIsSuccess(disabledRepo.matchDanmaku("番剧", "第1话"))
        assertEquals(DANMAKU_PROVIDER_BILI, disabledResult.single().provider)
        assertEquals(2, dandan.searchCalls.size)

        val noConfigRepo = animeRepository(settings = FakeSettingsRepository(), dandanplay = dandan, danmaku = danmaku)
        assertIsSuccess(noConfigRepo.matchDanmaku("番剧", "第1话"))
        assertEquals(2, dandan.searchCalls.size)

        // 两边都无结果返回空成功列表。
        val emptyBili = RecordingDanmakuPort()
        val noResultsRepo = animeRepository(settings = FakeSettingsRepository(), dandanplay = dandan, danmaku = emptyBili)
        assertEquals(AppResult.Success(emptyList<DanmakuCandidate>()), noResultsRepo.matchDanmaku("番剧", "第1话"))
    }

    @Test
    fun matchDanmaku_fallsBackToBiliWhenDandanplayThrows() = runTest {
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        val dandan = RecordingDandanplayEndpoint()
        val danmaku = RecordingDanmakuPort()
        danmaku.searchHandler = { keyword ->
            AppResult.Success(
                SearchResult(
                    keyword = keyword,
                    type = SearchType.Video,
                    items = listOf(
                        SearchItem.Video(testVideo(bvid = "BV1", cid = 88L, title = "番剧 第1话", upName = "UP")),
                    ),
                ),
            )
        }
        dandan.searchHandler = { _, _, _, _ -> throw IllegalStateException("network interrupted") }
        val repo = animeRepository(settings = settings, dandanplay = dandan, danmaku = danmaku)

        val result = assertIsSuccess(repo.matchDanmaku("番剧", "第1话"))

        assertEquals(DANMAKU_PROVIDER_BILI, result.single().provider)
        assertEquals(88L, result.single().cid)
        assertEquals(listOf("番剧 第1话"), danmaku.searchCalls)
        assertEquals(1, dandan.searchCalls.size)
    }

    @Test
    fun loadDanmakuSegment_mapsFieldsFiltersInvalidAndKeepsStableFallbackIds() = runTest {
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        val dandan = RecordingDandanplayEndpoint()
        val comments = listOf(
            DandanplayComment(9001L, 1.25, 1, 0x112233, "滚动一"),
            DandanplayComment(9002L, 2.0, 2, 0xFFFFFF, "滚动二"),
            DandanplayComment(9003L, 2.5, 3, 0x445566, "滚动三"),
            DandanplayComment(9004L, 3.0, 4, 0xFF0000, "底部"),
            DandanplayComment(9005L, 4.0, 5, 0x00FF00, "顶部"),
            DandanplayComment(0L, 5.0, 1, 0xABCDEF, "无 cid 一"),
            DandanplayComment(0L, 6.0, 1, 0xABCDEF, "无 cid 二"),
            DandanplayComment(9006L, -1.0, 1, 0xFFFFFF, "负时间"),
            DandanplayComment(9007L, 7.0, 1, 0xFFFFFF, "   "),
            DandanplayComment(9008L, 8.0, 99, 0xFFFFFF, "非法模式"),
            DandanplayComment(9009L, Double.NaN, 1, 0xFFFFFF, "非法时间"),
            DandanplayComment(9010L, 3_000_000.0, 1, 0xFFFFFF, "超出范围"),
        )
        dandan.commentsHandler = { _, _, _ -> AppResult.Success(comments) }
        val repo = animeRepository(settings = settings, dandanplay = dandan)

        val segment = assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0))

        assertEquals(0L, segment.cid)
        assertEquals(0, segment.segmentIndex)
        assertEquals(7, segment.items.size)
        assertEquals(listOf("滚动一", "滚动二", "滚动三", "底部", "顶部", "无 cid 一", "无 cid 二"), segment.items.map { it.content })
        assertEquals(listOf(1250, 2000, 2500, 3000, 4000, 5000, 6000), segment.items.map { it.progressMs })
        assertEquals(
            listOf(
                DanmakuMode.Scroll,
                DanmakuMode.Scroll,
                DanmakuMode.Scroll,
                DanmakuMode.Bottom,
                DanmakuMode.Top,
                DanmakuMode.Scroll,
                DanmakuMode.Scroll,
            ),
            segment.items.map { it.mode },
        )
        assertEquals(
            listOf(0x112233, 0xFFFFFF, 0x445566, 0xFF0000, 0x00FF00, 0xABCDEF, 0xABCDEF),
            segment.items.map { it.colorRgb },
        )
        assertEquals(9001L, segment.items[0].id)
        assertEquals(9005L, segment.items[4].id)
        val fallbackIds = segment.items.drop(5).map { it.id }
        assertTrue(fallbackIds.all { it > 0L })
        assertEquals(2, fallbackIds.toSet().size)
        val call = dandan.commentsCalls.single()
        assertEquals(12345L, call.episodeId)
        assertEquals("app", call.appId)
        assertEquals("secret", call.appSecret)

        // 新仓库重新拉取，缺失 cid 的 hash id 保持一致。
        val fresh = animeRepository(settings = FakeSettingsRepository().also { it.enableDandanplay() }, dandanplay = dandan)
        val freshSegment = assertIsSuccess(fresh.loadDanmakuSegment(dandanCandidate, 0))
        assertEquals(fallbackIds, freshSegment.items.drop(5).map { it.id })
        assertEquals(2, dandan.commentsCalls.size)
    }

    @Test
    fun loadDanmakuSegment_slicesBySegmentAndFiltersDurationAndTimeBounds() = runTest {
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        val dandan = RecordingDandanplayEndpoint()
        dandan.commentsHandler = { _, _, _ ->
            AppResult.Success(
                listOf(
                    DandanplayComment(1L, 0.5, 1, 0xFFFFFF, "零段"),
                    DandanplayComment(2L, 359.999, 1, 0xFFFFFF, "零段末"),
                    DandanplayComment(3L, 360.0, 1, 0xFFFFFF, "一段首"),
                    DandanplayComment(4L, 719.9, 1, 0xFFFFFF, "一段末"),
                    DandanplayComment(5L, 720.0, 1, 0xFFFFFF, "二段首"),
                ),
            )
        }
        val repo = animeRepository(settings = settings, dandanplay = dandan)

        val zero = assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0))
        assertEquals(listOf(500, 359_999), zero.items.map { it.progressMs })

        val one = assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 1))
        assertEquals(listOf(360_000, 719_900), one.items.map { it.progressMs })
        assertEquals(1, one.segmentIndex)

        val two = assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 2))
        assertEquals(listOf(720_000), two.items.map { it.progressMs })
        assertEquals(1, dandan.commentsCalls.size)

        // durationMs 过滤片段内超出时长的条目；起点已超过时长则直接返回空段且不访问接口。
        val short = assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0, durationMs = 10_000L))
        assertEquals(listOf(500), short.items.map { it.progressMs })
        val beyond = assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 1, durationMs = 10_000L))
        assertTrue(beyond.items.isEmpty())
        assertEquals(1, dandan.commentsCalls.size)
    }

    @Test
    fun loadDanmakuSegment_tracksAbsoluteProgressForDanmakuSession() = runTest {
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        val dandan = RecordingDandanplayEndpoint()
        dandan.commentsHandler = { _, _, _ ->
            AppResult.Success(
                listOf(
                    DandanplayComment(1L, 360.0, 1, 0xFFFFFF, "一段"),
                    DandanplayComment(2L, 361.0, 1, 0xFFFFFF, "一秒后"),
                ),
            )
        }
        val repo = animeRepository(settings = settings, dandanplay = dandan)
        val segment = assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 1))

        val session = DanmakuSession()
        val viewport = DanmakuViewport.full(1000, 1200, 1f)
        val config = DanmakuConfig(areaFraction = 1f)
        session.loadSegment(1, segment.items)
        assertEquals(360_000, segment.items.first().progressMs)

        session.frameAt(359_999L, viewport, config)
        assertEquals(0, session.activeCount)
        session.frameAt(360_000L, viewport, config)
        assertEquals(1, session.activeCount)
    }

    @Test
    fun loadDanmakuSegment_cachesWithTtlAndBoundedLru() = runTest {
        var nowMs = 1_000_000L
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        val dandan = RecordingDandanplayEndpoint()
        dandan.commentsHandler = { _, _, _ ->
            AppResult.Success(listOf(DandanplayComment(1L, 1.0, 1, 0xFFFFFF, "A")))
        }
        val repo = animeRepository(settings = settings, dandanplay = dandan, clockMs = { nowMs })

        assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0))
        assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0))
        assertEquals(1, dandan.commentsCalls.size)

        nowMs += 599_999L
        assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0))
        assertEquals(1, dandan.commentsCalls.size)

        nowMs += 1L
        assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0))
        assertEquals(2, dandan.commentsCalls.size)

        // 最多缓存 8 个 episode，超出后最旧条目重新拉取。
        dandan.commentsCalls.clear()
        for (episodeId in 1L..9L) {
            dandan.commentsHandler = { id, _, _ ->
                AppResult.Success(listOf(DandanplayComment(id, 1.0, 1, 0xFFFFFF, "E$id")))
            }
            assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate.copy(episodeId = episodeId), 0))
        }
        assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate.copy(episodeId = 1L), 0))
        assertEquals(10, dandan.commentsCalls.size)
        assertEquals(2, dandan.commentsCalls.count { it.episodeId == 1L })
    }

    @Test
    fun loadDanmakuSegment_failureIsNotCachedAndConfigSaveInvalidatesCache() = runTest {
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        val dandan = RecordingDandanplayEndpoint()
        var calls = 0
        dandan.commentsHandler = { _, _, _ ->
            calls += 1
            if (calls == 1) {
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Success(listOf(DandanplayComment(1L, 1.0, 1, 0xFFFFFF, "A")))
            }
        }
        val repo = animeRepository(settings = settings, dandanplay = dandan)

        val failed = assertIsFailure(repo.loadDanmakuSegment(dandanCandidate, 0))
        assertEquals(AppError.NetworkUnavailable, failed.error)
        assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0))
        assertEquals(2, dandan.commentsCalls.size)

        assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0))
        assertEquals(2, dandan.commentsCalls.size)

        assertIsSuccess(repo.saveDandanplayConfig("app-2", "secret-2"))
        assertIsSuccess(repo.loadDanmakuSegment(dandanCandidate, 0))
        assertEquals(3, dandan.commentsCalls.size)
        assertEquals("app-2", dandan.commentsCalls.last().appId)
        assertEquals("secret-2", dandan.commentsCalls.last().appSecret)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun loadDanmakuSegment_singleFlightSharesOneRequest() = runTest {
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        val dandan = RecordingDandanplayEndpoint()
        val calls = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()
        dandan.commentsHandler = { _, _, _ ->
            calls.incrementAndGet()
            gate.await()
            AppResult.Success(listOf(DandanplayComment(1L, 1.0, 1, 0xFFFFFF, "A")))
        }
        val repo = animeRepository(settings = settings, dandanplay = dandan)

        val first = async { repo.loadDanmakuSegment(dandanCandidate, 0) }
        runCurrent()
        val second = async { repo.loadDanmakuSegment(dandanCandidate, 0) }
        runCurrent()
        assertEquals(1, calls.get())
        gate.complete(Unit)
        runCurrent()

        val firstResult = assertIsSuccess(first.await())
        val secondResult = assertIsSuccess(second.await())
        assertEquals(1, calls.get())
        assertEquals(firstResult.items, secondResult.items)
        assertEquals(1, dandan.commentsCalls.size)
    }

    @Test
    fun loadDanmakuSegment_biliCandidateAndMissingConfigBehavior() = runTest {
        val settings = FakeSettingsRepository().also { it.enableDandanplay() }
        val dandan = RecordingDandanplayEndpoint()
        val danmaku = RecordingDanmakuPort()
        val portSegment = DanmakuSegment(
            cid = 77L,
            segmentIndex = 2,
            items = listOf(Danmaku(1L, 720_000, DanmakuMode.Scroll, "B")),
            fetchedAtMs = 123L,
        )
        danmaku.segmentHandler = { _, _ -> AppResult.Success(portSegment) }
        val repo = animeRepository(settings = settings, dandanplay = dandan, danmaku = danmaku)

        val biliCandidate = DanmakuCandidate(cid = 77L, bvid = "BV1", title = "B站")
        assertEquals(AppResult.Success(portSegment), repo.loadDanmakuSegment(biliCandidate, 2))
        assertEquals(listOf(77L to 2), danmaku.segmentCalls)
        assertTrue(dandan.commentsCalls.isEmpty())

        val unknown = assertIsFailure(
            repo.loadDanmakuSegment(biliCandidate.copy(provider = "unknown"), 0),
        )
        assertTrue(failureMessage(unknown).contains("不支持的弹幕来源"))

        val negative = assertIsFailure(repo.loadDanmakuSegment(dandanCandidate, -1))
        val parseError = assertIs<AppError.Parse>((negative as AppResult.Failure).error)
        assertEquals("danmaku.segmentIndex", parseError.path)
        assertTrue(dandan.commentsCalls.isEmpty())

        val invalidEpisode = assertIsFailure(repo.loadDanmakuSegment(dandanCandidate.copy(episodeId = 0L), 0))
        assertTrue(failureMessage(invalidEpisode).contains("剧集 ID 无效"))

        val missingConfigRepo = animeRepository(settings = FakeSettingsRepository(), dandanplay = dandan)
        val missing = assertIsFailure(missingConfigRepo.loadDanmakuSegment(dandanCandidate, 0))
        assertTrue(failureMessage(missing).contains("尚未配置弹弹play 弹幕源"))

        val disabledSettings = FakeSettingsRepository().also {
            assertTrue(it.saveDandanplayConfig(enabledConfig.copy(enabled = false)))
        }
        val disabled = assertIsFailure(
            animeRepository(settings = disabledSettings, dandanplay = dandan).loadDanmakuSegment(dandanCandidate, 0),
        )
        assertTrue(failureMessage(disabled).contains("未启用"))

        val missingEndpoint = assertIsFailure(
            animeRepository(settings = settings, dandanplay = null).loadDanmakuSegment(dandanCandidate, 0),
        )
        assertTrue(failureMessage(missingEndpoint).contains("接口未配置"))
        assertTrue(dandan.commentsCalls.isEmpty())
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
