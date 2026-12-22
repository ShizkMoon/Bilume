package app.bilume.core.navigation

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeepLinkTest {
    private val bv = "BV1xx411c7mD"

    @Test
    fun `parses bilibili scheme video links`() {
        assertEquals(
            DeepLinkResult.Route(VideoRoute(bv)),
            DeepLinkParser.parse("bilibili://video/$bv"),
        )
        assertEquals(
            DeepLinkResult.Route(VideoRoute(bv, cid = 123_456L, page = 2)),
            DeepLinkParser.parse("bilibili://video/$bv?p=2&cid=123456"),
        )
        assertEquals(
            DeepLinkResult.Route(VideoRoute(bv)),
            DeepLinkParser.parse("bilibili://video/$bv/"),
        )
        assertEquals(
            DeepLinkResult.Route(VideoRoute(bv)),
            DeepLinkParser.parse("BILIBILI://VIDEO/$bv"),
        )
        assertEquals(
            VideoRoute(bv),
            DeepLinkParser.parseRoute("bilibili://video/$bv"),
        )
    }

    @Test
    fun `parses bilibili web video links with whitelisted extras`() {
        assertEquals(
            DeepLinkResult.Route(VideoRoute(bv)),
            DeepLinkParser.parse("https://www.bilibili.com/video/$bv"),
        )
        assertEquals(
            DeepLinkResult.Route(VideoRoute(bv, page = 3)),
            DeepLinkParser.parse("https://www.bilibili.com/video/$bv/?p=3&spm_id_from=333.1007&vd_source=abc"),
        )
        assertEquals(
            DeepLinkResult.Route(VideoRoute(bv, cid = 99L, page = 2)),
            DeepLinkParser.parse("https://www.bilibili.com/video/$bv?cid=99&p=2#reply"),
        )
        assertEquals(
            DeepLinkResult.Route(VideoRoute(bv)),
            DeepLinkParser.parse("https://www.bilibili.com:443/video/$bv"),
        )
    }

    @Test
    fun `parses b23 short links without resolving them`() {
        assertEquals(DeepLinkResult.ShortLink("abc123"), DeepLinkParser.parse("https://b23.tv/abc123"))
        assertEquals(
            DeepLinkResult.ShortLink("AbC_09-xy"),
            DeepLinkParser.parse("https://b23.tv/AbC_09-xy?share_source=copy"),
        )
        assertNull(DeepLinkParser.parseRoute("https://b23.tv/abc123"))
        assertNull(DeepLinkParser.parse("https://b23.tv/abc123")?.toInitialBackStack())
    }

    @Test
    fun `deep link back stack keeps the default root underneath`() {
        val link = DeepLinkParser.parse("https://www.bilibili.com/video/$bv?p=2")
        val parsed = requireNotNull(link)
        assertEquals(
            listOf(HomeRoute, VideoRoute(bv, page = 2)),
            parsed.toInitialBackStack(),
        )
        assertEquals(
            listOf(BangumiRoute, VideoRoute(bv, page = 2)),
            parsed.toInitialBackStack(NavigationDestination.BANGUMI),
        )
    }

    @Test
    fun `rejects untrusted hosts schemes and malformed urls`() {
        val invalid = listOf(
            "",
            " ",
            " https://www.bilibili.com/video/$bv",
            "https://www.bilibili.com/video/$bv ",
            "https://www.bilibili.com/video/$bv\n",
            "http://www.bilibili.com/video/$bv",
            "https://evil.example/video/$bv",
            "https://www.bilibili.com.evil.example/video/$bv",
            "https://evil.example/?next=https://www.bilibili.com/video/$bv",
            "https://www.bilibili.com@evil.example/video/$bv",
            "https://user:pass@www.bilibili.com/video/$bv",
            "https://www.bilibili.com:444/video/$bv",
            "https://www.bilibili.com/video/av12345",
            "https://www.bilibili.com/video/$bv/extra",
            "https://www.bilibili.com/video/$bv/../$bv",
            "https://www.bilibili.com/video/BV123",
            "https://www.bilibili.com/video/bv1xx411c7mD",
            "https://www.bilibili.com/video/$bv?p=0",
            "https://www.bilibili.com/video/$bv?p=-1",
            "https://www.bilibili.com/video/$bv?p=abc",
            "https://www.bilibili.com/video/$bv?p=2&p=3",
            "https://www.bilibili.com/video/$bv?p=1234567890",
            "https://www.bilibili.com/video/$bv?cid=0",
            "https://www.bilibili.com/video/$bv?cid=-1",
            "https://www.bilibili.com/video/$bv?cid=abc",
            "https://www.bilibili.com/video/$bv?&p=2",
            "https://www.bilibili.com/video/$bv?p=%ZZ",
            "bilibili://video/$bv/extra",
            "bilibili://video//$bv",
            "bilibili://video/$bv?p=0",
            "bilibili://video:443/$bv",
            "bilibili://user/123",
            "bilibili://video/",
            "javascript:alert(1)",
            "file:///data/data/app.bilume/files/secret",
            "data:text/html,<script>alert(1)</script>",
            "https://b23.tv/",
            "https://b23.tv/abc/def",
            "https://b23.tv/../secret",
            "https://b23.tv/abc%2Fdef",
            "https://b23.tv/${"a".repeat(33)}",
            "https://b23.tv.evil.example/abc123",
            "https://evil.example@b23.tv/abc123",
            "https://www.bilibili.com/video/..%2F$bv",
            "https://www.bilibili.com/video/$bv?p=2&cid=3&cid=4",
            "x".repeat(2_049),
        )
        invalid.forEach { raw ->
            assertNull(DeepLinkParser.parse(raw), "link should be rejected: $raw")
        }
    }
}
