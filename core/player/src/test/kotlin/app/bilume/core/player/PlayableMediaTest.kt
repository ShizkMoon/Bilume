package app.bilume.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayableMediaTest {

    @Test
    fun `progressive headers default to empty and stay optional`() {
        val legacy = PlayableMedia.Progressive("https://cdn.example.com/v.mp4", null)
        val withHeaders = PlayableMedia.Progressive(
            videoUrl = "https://cdn.example.com/v.mp4",
            audioUrl = "https://cdn.example.com/a.mp4",
            headers = mapOf("Referer" to "https://example.com/"),
        )

        assertTrue(legacy.headers.isEmpty())
        assertEquals(mapOf("Referer" to "https://example.com/"), withHeaders.headers)
        assertEquals(legacy, PlayableMedia.Progressive("https://cdn.example.com/v.mp4", null, emptyMap()))
    }

    @Test
    fun `hls defaults to empty headers and keeps request headers in equality`() {
        val plain = PlayableMedia.Hls("https://cdn.example.com/master.m3u8")
        val withHeaders = PlayableMedia.Hls(
            url = "https://cdn.example.com/master.m3u8",
            headers = mapOf(
                "Referer" to "https://example.com/",
                "User-Agent" to "BilumeTest/1.0",
            ),
        )

        assertTrue(plain.headers.isEmpty())
        assertEquals(2, withHeaders.headers.size)
        assertNotEquals(plain, withHeaders)
        assertEquals(
            PlayableMedia.Hls(
                "https://cdn.example.com/master.m3u8",
                mapOf("Referer" to "https://example.com/", "User-Agent" to "BilumeTest/1.0"),
            ),
            withHeaders,
        )
    }

    @Test
    fun `progressive with headers differs from default headers`() {
        val plain = PlayableMedia.Progressive("https://cdn.example.com/v.mp4", null)
        val withHeaders = PlayableMedia.Progressive(
            "https://cdn.example.com/v.mp4",
            null,
            mapOf("Referer" to "https://example.com/"),
        )

        assertNotEquals(plain, withHeaders)
        assertEquals(plain.videoUrl, withHeaders.videoUrl)
    }
}
