package app.bilume.core.danmaku

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DanmakuSessionTest {

    private val fullConfig = DanmakuConfig(areaFraction = 1f)

    private fun viewport(width: Int = 1000, height: Int = 1200, density: Float = 1f): DanmakuViewport =
        DanmakuViewport.full(width, height, density)

    private fun newSession(
        measurer: StubTextMeasurer = StubTextMeasurer(),
        cache: DanmakuWidthCache = DanmakuWidthCache(measurer),
    ): DanmakuSession = DanmakuSession(cache)

    private fun advance(
        session: DanmakuSession,
        fromMs: Long,
        toMs: Long,
        viewport: DanmakuViewport = viewport(),
        config: DanmakuConfig = fullConfig,
        stepMs: Long = 16L,
    ): FrameSnapshot {
        var time = fromMs
        var snap = session.frameAt(time, viewport, config)
        while (time < toMs) {
            time = minOf(time + stepMs, toMs)
            snap = session.frameAt(time, viewport, config)
        }
        return snap
    }

    private fun assertClose(expected: Float, actual: Float, tolerance: Float = 0.05f, message: String = "") {
        assertTrue(abs(expected - actual) <= tolerance, "$message expected=$expected actual=$actual")
    }

    @Test
    fun `empty session returns empty frame and reports initial state`() {
        val session = newSession()
        val snap = session.frameAt(0L, viewport(), fullConfig)
        assertTrue(snap.isEmpty())
        assertEquals(0L, snap.nowMs)
        assertEquals(0, session.itemCount)
        assertEquals(DanmakuSession.NO_SEGMENT, session.loadedSegmentIndex)
        assertEquals(0, session.activeCount)
        assertEquals(0L, session.positionMs)
        assertFalse(session.isPaused)
        assertEquals(0L, session.spawnedCount)
        assertEquals(0L, session.droppedCount)
    }

    @Test
    fun `scroll danmaku spawns at progress and traverses the screen`() {
        val session = newSession()
        val item = testDanmaku(1, progressMs = 0, content = "0123456789", colorRgb = 0x112233)
        session.loadSegment(3, listOf(item))
        assertEquals(3, session.loadedSegmentIndex)
        assertEquals(1, session.itemCount)

        val first = session.frameAt(0L, viewport(), fullConfig)
        val entry = first.single()
        assertEquals(item, entry.danmaku)
        assertEquals(ScrollDir.RightToLeft, entry.dir)
        assertEquals(0, entry.lane)
        assertEquals(0L, entry.spawnMs)
        assertEquals(7000L, entry.exitMs)
        assertEquals(7000L, entry.durationMs)
        assertEquals(100f, entry.widthPx)
        assertEquals(16f, entry.fontSizePx)
        assertClose(21f, entry.heightPx)
        assertClose(1f, entry.scale)
        assertClose(1f, entry.alpha)
        assertEquals(0xFF112233.toInt(), entry.colorArgb)
        assertTrue(entry.shadow)
        assertFalse(entry.isFixed)
        assertEquals(DanmakuMode.Scroll, entry.mode)
        assertEquals("0123456789", entry.content)
        assertClose(1000f, entry.x)
        assertClose(7.5f, entry.y)

        var t = 0L
        while (t < 3500L) {
            t = minOf(t + 16L, 3500L)
            session.frameAt(t, viewport(), fullConfig)
        }
        assertClose(450f, entry.x)
        assertClose(1f, entry.alpha)

        advance(session, 3500L, 6992L)
        val nearExit = session.frameAt(6999L, viewport(), fullConfig)
        assertClose(-99.84f, nearExit.single().x, 0.1f)
        val afterExit = session.frameAt(7000L, viewport(), fullConfig)
        assertTrue(afterExit.isEmpty())
        assertEquals(1L, session.spawnedCount)
    }

    @Test
    fun `reverse danmaku mirrors scroll direction`() {
        val session = newSession()
        session.loadSegment(0, listOf(testDanmaku(1, progressMs = 0, mode = DanmakuMode.Reverse, content = "0123456789")))
        val snap = session.frameAt(0L, viewport(), fullConfig)
        val entry = snap.single()
        assertEquals(ScrollDir.LeftToRight, entry.dir)
        assertClose(-100f, entry.x)
        advance(session, 0L, 3500L)
        assertClose(450f, entry.x)
        val gone = session.frameAt(7000L, viewport(), fullConfig)
        assertTrue(gone.isEmpty())
    }

    @Test
    fun `items with progress before load position are skipped`() {
        val session = newSession()
        val items = listOf(
            testDanmaku(1, progressMs = 0),
            testDanmaku(2, progressMs = 5000),
            testDanmaku(3, progressMs = 7000),
        )
        session.loadSegment(0, items)
        // 首帧即位于 6000：锚点为 0，前跳超过 1500 触发重置，floor=6000。
        val first = session.frameAt(6000L, viewport(), fullConfig)
        assertTrue(first.isEmpty())
        val at7000 = advance(session, 6000L, 7000L)
        assertEquals(listOf(3L), at7000.map { it.danmaku.id })
        assertEquals(1L, session.spawnedCount)
    }

    @Test
    fun `jump detection resets on large backward or forward movement`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0),
                testDanmaku(2, progressMs = 3000),
                testDanmaku(3, progressMs = 4001),
            ),
        )
        session.frameAt(0L, viewport(), fullConfig)
        advance(session, 0L, 1000L)
        assertEquals(1, session.activeCount)

        // 前进 80ms（阈值内）不重置
        session.frameAt(1080L, viewport(), fullConfig)
        assertEquals(1, session.activeCount)
        // 后退 80ms（阈值内）不重置
        session.frameAt(1000L, viewport(), fullConfig)
        assertEquals(1, session.activeCount)
        // 后退 81ms 触发重置：条目 1 过期，活跃区清空
        session.frameAt(919L, viewport(), fullConfig)
        assertEquals(0, session.activeCount)
        assertEquals(919L, session.positionMs)

        // 前跳 1500ms（阈值内）不重置
        val forward = newSession()
        forward.loadSegment(0, listOf(testDanmaku(1, progressMs = 0), testDanmaku(2, progressMs = 3000)))
        forward.frameAt(1000L, viewport(), fullConfig)
        assertEquals(1, forward.activeCount)
        forward.frameAt(2500L, viewport(), fullConfig)
        assertEquals(1, forward.activeCount)
        // 前跳 1501ms 触发重置：旧条目全部过期，新位置条目立即调度
        forward.frameAt(4001L, viewport(), fullConfig)
        assertEquals(0, forward.activeCount)

        val withTarget = newSession()
        withTarget.loadSegment(0, listOf(testDanmaku(1, progressMs = 0), testDanmaku(2, progressMs = 4001)))
        withTarget.frameAt(1000L, viewport(), fullConfig)
        assertEquals(listOf(1L), withTarget.mapIds())
        withTarget.frameAt(4001L, viewport(), fullConfig)
        assertEquals(listOf(2L), withTarget.mapIds())
    }

    private fun DanmakuSession.mapIds(): List<Long> = frameAt(positionMs, viewport(), fullConfig).map { it.danmaku.id }

    @Test
    fun `seekTo clears active entries and reschedules from the new position`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0),
                testDanmaku(2, progressMs = 3000),
                testDanmaku(3, progressMs = 3100),
            ),
        )
        advance(session, 0L, 1000L)
        assertEquals(1, session.activeCount)

        session.seekTo(3000L)
        assertEquals(0, session.activeCount)
        assertEquals(3000L, session.positionMs)
        val atSeek = session.frameAt(3000L, viewport(), fullConfig)
        assertEquals(listOf(2L), atSeek.map { it.danmaku.id })
        val later = session.frameAt(3100L, viewport(), fullConfig)
        assertEquals(setOf(2L, 3L), later.map { it.danmaku.id }.toSet())
        assertEquals(3L, session.spawnedCount)

        session.seekTo(-50L)
        assertEquals(0L, session.positionMs)
        assertEquals(0, session.activeCount)
    }

    @Test
    fun `explicit pause freezes position and play resumes`() {
        val session = newSession()
        session.loadSegment(0, listOf(testDanmaku(1, progressMs = 0, content = "0123456789")))
        advance(session, 0L, 1000L)
        val xAt1000 = session.frameAt(1000L, viewport(), fullConfig).single().x

        session.pause()
        assertTrue(session.isPaused)
        assertEquals(1000L, session.positionMs)
        val frozen = session.frameAt(5000L, viewport(), fullConfig)
        assertEquals(1000L, frozen.nowMs)
        assertEquals(1000L, session.positionMs)
        assertClose(xAt1000, frozen.single().x)
        val frozenAgain = session.frameAt(9000L, viewport(), fullConfig)
        assertClose(xAt1000, frozenAgain.single().x)

        session.play()
        assertFalse(session.isPaused)
        // 从冻结位置 1000 直接跳到 5000 超过前跳阈值，按 seek 重置；条目 1 过期。
        val resumed = session.frameAt(5000L, viewport(), fullConfig)
        assertTrue(resumed.isEmpty())
    }

    @Test
    fun `clock drives play pause and scrubbing`() {
        val clock = ManualDanmakuClock(0L, isPlaying = true)
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "0123456789"),
                testDanmaku(2, progressMs = 2000, content = "0123456789"),
            ),
        )
        session.frameAt(clock, viewport(), fullConfig)
        clock.advanceBy(1000L)
        val playing = session.frameAt(clock, viewport(), fullConfig)
        assertEquals(1000L, playing.nowMs)
        assertClose(842.86f, playing.single().x, 0.1f)
        assertFalse(session.isPaused)

        clock.isPlaying = false
        val paused = session.frameAt(clock, viewport(), fullConfig)
        assertTrue(session.isPaused)
        assertEquals(1000L, paused.nowMs)
        assertClose(842.86f, paused.single().x, 0.1f)
        assertEquals(1, paused.activeCount)

        // 暂停期间位置变化（拖动进度条）按 seek 处理
        clock.seekTo(1500L)
        val scrubbed = session.frameAt(clock, viewport(), fullConfig)
        assertEquals(1500L, scrubbed.nowMs)
        assertTrue(scrubbed.isEmpty())
        assertEquals(1500L, session.positionMs)

        // 暂停时 seek 到有弹幕的位置，该条目在冻结画面上立即出现
        clock.seekTo(2000L)
        val atItem = session.frameAt(clock, viewport(), fullConfig)
        assertEquals(listOf(2L), atItem.map { it.danmaku.id })
        assertClose(1000f, atItem.single().x)

        // 恢复播放：从暂停位置继续推进
        clock.isPlaying = true
        clock.advanceBy(500L)
        val resumed = session.frameAt(clock, viewport(), fullConfig)
        assertFalse(session.isPaused)
        assertEquals(2500L, resumed.nowMs)
        assertEquals(1, resumed.activeCount)
        assertClose(1000f - 1100f / 14f, resumed.single().x, 0.1f)
    }

    @Test
    fun `fixed danmaku occupy lanes and expire after 4500ms`() {
        val smallViewport = viewport(height = 288)
        val config = DanmakuConfig(areaFraction = 0.25f)
        val session = newSession()
        val content = "0123456789"
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, mode = DanmakuMode.Top, content = content),
                testDanmaku(2, progressMs = 0, mode = DanmakuMode.Top, content = content),
                testDanmaku(3, progressMs = 0, mode = DanmakuMode.Bottom, content = content),
                testDanmaku(4, progressMs = 0, mode = DanmakuMode.Top, content = content),
                testDanmaku(5, progressMs = 0, content = content),
                testDanmaku(6, progressMs = 4500, mode = DanmakuMode.Bottom, content = content),
            ),
        )
        val frame = advance(session, 0L, 0L, smallViewport, config)
        assertEquals(2, frame.activeCount)
        assertTrue(frame.all { it.isFixed })
        assertEquals(listOf(0, 1), frame.map { it.lane })
        for (entry in frame) {
            assertClose(450f, entry.x)
            assertEquals(4500L, entry.exitMs)
        }
        assertClose(7.5f, frame[0].y)
        assertClose(43.5f, frame[1].y)
        assertEquals(3L, session.droppedCount)

        val before = advance(session, 0L, 4480L, smallViewport, config)
        assertEquals(2, before.activeCount)
        val boundary = advance(session, 4480L, 4500L, smallViewport, config)
        assertEquals(1, boundary.activeCount)
        assertEquals(listOf(6L), boundary.map { it.danmaku.id })
        assertEquals(1, boundary.single().lane)
        assertEquals(null, boundary.single().dir)
    }

    @Test
    fun `advanced code and bas render as fixed text only when unblocked`() {
        val blocked = newSession()
        blocked.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, mode = DanmakuMode.Advanced, content = "aa"),
                testDanmaku(2, progressMs = 0, mode = DanmakuMode.Code, content = "bb"),
                testDanmaku(3, progressMs = 0, mode = DanmakuMode.Bas, content = "cc"),
                testDanmaku(4, progressMs = 0, mode = DanmakuMode.Unknown, content = "dd"),
            ),
        )
        val blockedFrame = blocked.frameAt(0L, viewport(), fullConfig)
        assertTrue(blockedFrame.isEmpty())
        assertEquals(0L, blocked.spawnedCount)
        assertEquals(4L, blocked.droppedCount)

        val unblocked = newSession()
        val config = DanmakuConfig(areaFraction = 1f, blockedModes = emptySet())
        unblocked.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, mode = DanmakuMode.Advanced, content = "aa"),
                testDanmaku(2, progressMs = 0, mode = DanmakuMode.Code, content = "bb"),
                testDanmaku(3, progressMs = 0, mode = DanmakuMode.Bas, content = "cc"),
                testDanmaku(4, progressMs = 0, mode = DanmakuMode.Unknown, content = "dd"),
            ),
        )
        val frame = unblocked.frameAt(0L, viewport(), config)
        assertEquals(listOf(1L, 2L, 3L), frame.map { it.danmaku.id })
        assertTrue(frame.all { it.isFixed })
        assertEquals(listOf(0, 1, 2), frame.map { it.lane })
        assertClose(490f, frame[0].x)
        assertEquals(4500L, frame[0].exitMs)
        assertEquals(1L, unblocked.droppedCount)

        // 配置改回默认：已降级显示的 7/8/9 立即被过滤
        val pruned = unblocked.frameAt(16L, viewport(), DanmakuConfig(areaFraction = 1f))
        assertTrue(pruned.isEmpty())
    }

    @Test
    fun `oversized danmaku is never wrapped or truncated`() {
        val session = newSession()
        val content = "x".repeat(150)
        session.loadSegment(0, listOf(testDanmaku(1, progressMs = 0, content = content)))
        val frame = session.frameAt(0L, viewport(), fullConfig)
        val entry = frame.single()
        assertClose(1500f, entry.widthPx)
        assertEquals(content, entry.content)
        assertClose(1000f, entry.x)
        assertClose(21f, entry.heightPx)
        assertClose(1f, entry.scale)

        advance(session, 0L, 1000L)
        assertClose(1000f - 2500f / 7f, entry.x, 0.1f)
        assertEquals(1, session.activeCount)
    }

    @Test
    fun `font size scaling maps protocol size to pixels`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "aa", fontSizeSp = 18),
                testDanmaku(2, progressMs = 0, content = "bb", fontSizeSp = 25),
                testDanmaku(3, progressMs = 0, content = "cc", fontSizeSp = 36),
                testDanmaku(4, progressMs = 0, content = "dd", fontSizeSp = 100),
            ),
        )
        val frame = session.frameAt(0L, viewport(), fullConfig)
        assertEquals(4, frame.activeCount)
        assertClose(16f * 18f / 25f, frame[0].fontSizePx, 1e-4f)
        assertClose(16f, frame[1].fontSizePx, 1e-4f)
        assertClose(16f * 36f / 25f, frame[2].fontSizePx, 1e-4f)
        assertClose(16f * 36f / 25f, frame[3].fontSizePx, 1e-4f)
        assertClose(18f / 25f, frame[0].scale, 1e-4f)
        assertClose(1f, frame[1].scale, 1e-4f)
        assertClose(36f / 25f, frame[2].scale, 1e-4f)
        assertClose(36f / 25f, frame[3].scale, 1e-4f)
    }

    @Test
    fun `updating opacity speed and shadow takes effect immediately`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "aaaa"),
                testDanmaku(2, progressMs = 100, content = "bbbb"),
                testDanmaku(3, progressMs = 116, content = "cccc"),
            ),
        )
        session.frameAt(0L, viewport(), fullConfig)
        val at100 = advance(session, 0L, 100L)
        assertEquals(2, at100.activeCount)
        assertTrue(at100.all { it.durationMs == 7000L && it.alpha == 1f && it.shadow })

        val changed = fullConfig.copy(opacity = 0.4f, speed = 1.5f, shadow = false)
        val at116 = session.frameAt(116L, viewport(), changed)
        assertEquals(3, at116.activeCount)
        for (entry in at116) {
            assertClose(0.4f, entry.alpha)
            assertFalse(entry.shadow)
        }
        assertEquals(7000L, at116[0].durationMs)
        assertEquals(7000L, at116[1].durationMs)
        assertEquals(4667L, at116[2].durationMs)
        assertEquals(116L + 4667L, at116[2].exitMs)
        // 已出场速度不变：前两条 x 按旧速度计算
        assertClose(1000f - 1040f / 7000f * 116f, at116[0].x, 0.1f)
    }

    @Test
    fun `disabling clears active entries and re-enabling reschedules from current position`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0),
                testDanmaku(2, progressMs = 8100),
            ),
        )
        advance(session, 0L, 1000L)
        assertEquals(1, session.activeCount)

        val disabledConfig = fullConfig.copy(enabled = false)
        val disabledFrame = session.frameAt(1016L, viewport(), disabledConfig)
        assertTrue(disabledFrame.isEmpty())
        assertEquals(0, session.activeCount)

        val whileDisabled = advance(session, 1016L, 8000L, config = disabledConfig)
        assertTrue(whileDisabled.isEmpty())
        assertEquals(1L, session.spawnedCount)
        assertEquals(8000L, session.positionMs)

        val enabledAgain = session.frameAt(8016L, viewport(), fullConfig)
        assertEquals(0, enabledAgain.activeCount)
        assertEquals(0, session.activeCount)
        val spawned = session.frameAt(8100L, viewport(), fullConfig)
        assertEquals(listOf(2L), spawned.map { it.danmaku.id })
        assertEquals(2L, session.spawnedCount)
    }

    @Test
    fun `changing filter fields prunes active entries immediately`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "hello"),
                testDanmaku(2, progressMs = 0, content = "spam"),
                testDanmaku(3, progressMs = 0, content = "world", colorRgb = 0xFF0000),
            ),
        )
        assertEquals(3, session.frameAt(0L, viewport(), fullConfig).activeCount)

        val byKeyword = session.frameAt(16L, viewport(), fullConfig.copy(blockedKeywords = listOf("SPAM")))
        assertEquals(listOf(1L, 3L), byKeyword.map { it.danmaku.id })

        val byColor = session.frameAt(32L, viewport(), fullConfig.copy(blockedKeywords = listOf("SPAM"), blockedColors = setOf(0xFF0000)))
        assertEquals(listOf(1L), byColor.map { it.danmaku.id })

        val afterRestore = session.frameAt(48L, viewport(), fullConfig)
        assertEquals(listOf(1L), afterRestore.map { it.danmaku.id })
    }

    @Test
    fun `lowering maxActive trims active entries`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "aaaa"),
                testDanmaku(2, progressMs = 0, content = "bbbb"),
                testDanmaku(3, progressMs = 0, content = "cccc"),
            ),
        )
        assertEquals(3, session.frameAt(0L, viewport(), fullConfig).activeCount)
        val trimmed = session.frameAt(16L, viewport(), fullConfig.copy(maxActive = 1))
        assertEquals(1, trimmed.activeCount)
        assertEquals(listOf(1L), trimmed.map { it.danmaku.id })
    }

    @Test
    fun `font scale change rebuilds layout and resets`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "aaaa"),
                testDanmaku(2, progressMs = 1000, content = "bbbb"),
            ),
        )
        assertEquals(2, advance(session, 0L, 1000L).activeCount)

        val scaled = session.frameAt(1016L, viewport(), fullConfig.copy(fontScale = 1.5f))
        // 重置从当前位置 1000 重新调度：条目 1 过期，条目 2 在 1016 重新出场
        assertEquals(listOf(2L), scaled.map { it.danmaku.id })
        assertEquals(1016L, scaled.single().spawnMs)
        assertClose(16f * 1.5f, scaled.single().fontSizePx, 1e-4f)
        assertClose(1.5f, scaled.single().scale, 1e-4f)
    }

    @Test
    fun `area fraction change rebuilds layout and resets`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "aaaa"),
                testDanmaku(2, progressMs = 1000, content = "bbbb"),
            ),
        )
        assertEquals(2, advance(session, 0L, 1000L, config = DanmakuConfig()).activeCount)
        val changed = session.frameAt(1016L, viewport(), DanmakuConfig(areaFraction = 1f))
        assertEquals(listOf(2L), changed.map { it.danmaku.id })
        assertEquals(1016L, changed.single().spawnMs)
    }

    @Test
    fun `viewport change resets from the current position`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "0123456789"),
                testDanmaku(2, progressMs = 1000, content = "0123456789"),
            ),
        )
        advance(session, 0L, 1000L)
        val resized = viewport(width = 800)
        val frame = session.frameAt(1016L, resized, fullConfig)
        assertEquals(listOf(2L), frame.map { it.danmaku.id })
        assertClose(800f, frame.single().x)
        assertClose(800f - 900f / 7000f * 16f, advance(session, 1016L, 1032L, resized, fullConfig).single().x, 0.05f)

        val sameViewport = viewport(width = 800)
        val stillThere = session.frameAt(1048L, sameViewport, fullConfig)
        assertEquals(1, stillThere.activeCount)
        assertEquals(1016L, stillThere.single().spawnMs)
    }

    @Test
    fun `width measurement budget defers extra spawns to later frames`() {
        val measurer = StubTextMeasurer()
        val cache = DanmakuWidthCache(measurer, maxEntries = 100, maxNewPerFrame = 2)
        val session = newSession(measurer, cache)
        session.loadSegment(
            0,
            (1..5).map { index -> testDanmaku(index.toLong(), progressMs = 0, content = "a$index") },
        )
        val first = session.frameAt(0L, viewport(), fullConfig)
        assertEquals(2, first.activeCount)
        assertEquals(2, measurer.widthCalls)

        val second = session.frameAt(16L, viewport(), fullConfig)
        assertEquals(4, second.activeCount)
        assertEquals(4, measurer.widthCalls)

        val third = session.frameAt(32L, viewport(), fullConfig)
        assertEquals(5, third.activeCount)
        assertEquals(5, measurer.widthCalls)

        val fourth = session.frameAt(48L, viewport(), fullConfig)
        assertEquals(5, fourth.activeCount)
        assertEquals(5, measurer.widthCalls)
    }

    @Test
    fun `cached widths are measured once across frames and sessions`() {
        val measurer = StubTextMeasurer()
        val cache = DanmakuWidthCache(measurer)
        val first = newSession(measurer, cache)
        first.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "same"),
                testDanmaku(2, progressMs = 0, content = "same"),
            ),
        )
        first.frameAt(0L, viewport(), fullConfig)
        assertEquals(1, measurer.widthCalls)
        first.frameAt(16L, viewport(), fullConfig)
        assertEquals(1, measurer.widthCalls)

        val second = newSession(measurer, cache)
        second.loadSegment(0, listOf(testDanmaku(3, progressMs = 0, content = "same")))
        second.frameAt(0L, viewport(), fullConfig)
        assertEquals(1, measurer.widthCalls)
        assertEquals(1, cache.size)
    }

    @Test
    fun `append merges pending items at same progress and ignores duplicates`() {
        val session = newSession()
        session.loadSegment(0, listOf(testDanmaku(1, progressMs = 100, content = "a")))
        session.frameAt(0L, viewport(), fullConfig)
        session.frameAt(100L, viewport(), fullConfig)
        assertEquals(1, session.activeCount)
        session.frameAt(116L, viewport(), fullConfig)

        session.append(
            listOf(
                testDanmaku(-1, progressMs = 100, content = "b"),
                testDanmaku(1, progressMs = 100, content = "a"),
                testDanmaku(2, progressMs = 200, content = "c"),
            ),
        )
        assertEquals(3, session.itemCount)

        val at132 = session.frameAt(132L, viewport(), fullConfig)
        assertEquals(setOf(1L, -1L), at132.map { it.danmaku.id }.toSet())
        val newest = at132.single { it.danmaku.id == -1L }
        assertEquals(132L, newest.spawnMs)

        val at200 = session.frameAt(200L, viewport(), fullConfig)
        assertEquals(setOf(1L, -1L, 2L), at200.map { it.danmaku.id }.toSet())
        assertEquals(3L, session.spawnedCount)
    }

    @Test
    fun `appended entries older than processed progress are never scheduled`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 100, content = "a"),
                testDanmaku(2, progressMs = 500, content = "b"),
            ),
        )
        session.frameAt(0L, viewport(), fullConfig)
        session.frameAt(100L, viewport(), fullConfig)
        session.append(listOf(testDanmaku(3, progressMs = 50, content = "stale")))
        val at500 = session.frameAt(500L, viewport(), fullConfig)
        assertEquals(setOf(1L, 2L), at500.map { it.danmaku.id }.toSet())
        assertTrue(at500.none { it.danmaku.id == 3L })
    }

    @Test
    fun `filtered entries do not consume the spawn budget`() {
        val session = newSession()
        val config = fullConfig.copy(blockedKeywords = listOf("spam"), maxSpawnPerFrame = 1)
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "spam"),
                testDanmaku(2, progressMs = 0, content = "ok"),
            ),
        )
        val frame = session.frameAt(0L, viewport(), config)
        assertEquals(listOf(2L), frame.map { it.danmaku.id })
        assertEquals(1L, session.spawnedCount)
        assertEquals(1L, session.droppedCount)
    }

    @Test
    fun `spawn budget and active cap drop excess entries`() {
        val budget = newSession()
        budget.loadSegment(
            0,
            (1..4).map { index -> testDanmaku(index.toLong(), progressMs = 0, content = "c$index") },
        )
        val first = budget.frameAt(0L, viewport(), fullConfig.copy(maxSpawnPerFrame = 2))
        assertEquals(2, first.activeCount)
        assertEquals(2L, budget.spawnedCount)
        assertEquals(2L, budget.droppedCount)
        val later = budget.frameAt(16L, viewport(), fullConfig.copy(maxSpawnPerFrame = 2))
        assertEquals(2, later.activeCount)
        assertEquals(2L, budget.spawnedCount)

        val cap = newSession()
        cap.loadSegment(
            0,
            (1..2).map { index -> testDanmaku(index.toLong(), progressMs = 0, content = "c$index") },
        )
        val capped = cap.frameAt(0L, viewport(), fullConfig.copy(maxActive = 1))
        assertEquals(1, capped.activeCount)
        assertEquals(1L, cap.spawnedCount)
        assertEquals(1L, cap.droppedCount)
    }

    @Test
    fun `no lane capacity drops scroll entries`() {
        val session = newSession()
        session.loadSegment(0, listOf(testDanmaku(1, progressMs = 0, content = "a")))
        val tiny = viewport(height = 100)
        val frame = session.frameAt(0L, tiny, DanmakuConfig(areaFraction = 0.25f))
        assertTrue(frame.isEmpty())
        assertEquals(0L, session.spawnedCount)
        assertEquals(1L, session.droppedCount)
    }

    @Test
    fun `invalid config values are sanitized before use`() {
        val session = newSession()
        session.loadSegment(0, listOf(testDanmaku(1, progressMs = 0, content = "aaaa")))
        val dirty = DanmakuConfig(
            opacity = 0f,
            speed = 99f,
            fontScale = 0.01f,
            areaFraction = 0f,
        )
        val frame = session.frameAt(0L, viewport(), dirty)
        assertEquals(1, frame.activeCount)
        assertClose(DanmakuConfig.MIN_OPACITY, frame.single().alpha)
        assertEquals(4667L, frame.single().durationMs)
        assertClose(16f * DanmakuConfig.MIN_FONT_SCALE, frame.single().fontSizePx, 1e-4f)
        assertClose(DanmakuConfig.MIN_FONT_SCALE, frame.single().scale, 1e-4f)
    }

    @Test
    fun `frame snapshot instance is stable and entries are pooled after exit`() {
        val session = newSession()
        session.loadSegment(
            0,
            listOf(
                testDanmaku(1, progressMs = 0, content = "0123456789"),
                testDanmaku(2, progressMs = 8000, content = "0123456789"),
            ),
        )
        val first = session.frameAt(0L, viewport(), fullConfig)
        val entry = first.single()
        val again = session.frameAt(16L, viewport(), fullConfig)
        assertSame(first, again)
        assertSame(entry, again.single())

        val afterExit = advance(session, 16L, 7008L)
        assertTrue(afterExit.isEmpty())
        val spawnedAgain = session.frameAt(8000L, viewport(), fullConfig)
        assertEquals(listOf(2L), spawnedAgain.map { it.danmaku.id })
        assertSame(entry, spawnedAgain.single())
    }

    @Test
    fun `clear resets the session to initial state`() {
        val session = newSession()
        session.loadSegment(0, listOf(testDanmaku(1, progressMs = 0)))
        session.frameAt(0L, viewport(), fullConfig)
        session.pause()
        session.clear()
        assertEquals(0, session.itemCount)
        assertEquals(DanmakuSession.NO_SEGMENT, session.loadedSegmentIndex)
        assertEquals(0, session.activeCount)
        assertEquals(0L, session.positionMs)
        assertFalse(session.isPaused)
        assertTrue(session.frameAt(0L, viewport(), fullConfig).isEmpty())
    }

    @Test
    fun `decoded segment bytes feed the session end to end`() {
        val payload = segReplyBytes(
            elemBytes(id = 10, progress = 500, mode = 1, content = "端到端"),
            elemBytes(id = 11, progress = 1500, mode = 6, content = "逆向弹幕"),
        )
        val decoded = DanmakuSegmentDecoder.decode(payload)
        assertTrue(decoded is DanmakuDecodeResult.Success)
        val session = newSession()
        session.loadSegment(DanmakuProtocolConfig.segmentIndexAt(360_000L), decoded.items)
        assertEquals(1, session.loadedSegmentIndex)

        val at500 = session.frameAt(500L, viewport(), fullConfig)
        assertEquals(listOf(10L), at500.map { it.danmaku.id })
        assertEquals(ScrollDir.RightToLeft, at500.single().dir)
        val at1500 = session.frameAt(1500L, viewport(), fullConfig)
        assertEquals(setOf(10L, 11L), at1500.map { it.danmaku.id }.toSet())
        assertEquals(ScrollDir.LeftToRight, at1500.single { it.danmaku.id == 11L }.dir)
    }

    @Test
    fun `three hundred active entries stay consistent under load`() {
        val measurer = StubTextMeasurer()
        val session = newSession(measurer)
        val vp = viewport(height = 1500)
        val content = "0123456789"
        val constructionStart = System.nanoTime()
        val items = ArrayList<Danmaku>(300)
        for (batch in 0 until 10) {
            for (slot in 0 until 30) {
                val id = (batch * 30 + slot + 1).toLong()
                val mode = if (slot % 2 == 0) DanmakuMode.Scroll else DanmakuMode.Reverse
                items.add(testDanmaku(id, progressMs = batch * 700, mode = mode, content = content))
            }
        }
        session.loadSegment(0, items)
        val constructionMs = (System.nanoTime() - constructionStart) / 1_000_000
        assertTrue(constructionMs < 2_000, "constructing 300 items took ${constructionMs}ms")

        var time = 0L
        var frame: FrameSnapshot = session.frameAt(time, vp, fullConfig)
        var maxActive = frame.activeCount
        assertFrameInvariants(frame, vp.widthPx)
        while (time < 6600L) {
            time = minOf(time + 16L, 6600L)
            frame = session.frameAt(time, vp, fullConfig)
            maxActive = maxOf(maxActive, frame.activeCount)
            if (time % 400L < 16L || time == 6600L) {
                assertFrameInvariants(frame, vp.widthPx)
            }
        }
        assertEquals(300, frame.activeCount)
        assertEquals(300, maxActive)
        assertEquals(300L, session.spawnedCount)
        assertEquals(0L, session.droppedCount)
        // 宽度只测量一次（同内容同字号）
        assertEquals(1, measurer.widthCalls)
    }

    @Test
    fun `large segment load and lookup stay linear`() {
        val session = newSession()
        val items = List(3000) { index ->
            testDanmaku(index.toLong() + 1, progressMs = index, content = "c${index % 50}")
        }
        val start = System.nanoTime()
        session.loadSegment(0, items)
        val loadMs = (System.nanoTime() - start) / 1_000_000
        assertTrue(loadMs < 2_000, "loading 3000 items took ${loadMs}ms")
        assertEquals(3000, session.itemCount)
        session.seekTo(1500L)
        assertEquals(1500L, session.positionMs)
        val frame = session.frameAt(1500L, viewport(), fullConfig.copy(maxSpawnPerFrame = 64))
        assertTrue(frame.isNotEmpty())
    }

    private fun assertFrameInvariants(frame: FrameSnapshot, widthPx: Int) {
        val byLane = HashMap<Int, MutableList<ActiveDanmaku>>()
        for (entry in frame) {
            assertTrue(entry.lane in 0 until LaneLayout.MAX_LANES, "lane out of range: ${entry.lane}")
            assertTrue(entry.x.isFinite() && entry.y.isFinite(), "non finite position")
            assertTrue(entry.x < widthPx + entry.widthPx + 0.05f, "entry far off screen: x=${entry.x}")
            assertTrue(entry.x + entry.widthPx > -0.05f, "entry already exited: x=${entry.x}")
            byLane.getOrPut(entry.lane) { ArrayList() }.add(entry)
        }
        for ((lane, entries) in byLane) {
            val fixed = entries.filter { it.isFixed }
            assertTrue(fixed.size <= 1, "lane $lane has ${fixed.size} fixed entries")
            if (fixed.isNotEmpty()) {
                assertEquals(1, entries.size, "lane $lane mixes fixed and scrolling entries")
                continue
            }
            val scrolling = entries.sortedBy { it.spawnMs }
            for (index in 1 until scrolling.size) {
                val prev = scrolling[index - 1]
                val current = scrolling[index]
                assertEquals(prev.dir, current.dir, "lane $lane mixes directions")
                val tolerance = 0.05f
                if (prev.dir == ScrollDir.RightToLeft) {
                    assertTrue(
                        current.x >= prev.x + prev.widthPx - tolerance,
                        "lane $lane overlap: prevRight=${prev.x + prev.widthPx} curX=${current.x}",
                    )
                } else {
                    assertTrue(
                        current.x + current.widthPx <= prev.x + tolerance,
                        "lane $lane overlap: curRight=${current.x + current.widthPx} prevX=${prev.x}",
                    )
                }
            }
        }
    }
}
