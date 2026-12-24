package app.bilume.feature.bangumi

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnimeStreamSnifferTest {

    @Test
    fun extractMediaUrl_acceptsHttpHlsAndMp4() {
        assertEquals(
            "https://cdn.example.com/live/master.m3u8",
            AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/live/master.m3u8"),
        )
        assertEquals(
            "https://cdn.example.com/video/ep1.mp4?token=abc",
            AnimeStreamUrlDetector.extractMediaUrl("  https://cdn.example.com/video/ep1.mp4?token=abc  "),
        )
        assertEquals(
            "http://cdn.example.com/stream/index.m3u8",
            AnimeStreamUrlDetector.extractMediaUrl("http://cdn.example.com/stream/index.m3u8"),
        )
        assertEquals(
            "https://cdn.example.com/play?format=m3u8&id=1",
            AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/play?format=m3u8&id=1"),
        )
        assertEquals(
            "https://cdn.example.com/hls/stream_m3u8_720/index",
            AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/hls/stream_m3u8_720/index"),
        )
    }

    @Test
    fun extractMediaUrl_rejectsNonHttpAndIgnoredAssets() {
        assertNull(AnimeStreamUrlDetector.extractMediaUrl(""))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("   "))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("ftp://example.com/a.m3u8"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("rtmp://example.com/a.mp4"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("/relative/a.m3u8"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/seg/1.ts"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/img/poster.jpg"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/img/poster.png?x=.m3u8"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/img/poster.webp"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/assets/app.js"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/assets/site.css"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/fonts/a.woff"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/page.html"))
    }

    @Test
    fun extractMediaUrl_rejectsAdsAndAnalytics() {
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://doubleclick.net/ad/video.m3u8"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://adservice.google.com/video.mp4"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://www.googlesyndication.com/video.mp4"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://stats.example.com/analytics/video.m3u8"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/ad/clip.mp4"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/ads/clip.m3u8"))
        assertNull(AnimeStreamUrlDetector.extractMediaUrl("https://cdn.example.com/player?adservice=true&file=a.m3u8"))
    }

    @Test
    fun extractDirectMediaUrl_acceptsOpaqueCdnAndRejectsAssets() {
        val opaque = "https://v16-livesaas-vod.bytepluscdn.com/a61f0cf60a277d872599b58f4d488f0a/6b2dd069/video/tos/alisg/tos-alisg-v-0051c001-sg/okfPoVbbGSDef7PE6bF1OEmUDk0DEAC32TTgZA/?a=1&ch=0"
        assertEquals(opaque, AnimeStreamUrlDetector.extractDirectMediaUrl(opaque))
        assertNull(AnimeStreamUrlDetector.extractDirectMediaUrl(""))
        assertNull(AnimeStreamUrlDetector.extractDirectMediaUrl("blob:https://yyds.wuzhoupai.com:8443/abc"))
        assertNull(AnimeStreamUrlDetector.extractDirectMediaUrl("https://cdn.example.com/poster.jpg"))
        assertNull(AnimeStreamUrlDetector.extractDirectMediaUrl("https://cdn.example.com/seg/1.ts"))
        assertNull(AnimeStreamUrlDetector.extractDirectMediaUrl("https://doubleclick.net/video/tos/x"))
    }

    @Test
    fun pickBest_prefersEarliestHlsThenEarliestMp4() {
        val candidates = listOf(
            "https://cdn.example.com/clip.mp4",
            "https://cdn.example.com/hls/a.m3u8",
            "https://cdn.example.com/hls/b.m3u8",
            "https://cdn.example.com/clip.mp4",
            "https://doubleclick.net/ad.m3u8",
            "https://cdn.example.com/seg/1.ts",
        )
        assertEquals(
            "https://cdn.example.com/hls/a.m3u8",
            AnimeStreamUrlDetector.pickBest(candidates),
        )
        assertEquals(
            "https://cdn.example.com/clip.mp4",
            AnimeStreamUrlDetector.pickBest(
                listOf(
                    "https://cdn.example.com/clip.mp4",
                    "https://cdn.example.com/other.mp4",
                ),
            ),
        )
        assertEquals(
            "https://cdn.example.com/first.mp4",
            AnimeStreamUrlDetector.pickBest(
                listOf(
                    "https://cdn.example.com/seg/1.ts",
                    "https://cdn.example.com/first.mp4",
                    "https://cdn.example.com/second.mp4",
                ),
            ),
        )
    }

    @Test
    fun pickBest_returnsNullWhenNoPlayableCandidate() {
        assertNull(AnimeStreamUrlDetector.pickBest(emptyList()))
        assertNull(
            AnimeStreamUrlDetector.pickBest(
                listOf(
                    "https://cdn.example.com/seg/1.ts",
                    "https://cdn.example.com/poster.jpg",
                    "https://www.googlesyndication.com/ad.m3u8",
                ),
            ),
        )
    }

    @Test
    fun pickBest_deduplicatesTrimmedUrlsPreservingOrder() {
        assertEquals(
            "https://cdn.example.com/a.m3u8",
            AnimeStreamUrlDetector.pickBest(
                listOf(
                    " https://cdn.example.com/a.m3u8 ",
                    "https://cdn.example.com/a.m3u8",
                ),
            ),
        )
    }

    @Test
    fun pickPlayerIframe_selectsAgeIframeWithUrlQuery() {
        val candidates = listOf(
            "https://www.googlesyndication.com/pagead/js/adsbygoogle.js",
            "https://doubleclick.net/ads?url=ad_xxx",
            "about:blank",
            "https://yyds.wuzhoupai.com:8443/?url=age_xxx",
        )
        assertEquals(
            "https://yyds.wuzhoupai.com:8443/?url=age_xxx",
            AnimeStreamUrlDetector.pickPlayerIframe(candidates, "https://www.agedm.io/play/20220121/1/1"),
        )
    }

    @Test
    fun pickPlayerIframe_selectsKeywordPlayerWithoutUrlQuery() {
        assertEquals(
            "https://cdn.example.com/embed/player/123",
            AnimeStreamUrlDetector.pickPlayerIframe(
                listOf("https://cdn.example.com/embed/player/123"),
                "https://www.agedm.io/play/20220121/1/1",
            ),
        )
    }

    @Test
    fun pickPlayerIframe_rejectsAdIframes() {
        assertNull(
            AnimeStreamUrlDetector.pickPlayerIframe(
                listOf(
                    "https://doubleclick.net/player?url=ad_xxx",
                    "https://www.googlesyndication.com/video/embed",
                    "https://adservice.google.com/player?url=x",
                    "https://stats.example.com/analytics/player",
                    "https://ads.example.com/player/123",
                    "https://cdn.example.com/ads/player/123",
                ),
                "https://www.agedm.io/play/20220121/1/1",
            ),
        )
    }

    @Test
    fun pickPlayerIframe_rejectsNonHttpAndBlank() {
        assertNull(
            AnimeStreamUrlDetector.pickPlayerIframe(
                listOf(
                    "",
                    "   ",
                    "about:blank",
                    "javascript:void(0)",
                    "ftp://example.com/player?url=x",
                    "//yyds.wuzhoupai.com:8443/?url=age_xxx",
                    "/player?url=age_xxx",
                ),
                "https://www.agedm.io/play/20220121/1/1",
            ),
        )
    }

    @Test
    fun pickPlayerIframe_returnsNullWhenNoCandidates() {
        assertNull(AnimeStreamUrlDetector.pickPlayerIframe(emptyList(), "https://www.agedm.io/play/20220121/1/1"))
        assertNull(
            AnimeStreamUrlDetector.pickPlayerIframe(
                listOf(
                    "https://cdn.example.com/static/logo.png",
                    "https://cdn.example.com/static/app.js",
                    "https://cdn.example.com/static/site.css",
                ),
                "https://www.agedm.io/play/20220121/1/1",
            ),
        )
    }

    @Test
    fun pickPlayerIframe_excludesCurrentPageUrl() {
        assertNull(
            AnimeStreamUrlDetector.pickPlayerIframe(
                listOf(
                    "https://www.agedm.io/play/20220121/1/1",
                    "https://www.agedm.io/play/20220121/1/1#player",
                    "https://www.agedm.io/play/20220121/1/1/",
                ),
                "https://www.agedm.io/play/20220121/1/1",
            ),
        )
        assertEquals(
            "https://yyds.wuzhoupai.com:8443/?url=age_xxx",
            AnimeStreamUrlDetector.pickPlayerIframe(
                listOf(
                    "https://www.agedm.io/play/20220121/1/1?tab=player",
                    "https://yyds.wuzhoupai.com:8443/?url=age_xxx",
                ),
                "https://www.agedm.io/play/20220121/1/1",
            ),
        )
    }

    @Test
    fun streamHeaders_containsRefererAndMobileUserAgent() {
        val headers = AnimeStreamUrlDetector.streamHeaders("https://site.example.com/ep/1")
        assertEquals("https://site.example.com/ep/1", headers["Referer"])
        assertEquals(AnimeStreamUrlDetector.MOBILE_UA, headers["User-Agent"])
        assertTrue(AnimeStreamUrlDetector.MOBILE_UA.contains("Android 14"))
        assertTrue(AnimeStreamUrlDetector.MOBILE_UA.contains("Mobile Safari"))
        assertEquals(2, headers.size)
    }
}
