package app.bilume.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoCardKeyTest {
    @Test
    fun `blank video ids disable shared bounds`() {
        assertNull(videoCardBoundsKey(""))
        assertNull(videoCardBoundsKey("   "))
        assertEquals("video-cover:BV1xx", videoCardBoundsKey(" BV1xx "))
    }
}
