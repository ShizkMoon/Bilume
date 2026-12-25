package app.bilume.feature.home

import androidx.compose.ui.unit.dp
import app.bilume.core.data.feed.FeedTab
import app.bilume.core.designsystem.BilumeWidthClass
import kotlin.test.assertEquals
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
}
