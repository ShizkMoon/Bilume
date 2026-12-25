package app.bilume.feature.home

import app.bilume.core.data.feed.FeedTab
import app.bilume.core.ui.VideoCardData
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeUiStateTest {

    private val recommendFeed = HomeFeedState(
        tab = FeedTab.Recommend,
        items = listOf(VideoCardData(id = "BV1", title = "推荐", coverUrl = "")),
        loading = false,
        initialized = true,
        end = true,
    )
    private val popularFeed = HomeFeedState(
        tab = FeedTab.Popular,
        items = listOf(VideoCardData(id = "BV2", title = "热门", coverUrl = "")),
        loading = false,
        initialized = true,
        end = true,
    )

    private fun initialState(): HomeUiState = HomeUiState(
        selectedTab = FeedTab.Recommend,
        tabs = listOf(FeedTab.Recommend, FeedTab.Popular),
        feeds = mapOf(FeedTab.Recommend to recommendFeed, FeedTab.Popular to popularFeed),
    )

    @Test
    fun `withFeed returns the same state when feed content does not change`() {
        val state = initialState()
        val equalFeed = recommendFeed.copy(items = recommendFeed.items.map { it.copy() })

        val updated = state.withFeed(FeedTab.Recommend, equalFeed)

        assertSame(state, updated)
        assertSame(state.feeds, updated.feeds)
    }

    @Test
    fun `withFeed replaces only the changed tab and leaves other tabs untouched`() {
        val state = initialState()
        val changedFeed = recommendFeed.copy(loadingMore = true, end = false)

        val updated = state.withFeed(FeedTab.Recommend, changedFeed)

        assertNotSame(state, updated)
        assertSame(changedFeed, updated.feeds[FeedTab.Recommend])
        assertSame(state.feeds[FeedTab.Popular], updated.feeds[FeedTab.Popular])
        assertEquals(recommendFeed, state.feeds[FeedTab.Recommend])
    }

    @Test
    fun `state flow does not emit when unchanged feed is applied`() = runTest {
        val flow = MutableStateFlow(initialState())
        var emissions = 0
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            flow.drop(1).collect { emissions += 1 }
        }
        val equalFeed = recommendFeed.copy(items = recommendFeed.items.toList())

        flow.update { state -> state.withFeed(FeedTab.Recommend, equalFeed) }
        assertEquals(0, emissions)

        flow.update { state ->
            state.withFeed(FeedTab.Recommend, recommendFeed.copy(loadingMore = true))
        }
        assertEquals(1, emissions)
        job.cancel()
    }

    @Test
    fun `withContinueWatching keeps identity for equal items`() {
        val item = ContinueWatchingItem(bvid = "BV1", title = "视频", upName = "UP", progressFraction = 0.5f)
        val state = initialState().withContinueWatching(listOf(item))

        val same = state.withContinueWatching(listOf(item.copy()))
        assertSame(state, same)

        val changed = state.withContinueWatching(listOf(item.copy(progressFraction = 0.6f)))
        assertNotSame(state, changed)
        assertEquals(0.6f, changed.continueWatching.single().progressFraction)
    }

    @Test
    fun `unloaded tabs share one skeleton state instance`() {
        val first = HomeUiState()
        val second = HomeUiState()

        assertSame(first.feed(FeedTab.Recommend), second.feed(FeedTab.Recommend))
        assertSame(first.feed(FeedTab.Popular), second.feed(FeedTab.Popular))
        assertTrue(first.feed(FeedTab.Recommend).loading)
    }
}
