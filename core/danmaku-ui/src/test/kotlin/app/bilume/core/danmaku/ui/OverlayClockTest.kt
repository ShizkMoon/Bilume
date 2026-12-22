package app.bilume.core.danmaku.ui

import app.bilume.core.danmaku.ManualDanmakuClock
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class OverlayClockTest {

    @Test
    fun `polling adapter mirrors position and syncs playing changes`() {
        val source = ManualDanmakuClock(positionMs = 1200L, isPlaying = true)
        val adapter = PollingOverlayClock(source)

        assertTrue(adapter.isPlaying.value)
        assertEquals(1200L, adapter.currentPositionMs())

        source.advanceBy(300L)
        assertEquals(1500L, adapter.currentPositionMs())

        source.isPlaying = false
        adapter.refreshPlayingState()
        assertFalse(adapter.isPlaying.value)

        source.isPlaying = true
        adapter.refreshPlayingState()
        assertTrue(adapter.isPlaying.value)
    }

    @Test
    fun `flow adapter exposes source flow and position`() {
        val source = ManualDanmakuClock(positionMs = 42L, isPlaying = false)
        val polling = PollingOverlayClock(source)
        val flowClock = object : DanmakuOverlayClock {
            override val isPlaying = polling.isPlaying
            override fun currentPositionMs(): Long = 42L
        }
        val adapter = FlowOverlayClock(flowClock)
        assertEquals(42L, adapter.currentPositionMs())
        assertFalse(adapter.isPlaying.value)
    }
}
