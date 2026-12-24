package app.bilume.core.data.anime

import app.bilume.core.common.AppResult
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.DanmakuDisplayLimits
import app.bilume.core.danmaku.DanmakuFilter
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.network.anime.DandanplayComment
import app.bilume.core.data.support.testDispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DandanplayDanmakuTest {

    private fun AppResult<List<Danmaku>>.successValue(): List<Danmaku> =
        (this as AppResult.Success<List<Danmaku>>).value

    private fun comment(
        cid: Long,
        timeSec: Double,
        text: String,
        mode: Int = 1,
    ): DandanplayComment = DandanplayComment(cid, timeSec, mode, 0xFFFFFF, text)

    @Test
    fun `mapped comments keep a neutral non zero weight`() {
        val mapped = mapDandanplayComments(
            episodeId = 1L,
            comments = listOf(comment(1L, 1.0, "普通弹幕")),
        )
        val item = mapped.single()
        assertEquals(DANDANPLAY_NEUTRAL_WEIGHT, item.weight)
        assertTrue(item.weight > 0)
        assertTrue(DanmakuFilter(DanmakuConfig(minWeight = 1)).allows(item))
        assertTrue(DanmakuFilter(DanmakuConfig()).allows(item))
    }

    @Test
    fun `mapping caps episode items and truncates overlong content`() {
        val comments = (1L..5L).map { id -> comment(id, id.toDouble(), "text-$id") }
        val capped = mapDandanplayComments(episodeId = 1L, comments = comments, maxItems = 2)
        assertEquals(2, capped.size)
        assertEquals(listOf(1L, 2L), capped.map { it.id })

        val long = "a".repeat(DanmakuDisplayLimits.MAX_CONTENT_CODE_POINTS + 100)
        val truncated = mapDandanplayComments(1L, listOf(comment(9L, 1.0, long))).single()
        assertEquals(DanmakuDisplayLimits.MAX_CONTENT_CODE_POINTS, truncated.content.length)
    }

    @Test
    fun `cache returns a per segment bucketed list whose slices are prebuilt`() = runTest {
        val now = 0L
        val cache = DandanplayDanmakuCache(scope = backgroundScope, dispatcherProvider = testDispatchers(), clockMs = { now })
        val raw = listOf(
            Danmaku(3L, 720_000, DanmakuMode.Scroll, "third"),
            Danmaku(1L, 100, DanmakuMode.Scroll, "first"),
            Danmaku(2L, 360_100, DanmakuMode.Scroll, "second"),
        )
        val segmented = cache.load(1L) { AppResult.Success(raw) }.successValue()
        assertEquals(listOf(1L, 2L, 3L), segmented.map { it.id })

        val seg0 = sliceDanmakuSegment(segmented, 0)
        val seg1 = sliceDanmakuSegment(segmented, 1)
        val seg2 = sliceDanmakuSegment(segmented, 2)
        assertEquals(listOf(1L), seg0.map { it.id })
        assertEquals(listOf(2L), seg1.map { it.id })
        assertEquals(listOf(3L), seg2.map { it.id })
        // 重复切段直接取预分桶结果，不重新过滤。
        assertSame(seg1, sliceDanmakuSegment(segmented, 1))
        assertTrue(sliceDanmakuSegment(segmented, 3).isEmpty())

        assertTrue(sliceDanmakuSegment(segmented, 0, durationMs = 50L).isEmpty())
        assertEquals(listOf(1L), sliceDanmakuSegment(segmented, 0, durationMs = 500L).map { it.id })
        assertSame(seg0, sliceDanmakuSegment(segmented, 0, durationMs = 0L))
    }

    @Test
    fun `cache bounds per segment and per episode while keeping fresh loaders`() = runTest {
        val cache = DandanplayDanmakuCache(scope = backgroundScope, dispatcherProvider = testDispatchers(), clockMs = { 0L })

        val perSegmentComments = (1..(DANDANPLAY_MAX_SEGMENT_ITEMS + 1)).map { index ->
            comment(index.toLong(), 1.0 + index * 0.001, "c$index")
        }
        val perSegment = mapDandanplayComments(1L, perSegmentComments)
        assertEquals(DANDANPLAY_MAX_SEGMENT_ITEMS + 1, perSegment.size)
        val segResult = cache.load(1L) { AppResult.Success(perSegment) }.successValue()
        val segItems = sliceDanmakuSegment(segResult, 0)
        assertEquals(DANDANPLAY_MAX_SEGMENT_ITEMS, segItems.size)

        val comments = ArrayList<DandanplayComment>(25_000)
        var id = 1L
        for (segment in 0 until 5) {
            for (offset in 0 until 5_000) {
                comments += comment(id, segment * 360.0 + 1.0 + offset * 0.001, "e$id")
                id++
            }
        }
        val mapped = mapDandanplayComments(2L, comments, maxItems = 25_000)
        assertEquals(25_000, mapped.size)
        val episodeResult = cache.load(2L) { AppResult.Success(mapped) }.successValue()
        assertEquals(DANDANPLAY_MAX_EPISODE_ITEMS, episodeResult.size)
        assertEquals(5_000, sliceDanmakuSegment(episodeResult, 3).size)
        assertTrue(sliceDanmakuSegment(episodeResult, 4).isEmpty())
    }

    @Test
    fun `cache purges expired episodes before capacity eviction`() = runTest {
        var now = 0L
        val cache = DandanplayDanmakuCache(
            scope = backgroundScope,
            dispatcherProvider = testDispatchers(),
            clockMs = { now },
            maxEpisodes = 2,
        )
        fun loader(id: Long): suspend () -> AppResult<List<Danmaku>> = {
            AppResult.Success(listOf(Danmaku(id, 100, DanmakuMode.Scroll, "ep$id")))
        }

        assertTrue(cache.load(1L, loader = loader(1L)) is AppResult.Success)
        now += DandanplayDanmakuCache.DEFAULT_TTL_MS
        assertNull(cache.cached(1L))

        assertTrue(cache.load(2L, loader = loader(2L)) is AppResult.Success)
        assertTrue(cache.load(3L, loader = loader(3L)) is AppResult.Success)
        // 过期条目在写入前已清掉，不再挤掉新鲜的 episode 2。
        assertNotNull(cache.cached(2L))
        assertNotNull(cache.cached(3L))
        assertNull(cache.cached(1L))
    }

    @Test
    fun `cache ttl expiry triggers reload and invalidate drops old entries`() = runTest {
        var now = 0L
        val cache = DandanplayDanmakuCache(
            scope = backgroundScope,
            dispatcherProvider = testDispatchers(),
            clockMs = { now },
            ttlMs = 1_000L,
        )
        var calls = 0
        fun loader(): suspend () -> AppResult<List<Danmaku>> = {
            calls++
            AppResult.Success(
                listOf(Danmaku(1L, 100, DanmakuMode.Scroll, "v$calls")),
            )
        }
        val first = cache.load(9L, loader = loader()).successValue()
        assertEquals("v1", first.single().content)
        val cached = cache.load(9L, loader = loader()).successValue()
        assertEquals("v1", cached.single().content)
        assertEquals(1, calls)

        now += 1_000L
        val reloaded = cache.load(9L, loader = loader()).successValue()
        assertEquals("v2", reloaded.single().content)
        assertEquals(2, calls)

        cache.invalidate()
        assertNull(cache.cached(9L))
        val afterInvalidate = cache.load(9L, loader = loader()).successValue()
        assertEquals("v3", afterInvalidate.single().content)
    }

    @Test
    fun `plain lists still fall back to filtering slice`() {
        val items = listOf(
            Danmaku(1L, 100, DanmakuMode.Scroll, "a"),
            Danmaku(2L, DanmakuProtocolConfig.SEGMENT_DURATION_MS.toInt() + 5, DanmakuMode.Scroll, "b"),
        )
        assertEquals(listOf(2L), sliceDanmakuSegment(items, 1).map { it.id })
        assertTrue(sliceDanmakuSegment(items, 1, durationMs = 10L).isEmpty())
    }
}
