package app.bilume.feature.dynamic

import app.bilume.core.model.DynamicItem
import app.bilume.core.model.DynamicStats
import app.bilume.core.model.VideoSummary
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class DynamicCoverPrefetchTest {

    private fun card(item: DynamicItem): DynamicCardUi = DynamicCardUi(
        item = item,
        stats = DynamicStats(),
    )

    @Test
    fun `video and article covers use top level slots`() {
        val videoCard = card(
            DynamicItem.Video(
                id = "v1",
                video = VideoSummary(bvid = "BV1", coverUrl = "https://i0.hdslb.com/video.jpg"),
            ),
        )
        val articleCard = card(
            DynamicItem.Article(
                id = "a1",
                coverUrl = "https://i0.hdslb.com/article.jpg",
            ),
        )

        assertEquals(
            listOf(DynamicCoverSlot("https://i0.hdslb.com/video.jpg", nested = false)),
            videoCard.coverSlots(),
        )
        assertEquals(
            listOf(DynamicCoverSlot("https://i0.hdslb.com/article.jpg", nested = false)),
            articleCard.coverSlots(),
        )
    }

    @Test
    fun `forwarded covers are marked nested and unavailable originals are skipped`() {
        val original = DynamicItem.Video(
            id = "v2",
            video = VideoSummary(bvid = "BV2", coverUrl = "https://i0.hdslb.com/forward.jpg"),
        )
        val forwarded = card(
            DynamicItem.Forward(
                id = "f1",
                original = original,
            ),
        )
        val unavailable = card(
            DynamicItem.Forward(
                id = "f2",
                original = original,
                originalUnavailable = true,
            ),
        )

        assertEquals(
            listOf(DynamicCoverSlot("https://i0.hdslb.com/forward.jpg", nested = true)),
            forwarded.coverSlots(),
        )
        assertTrue(unavailable.coverSlots().isEmpty())
    }

    @Test
    fun `folded second level forward and image grids are not cover prefetched`() {
        val nestedForward = DynamicItem.Forward(
            id = "f-inner",
            original = DynamicItem.Article(
                id = "a-inner",
                coverUrl = "https://i0.hdslb.com/inner.jpg",
            ),
        )
        val secondLevel = card(DynamicItem.Forward(id = "f-outer", original = nestedForward))
        val imageText = card(
            DynamicItem.ImageText(
                id = "i1",
                images = listOf("https://i0.hdslb.com/grid1.jpg", "https://i0.hdslb.com/grid2.jpg"),
            ),
        )
        val text = card(DynamicItem.Text(id = "t1", content = "纯文本"))
        val blankArticle = card(DynamicItem.Article(id = "a2", coverUrl = " "))

        assertTrue(secondLevel.coverSlots().isEmpty())
        assertTrue(imageText.coverSlots().isEmpty())
        assertTrue(text.coverSlots().isEmpty())
        assertTrue(blankArticle.coverSlots().isEmpty())
    }
}
