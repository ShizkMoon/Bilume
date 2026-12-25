package app.bilume.core.ui

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class CoverPrefetchTest {

    @Test
    fun `cover entry reuses display bucket url and height`() {
        val small = coverPrefetchEntry(0, "https://i0.hdslb.com/bfs/archive/a.jpg", 200)!!
        assertEquals("https://i0.hdslb.com/bfs/archive/a.jpg@320w_200h_1c.webp", small.url)
        assertEquals(320, small.widthPx)
        assertEquals(200, small.heightPx)

        val medium = coverPrefetchEntry(1, "https://i0.hdslb.com/bfs/archive/b.jpg", 300)!!
        assertEquals("https://i0.hdslb.com/bfs/archive/b.jpg@480w_300h_1c.webp", medium.url)
        assertEquals(480, medium.widthPx)
        assertEquals(300, medium.heightPx)

        val large = coverPrefetchEntry(2, "https://i0.hdslb.com/bfs/archive/c.jpg", 400)!!
        assertEquals("https://i0.hdslb.com/bfs/archive/c.jpg@720w_450h_1c.webp", large.url)
        assertEquals(720, large.widthPx)
        assertEquals(450, large.heightPx)
    }

    @Test
    fun `cover entry ignores blank and invalid urls`() {
        assertNull(coverPrefetchEntry(0, "", 200))
        assertNull(coverPrefetchEntry(0, null, 200))
        assertNull(coverPrefetchEntry(0, "file:///local/cover.jpg", 200))
    }

    @Test
    fun `planner waits until the last visible item reaches the prefetch threshold`() {
        val entries = entries(20)
        val plan = planCoverPrefetch(
            entries = entries,
            itemCount = 20,
            lastVisibleIndex = 10,
            previousItemCount = 20,
            requestedKeys = emptySet(),
        )
        assertTrue(plan.isEmpty())
    }

    @Test
    fun `planner prefetches eight covers after the last visible item`() {
        val entries = entries(20)
        val plan = planCoverPrefetch(
            entries = entries,
            itemCount = 20,
            lastVisibleIndex = 11,
            previousItemCount = 20,
            requestedKeys = emptySet(),
        )
        assertEquals((12..19).toList(), plan.map { it.itemIndex })
        assertEquals(8, plan.size)
    }

    @Test
    fun `planner skips requested covers instead of repeating them`() {
        val entries = entries(20)
        val requested = setOf(entries[12].key, entries[14].key)
        val plan = planCoverPrefetch(
            entries = entries,
            itemCount = 20,
            lastVisibleIndex = 11,
            previousItemCount = 20,
            requestedKeys = requested,
        )
        assertEquals(listOf(13, 15, 16, 17, 18, 19), plan.map { it.itemIndex })
    }

    @Test
    fun `planner prefetches the first eight covers of an appended page near the previous end`() {
        val entries = entries(40)
        val plan = planCoverPrefetch(
            entries = entries,
            itemCount = 40,
            lastVisibleIndex = 12,
            previousItemCount = 20,
            requestedKeys = emptySet(),
        )
        assertEquals((20..27).toList(), plan.map { it.itemIndex })
    }

    @Test
    fun `planner ignores appended pages when scrolling was far from the previous end`() {
        val entries = entries(40)
        val plan = planCoverPrefetch(
            entries = entries,
            itemCount = 40,
            lastVisibleIndex = 10,
            previousItemCount = 20,
            requestedKeys = emptySet(),
        )
        assertTrue(plan.isEmpty())
    }

    @Test
    fun `planner returns nothing for missing visibility or entries`() {
        assertTrue(
            planCoverPrefetch(
                entries = emptyList(),
                itemCount = 20,
                lastVisibleIndex = 15,
                previousItemCount = 20,
                requestedKeys = emptySet(),
            ).isEmpty(),
        )
        assertTrue(
            planCoverPrefetch(
                entries = entries(20),
                itemCount = 20,
                lastVisibleIndex = -1,
                previousItemCount = 20,
                requestedKeys = emptySet(),
            ).isEmpty(),
        )
        assertTrue(
            planCoverPrefetch(
                entries = entries(20),
                itemCount = 0,
                lastVisibleIndex = 0,
                previousItemCount = 20,
                requestedKeys = emptySet(),
            ).isEmpty(),
        )
    }

    private fun entries(count: Int): List<CoverPrefetchEntry> = (0 until count).map { index ->
        coverPrefetchEntry(
            itemIndex = index,
            rawUrl = "https://i0.hdslb.com/bfs/archive/cover$index.jpg",
            targetWidthPx = 200,
        )!!
    }
}
