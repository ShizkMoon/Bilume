package app.bilume.feature.profile

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class ProfileLoadMoreTest {

    @Test
    fun `empty page and empty layout never trigger load more`() {
        assertFalse(isNearListEnd(totalItems = 0, lastVisibleIndex = 0))
        assertFalse(isNearListEnd(totalItems = 0, lastVisibleIndex = -1))
        assertFalse(
            shouldTriggerLoadMore(
                hasMore = true,
                isLoadingMore = false,
                totalItems = 0,
                lastVisibleIndex = 0,
            ),
        )
    }

    @Test
    fun `near end requires last visible item within threshold`() {
        assertTrue(isNearListEnd(totalItems = 10, lastVisibleIndex = 6))
        assertTrue(isNearListEnd(totalItems = 10, lastVisibleIndex = 9))
        assertFalse(isNearListEnd(totalItems = 10, lastVisibleIndex = 5))
        assertTrue(
            shouldTriggerLoadMore(
                hasMore = true,
                isLoadingMore = false,
                isRefreshing = false,
                totalItems = 10,
                lastVisibleIndex = 7,
            ),
        )
    }

    @Test
    fun `no more data or in-flight load suppresses trigger`() {
        assertFalse(
            shouldTriggerLoadMore(
                hasMore = false,
                isLoadingMore = false,
                totalItems = 10,
                lastVisibleIndex = 9,
            ),
        )
        assertFalse(
            shouldTriggerLoadMore(
                hasMore = true,
                isLoadingMore = true,
                totalItems = 10,
                lastVisibleIndex = 9,
            ),
        )
        assertFalse(
            shouldTriggerLoadMore(
                hasMore = true,
                isLoadingMore = false,
                isRefreshing = true,
                totalItems = 10,
                lastVisibleIndex = 9,
            ),
        )
    }

    @Test
    fun `gate triggers once per near-end approach and rearms after scrolling away`() {
        val gate = LoadMoreGate()
        val nearEnd = LoadMoreLayout(
            totalItems = 10,
            lastVisibleIndex = 9,
            hasMore = true,
            isLoadingMore = false,
        )
        assertTrue(gate.update(nearEnd))
        assertFalse(gate.update(nearEnd))
        assertFalse(gate.update(nearEnd.copy(isLoadingMore = true)))

        assertFalse(
            gate.update(
                LoadMoreLayout(
                    totalItems = 20,
                    lastVisibleIndex = 2,
                    hasMore = true,
                    isLoadingMore = false,
                ),
            ),
        )
        assertTrue(gate.update(nearEnd))
    }

    @Test
    fun `gate does not repeat while loading or when empty response clears has more`() {
        val loadingGate = LoadMoreGate()
        val nearEnd = LoadMoreLayout(
            totalItems = 10,
            lastVisibleIndex = 9,
            hasMore = true,
            isLoadingMore = false,
        )
        assertFalse(loadingGate.update(nearEnd.copy(isLoadingMore = true)))
        assertFalse(loadingGate.update(nearEnd))

        val emptyPageGate = LoadMoreGate()
        assertFalse(emptyPageGate.update(nearEnd.copy(hasMore = false)))
        assertFalse(emptyPageGate.update(nearEnd))
    }
}
