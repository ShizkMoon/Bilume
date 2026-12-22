package app.bilume.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CursorPagerTest {

    @Test
    fun `empty page initializes and marks end`() = runTest {
        var calls = 0
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { key ->
                calls += 1
                assertNull(key)
                PageResult(items = emptyList(), nextKey = null, end = true)
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        assertTrue(pager.state.value.refreshing)
        assertFalse(pager.state.value.initialized)

        advanceUntilIdle()

        val state = pager.state.value
        assertTrue(state.initialized)
        assertFalse(state.refreshing)
        assertTrue(state.end)
        assertEquals(emptyList(), state.items)
        assertNull(state.refreshError)
        assertEquals(1, calls)
    }

    @Test
    fun `single page list then loadMore applies next key and end`() = runTest {
        val keys = mutableListOf<String?>()
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { key ->
                keys += key
                when (key) {
                    null -> PageResult(items = listOf(1, 2), nextKey = "cursor-2", end = false)
                    else -> PageResult(items = listOf(3), nextKey = null, end = true)
                }
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()
        with(pager.state.value) {
            assertEquals(listOf(1, 2), items)
            assertEquals("cursor-2", nextKey)
            assertFalse(end)
            assertTrue(initialized)
            assertFalse(refreshing)
        }

        pager.loadMore()
        assertTrue(pager.state.value.loadingMore)
        advanceUntilIdle()
        with(pager.state.value) {
            assertEquals(listOf(1, 2, 3), items)
            assertNull(nextKey)
            assertTrue(end)
            assertFalse(loadingMore)
        }
        assertEquals(listOf<String?>(null, "cursor-2"), keys)

        pager.loadMore()
        advanceUntilIdle()
        assertEquals(2, keys.size, "end 后不再请求")
    }

    @Test
    fun `refresh deduplicates in-page items and keeps first occurrence`() = runTest {
        val pager = CursorPager<String, Pair<Int, String>>(
            scope = this,
            keyOf = { it.first },
            load = {
                PageResult(
                    items = listOf(1 to "first", 2 to "second", 1 to "duplicate"),
                    nextKey = "next",
                    end = false,
                )
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()

        assertEquals(listOf(1 to "first", 2 to "second"), pager.state.value.items)
    }

    @Test
    fun `unordered pages merge by arrival order without duplicates`() = runTest {
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { key ->
                if (key == null) {
                    PageResult(items = listOf(3, 1, 2), nextKey = "k2", end = false)
                } else {
                    PageResult(items = listOf(2, 4, 1, 5, 3), nextKey = null, end = false)
                }
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()
        pager.loadMore()
        advanceUntilIdle()

        assertEquals(listOf(3, 1, 2, 4, 5), pager.state.value.items)
        assertTrue(pager.state.value.end, "nextKey 为空时视为结束")
    }

    @Test
    fun `refresh cancels in-flight loadMore and wins race`() = runTest {
        val loadMoreGate = CompletableDeferred<PageResult<String, Int>>()
        var refreshCalls = 0
        var loadMoreCalls = 0
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { key ->
                if (key == null) {
                    refreshCalls += 1
                    if (refreshCalls == 1) {
                        PageResult(items = listOf(1), nextKey = "k2", end = false)
                    } else {
                        PageResult(items = listOf(10, 11), nextKey = "k3", end = false)
                    }
                } else {
                    loadMoreCalls += 1
                    loadMoreGate.await()
                }
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()

        pager.loadMore()
        runCurrent()
        assertEquals(1, loadMoreCalls)
        assertTrue(pager.state.value.loadingMore)

        pager.refresh()
        assertTrue(pager.state.value.refreshing)
        assertFalse(pager.state.value.loadingMore)
        advanceUntilIdle()

        assertEquals(listOf(10, 11), pager.state.value.items)
        assertEquals("k3", pager.state.value.nextKey)

        loadMoreGate.complete(PageResult(items = listOf(99), nextKey = null, end = true))
        advanceUntilIdle()
        assertEquals(listOf(10, 11), pager.state.value.items, "被取消的加载结果不得写入")
        assertNull(pager.state.value.loadMoreError)
    }

    @Test
    fun `stale refresh result is discarded`() = runTest {
        val firstGate = CompletableDeferred<PageResult<String, Int>>()
        var refreshCalls = 0
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = {
                refreshCalls += 1
                if (refreshCalls == 1) {
                    try {
                        firstGate.await()
                    } catch (_: CancellationException) {
                        // 模拟不协作的加载：忽略取消并继续返回旧结果
                    }
                    PageResult(items = listOf(1, 2), nextKey = "old", end = false)
                } else {
                    PageResult(items = listOf(7), nextKey = "new", end = false)
                }
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        runCurrent()
        pager.refresh()
        advanceUntilIdle()

        assertEquals(listOf(7), pager.state.value.items)
        assertEquals("new", pager.state.value.nextKey)

        firstGate.complete(PageResult(items = listOf(1, 2), nextKey = "old", end = false))
        advanceUntilIdle()
        assertEquals(listOf(7), pager.state.value.items)
        assertEquals("new", pager.state.value.nextKey)
        assertNull(pager.state.value.refreshError)
    }

    @Test
    fun `loadMore is mutually exclusive and ignores rapid repeat calls`() = runTest {
        val gate = CompletableDeferred<PageResult<String, Int>>()
        var refreshCalls = 0
        var loadMoreCalls = 0
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { key ->
                if (key == null) {
                    refreshCalls += 1
                    PageResult(items = listOf(1), nextKey = "k2", end = false)
                } else {
                    loadMoreCalls += 1
                    gate.await()
                }
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()

        pager.loadMore()
        pager.loadMore()
        pager.loadMore()
        runCurrent()

        assertEquals(1, loadMoreCalls)
        assertEquals(1, refreshCalls)
        assertTrue(pager.state.value.loadingMore)
        assertEquals(listOf(1), pager.state.value.items)

        gate.complete(PageResult(items = listOf(2), nextKey = "k3", end = false))
        advanceUntilIdle()

        assertEquals(1, loadMoreCalls)
        assertEquals(listOf(1, 2), pager.state.value.items)
        assertEquals("k3", pager.state.value.nextKey)
        assertFalse(pager.state.value.loadingMore)
    }

    @Test
    fun `refresh failure preserves old data cursor and end state`() = runTest {
        var refreshCalls = 0
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { key ->
                if (key == null) {
                    refreshCalls += 1
                    if (refreshCalls == 1) {
                        PageResult(items = listOf(1, 2), nextKey = "k2", end = false)
                    } else {
                        throw AppError.Http(503).asException()
                    }
                } else {
                    PageResult(items = listOf(3), nextKey = null, end = true)
                }
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()
        pager.refresh()
        advanceUntilIdle()

        with(pager.state.value) {
            assertEquals(listOf(1, 2), items)
            assertEquals("k2", nextKey)
            assertFalse(end)
            assertEquals(AppError.Http(503), refreshError)
            assertFalse(refreshing)
            assertTrue(initialized)
        }

        pager.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3), pager.state.value.items)
        assertTrue(pager.state.value.end)
    }

    @Test
    fun `initial refresh failure initializes with empty data and error`() = runTest {
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { throw AppError.NetworkUnavailable.asException() },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()

        with(pager.state.value) {
            assertTrue(initialized)
            assertEquals(emptyList(), items)
            assertEquals(AppError.NetworkUnavailable, refreshError)
            assertFalse(refreshing)
        }
    }

    @Test
    fun `loadMore failure preserves data and retryLoadMore recovers`() = runTest {
        var loadMoreCalls = 0
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { key ->
                if (key == null) {
                    PageResult(items = listOf(1), nextKey = "k2", end = false)
                } else {
                    loadMoreCalls += 1
                    if (loadMoreCalls == 1) {
                        throw AppError.Timeout.asException()
                    } else {
                        PageResult(items = listOf(2), nextKey = null, end = true)
                    }
                }
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()
        pager.loadMore()
        advanceUntilIdle()

        with(pager.state.value) {
            assertEquals(listOf(1), items)
            assertEquals("k2", nextKey)
            assertFalse(end)
            assertEquals(AppError.Timeout, loadMoreError)
            assertFalse(loadingMore)
        }

        pager.retryLoadMore()
        advanceUntilIdle()

        with(pager.state.value) {
            assertEquals(listOf(1, 2), items)
            assertNull(nextKey)
            assertTrue(end)
            assertNull(loadMoreError)
        }
        assertEquals(2, loadMoreCalls)
    }

    @Test
    fun `cancellation does not surface an error`() = runTest {
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { throw CancellationException("cancelled") },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()

        with(pager.state.value) {
            assertNull(refreshError)
            assertNull(loadMoreError)
            assertFalse(refreshing)
            assertFalse(loadingMore)
            assertTrue(initialized)
        }
    }

    @Test
    fun `next key null or end true blocks further loadMore`() = runTest {
        var calls = 0
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = {
                calls += 1
                PageResult(items = listOf(1), nextKey = "k2", end = true)
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()
        assertTrue(pager.state.value.end)
        assertEquals("k2", pager.state.value.nextKey)

        pager.retryLoadMore()
        advanceUntilIdle()
        assertEquals(1, calls)
        assertNull(pager.state.value.loadMoreError)
    }

    @Test
    fun `visible index prefetches within eight items of the end`() = runTest {
        var loadMoreCalls = 0
        val pager = CursorPager<String, Int>(
            scope = this,
            keyOf = { it },
            load = { key ->
                if (key == null) {
                    PageResult(items = (1..10).toList(), nextKey = "k2", end = false)
                } else {
                    loadMoreCalls += 1
                    PageResult(items = (11..20).toList(), nextKey = null, end = true)
                }
            },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        pager.refresh()
        advanceUntilIdle()

        pager.onVisibleIndexChanged(-1)
        pager.onVisibleIndexChanged(0)
        advanceUntilIdle()
        assertEquals(0, loadMoreCalls, "距末尾 9 项不预取")

        pager.onVisibleIndexChanged(1)
        advanceUntilIdle()
        assertEquals(1, loadMoreCalls, "距末尾 8 项触发预取")
        assertEquals((1..20).toList(), pager.state.value.items)
    }
}
