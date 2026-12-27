package app.bilume.core.player.media3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BilumeVideoSurfaceTest {
    @Test
    fun `landscape and portrait videos keep their aspect ratio`() {
        assertEquals(16f / 9f, videoSurfaceAspectRatio(1920, 1080)!!, 0.0001f)
        assertEquals(9f / 16f, videoSurfaceAspectRatio(1080, 1920)!!, 0.0001f)
    }

    @Test
    fun `unknown video size falls back to filling the container`() {
        assertNull(videoSurfaceAspectRatio(0, 0))
        assertNull(videoSurfaceAspectRatio(1920, 0))
        assertNull(videoSurfaceAspectRatio(-1, 1080))
    }
}
