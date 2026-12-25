package app.bilume.feature.home

import androidx.compose.ui.unit.dp
import app.bilume.core.data.feed.FeedTab
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.ui.VideoCardData
import app.bilume.core.ui.videoCardBoundsKey
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.Test

class HomeLayoutTest {

    @Test
    fun `fixed feed columns follow width class`() {
        assertEquals(1, homeFeedColumns(BilumeWidthClass.Compact))
        assertEquals(2, homeFeedColumns(BilumeWidthClass.Medium))
        assertEquals(3, homeFeedColumns(BilumeWidthClass.Expanded))
        assertEquals(4, homeFeedColumns(BilumeWidthClass.Large))
        assertEquals(5, homeFeedColumns(BilumeWidthClass.XL))
    }

    @Test
    fun `feed tabs have chinese labels`() {
        assertEquals("推荐", FeedTab.Recommend.label())
        assertEquals("热门", FeedTab.Popular.label())
    }

    @Test
    fun `continue watching card width fits the content area`() {
        assertEquals(300.dp, continueWatchingCardWidth(BilumeWidthClass.Compact, 360.dp))
        assertEquals(300.dp, continueWatchingCardWidth(BilumeWidthClass.Compact, 412.dp))
        assertEquals(340.dp, continueWatchingCardWidth(BilumeWidthClass.Medium, 840.dp))
        assertEquals(340.dp, continueWatchingCardWidth(BilumeWidthClass.Expanded, 1280.dp))
        assertEquals(288.dp, continueWatchingCardWidth(BilumeWidthClass.Compact, 320.dp))
        assertEquals(0.dp, continueWatchingCardWidth(BilumeWidthClass.Compact, 20.dp))
    }

    @Test
    fun `continue watching progress clamps and duration converts to seconds`() {
        assertEquals(0f, continueWatchingProgress(-0.2f))
        assertEquals(1f, continueWatchingProgress(1.8f))
        assertEquals(0.42f, continueWatchingProgress(0.42f))
        assertEquals(0f, continueWatchingProgress(Float.NaN))
        assertEquals(180L, continueWatchingDurationSec(180_000L))
        assertEquals(0L, continueWatchingDurationSec(0L))
        assertEquals(0L, continueWatchingDurationSec(-1_000L))
    }

    @Test
    fun `feed columns follow content width class instead of window width`() {
        val contentWidthClass = bilumeContentWidthClass(contentWidth = 1280.dp)
        assertEquals(BilumeWidthClass.Large, contentWidthClass)
        assertEquals(4, homeFeedColumns(contentWidthClass))
        assertEquals(2, homeFeedColumns(bilumeContentWidthClass(contentWidth = 700.dp)))
    }

    @Test
    fun `blank video ids do not share one lazy key`() {
        val first = VideoCardData(id = "", title = "第一条", coverUrl = "https://a/1.jpg")
        val second = VideoCardData(id = "", title = "第二条", coverUrl = "https://a/2.jpg")
        assertEquals(homeVideoFeedKey(first, 0), homeVideoFeedKey(first, 9))
        assertNotEquals(homeVideoFeedKey(first, 0), homeVideoFeedKey(second, 1))
        assertNotEquals(homeVideoFeedKey(first, 0), homeVideoFeedKey(second, 0))
        assertEquals(homeVideoFeedKey(first, 0), homeVideoFeedKey(first.copy(title = "第一条"), 3))
        assertEquals(
            homeVideoFeedKey(VideoCardData(id = "", title = "", coverUrl = ""), 2),
            homeVideoFeedKey(VideoCardData(id = "", title = "", coverUrl = ""), 2),
        )
    }

    @Test
    fun `non blank video id drives the lazy key and shared bounds key`() {
        val card = VideoCardData(id = "BV1xx", title = "标题", coverUrl = "cover")
        assertEquals("home:video:BV1xx", homeVideoFeedKey(card, 4))
        assertEquals(videoCardBoundsKey("BV1xx"), homeVideoBoundsKey(card))
        assertNotNull(homeVideoBoundsKey(card))
        assertNull(homeVideoBoundsKey(card.copy(id = "  ")))
    }

    @Test
    fun `continue watching key combines bvid and cid`() {
        val first = ContinueWatchingItem(bvid = "BV1xx", title = "t", upName = "u", progressFraction = 0.2f, cid = 11L)
        val second = first.copy(cid = 22L)
        assertEquals("BV1xx:11", continueWatchingItemKey(first))
        assertNotEquals(continueWatchingItemKey(first), continueWatchingItemKey(second))
    }
}
