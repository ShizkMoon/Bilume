package app.bilume.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageUrlTest {
    @Test
    fun `normalize completes protocol relative and upgrades http`() {
        assertEquals("https://i0.hdslb.com/bfs/archive/a.jpg", BiliImageUrl.normalize("//i0.hdslb.com/bfs/archive/a.jpg"))
        assertEquals("https://i0.hdslb.com/bfs/archive/a.jpg", BiliImageUrl.normalize("http://i0.hdslb.com/bfs/archive/a.jpg"))
        assertEquals("https://i0.hdslb.com/bfs/archive/a.jpg", BiliImageUrl.normalize(" https://i0.hdslb.com/bfs/archive/a.jpg "))
    }

    @Test
    fun `normalize rejects blank non http and unsafe characters`() {
        assertNull(BiliImageUrl.normalize(null))
        assertNull(BiliImageUrl.normalize(""))
        assertNull(BiliImageUrl.normalize("   "))
        assertNull(BiliImageUrl.normalize("file:///etc/passwd"))
        assertNull(BiliImageUrl.normalize("javascript:alert(1)"))
        assertNull(BiliImageUrl.normalize("https://"))
        assertNull(BiliImageUrl.normalize("https://i0.hdslb.com/a b.jpg"))
        assertNull(BiliImageUrl.normalize("/relative/a.jpg"))
    }

    @Test
    fun `cover appends 16 by 10 webp suffix from fixed buckets`() {
        val base = "https://i0.hdslb.com/bfs/archive/a.jpg"
        assertEquals("$base@320w_200h_1c.webp", BiliImageUrl.cover(base, 200))
        assertEquals("$base@480w_300h_1c.webp", BiliImageUrl.cover(base, 300))
        assertEquals("$base@720w_450h_1c.webp", BiliImageUrl.cover(base, 400))
        assertEquals("$base@720w_450h_1c.webp", BiliImageUrl.cover(base, 4096))
        assertEquals("$base@320w_200h_1c.webp", BiliImageUrl.cover(base, 0))
    }

    @Test
    fun `cover replaces existing size suffix and keeps query`() {
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/a.jpg@480w_300h_1c.webp?x=1",
            BiliImageUrl.cover("https://i0.hdslb.com/bfs/archive/a.jpg@100w_100h.webp?x=1", 300),
        )
    }

    @Test
    fun `avatar appends square webp suffix`() {
        assertEquals(
            "https://i0.hdslb.com/bfs/face/a.jpg@96w_96h_1c.webp",
            BiliImageUrl.avatar("https://i0.hdslb.com/bfs/face/a.jpg"),
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/face/a.jpg@64w_64h_1c.webp",
            BiliImageUrl.avatar("https://i0.hdslb.com/bfs/face/a.jpg", 64),
        )
    }

    @Test
    fun `original strips size suffix for fallback`() {
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/a.jpg",
            BiliImageUrl.original("https://i0.hdslb.com/bfs/archive/a.jpg@720w_450h_1c.webp"),
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/a.jpg?x=1",
            BiliImageUrl.original("https://i0.hdslb.com/bfs/archive/a.jpg@720w_450h_1c.webp?x=1"),
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/a.jpg",
            BiliImageUrl.original("//i0.hdslb.com/bfs/archive/a.jpg"),
        )
        assertNull(BiliImageUrl.original(null))
        assertNull(BiliImageUrl.original("not a url"))
    }

    @Test
    fun `cover bucket applies 1_5x target and caps at 720`() {
        assertEquals(320, BiliImageUrl.coverBucket(0))
        assertEquals(320, BiliImageUrl.coverBucket(213))
        assertEquals(480, BiliImageUrl.coverBucket(214))
        assertEquals(480, BiliImageUrl.coverBucket(320))
        assertEquals(720, BiliImageUrl.coverBucket(321))
        assertEquals(720, BiliImageUrl.coverBucket(480))
        assertEquals(720, BiliImageUrl.coverBucket(Int.MAX_VALUE))
    }
}
