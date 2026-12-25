package app.bilume.feature.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPipPolicyTest {
    @Test
    fun `unknown video size falls back to 16 by 9`() {
        assertEquals(VideoPipAspect(16, 9), VideoPipPolicy.aspectRatio(0, 0))
        assertEquals(VideoPipAspect(16, 9), VideoPipPolicy.aspectRatio(1920, 0))
        assertEquals(VideoPipAspect(16, 9), VideoPipPolicy.aspectRatio(-1, 1080))
    }

    @Test
    fun `portrait and 4 by 3 videos keep their real aspect ratio`() {
        assertEquals(VideoPipAspect(9, 16), VideoPipPolicy.aspectRatio(1080, 1920))
        assertEquals(VideoPipAspect(4, 3), VideoPipPolicy.aspectRatio(1440, 1080))
        assertEquals(VideoPipAspect(16, 9), VideoPipPolicy.aspectRatio(1920, 1080))
    }

    @Test
    fun `extreme ratios are clamped to Android PiP limits`() {
        assertEquals(VideoPipAspect(239, 100), VideoPipPolicy.aspectRatio(3200, 1000))
        assertEquals(VideoPipAspect(100, 239), VideoPipPolicy.aspectRatio(1000, 3200))
    }

    @Test
    fun `auto enter requires android 12 and active playback`() {
        assertFalse(VideoPipPolicy.supportsAutoEnter(30))
        assertTrue(VideoPipPolicy.supportsAutoEnter(31))
        assertTrue(VideoPipPolicy.shouldAutoEnter(true, true, true, false, 31))
        assertFalse(VideoPipPolicy.shouldAutoEnter(true, true, true, false, 30))
        assertFalse(VideoPipPolicy.shouldAutoEnter(false, true, true, false, 31))
        assertFalse(VideoPipPolicy.shouldAutoEnter(true, false, true, false, 31))
        assertFalse(VideoPipPolicy.shouldAutoEnter(true, true, false, false, 31))
        assertFalse(VideoPipPolicy.shouldAutoEnter(true, true, true, true, 31))
    }

    @Test
    fun `source rect hint is kept only when it has area`() {
        val rect = VideoPipRect(10, 20, 810, 470)
        assertEquals(rect, VideoPipPolicy.sourceRectHint(rect))
        assertNull(VideoPipPolicy.sourceRectHint(VideoPipRect(0, 0, 0, 0)))
        assertNull(VideoPipPolicy.sourceRectHint(VideoPipRect(10, 10, 10, 40)))
        assertNull(VideoPipPolicy.sourceRectHint(null))
    }
}
