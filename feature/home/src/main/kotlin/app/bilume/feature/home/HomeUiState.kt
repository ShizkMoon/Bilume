package app.bilume.feature.home

import androidx.compose.runtime.Immutable
import app.bilume.core.common.AppError
import app.bilume.core.data.feed.FeedTab
import app.bilume.core.ui.VideoCardData

/** “继续观看”条目：标题、UP 主、观看进度、封面与时长，点击后进入续播。 */
@Immutable
data class ContinueWatchingItem(
    val bvid: String,
    val title: String,
    val upName: String,
    val progressFraction: Float,
    val coverUrl: String = "",
    val durationMs: Long = 0L,
    val progressMs: Long = 0L,
    val cid: Long = 0L,
)

/**
 * 单个 Feed Tab 的列表状态。
 *
 * [items] 优先来自分页器；分页器尚未完成首屏刷新时回退到 Room 快照。
 */
@Immutable
data class HomeFeedState(
    val tab: FeedTab,
    val items: List<VideoCardData> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val end: Boolean = false,
    val initialized: Boolean = false,
    val refreshError: AppError? = null,
    val loadMoreError: AppError? = null,
) {
    /** 空态：刷新成功、没有错误且没有任何可展示条目。 */
    val isEmpty: Boolean
        get() = initialized && !loading && !refreshing && refreshError == null && items.isEmpty()

    /** 整页错误：没有任何可展示条目时的刷新失败。 */
    val fullError: AppError?
        get() = refreshError?.takeIf { items.isEmpty() }

    /** 行内错误：保留旧条目时的刷新失败，在列表顶部提示并可重试。 */
    val inlineError: AppError?
        get() = refreshError?.takeIf { items.isNotEmpty() }
}

/** 首页完整状态：当前 Tab、Tab 顺序、各 Tab 的列表状态与“继续观看”条目。 */
@Immutable
data class HomeUiState(
    val selectedTab: FeedTab = FeedTab.Recommend,
    val tabs: List<FeedTab> = listOf(FeedTab.Recommend, FeedTab.Popular),
    val feeds: Map<FeedTab, HomeFeedState> = emptyMap(),
    val continueWatching: List<ContinueWatchingItem> = emptyList(),
) {
    /** 读取指定 Tab 的列表状态；尚未开始加载的 Tab 返回首屏骨架状态。 */
    fun feed(tab: FeedTab): HomeFeedState = feeds[tab] ?: DefaultFeedStates.getValue(tab)

    /** 仅当该 Tab 的内容确实变化时替换 feeds map；无变化时返回同一实例避免无效发射。 */
    internal fun withFeed(tab: FeedTab, feed: HomeFeedState): HomeUiState {
        val existing = feeds[tab]
        if (existing != null && existing.sameFeedContent(feed)) return this
        return copy(feeds = feeds + (tab to feed))
    }

    /** 仅在“继续观看”列表变化时复制状态；内容相等时返回同一实例。 */
    internal fun withContinueWatching(items: List<ContinueWatchingItem>): HomeUiState =
        if (continueWatching == items) this else copy(continueWatching = items)
}

/** 先比较便宜；条目列表保持同一引用时无需逐项比较。 */
internal fun HomeFeedState.sameFeedContent(other: HomeFeedState): Boolean {
    if (this === other) return true
    if (tab != other.tab ||
        loading != other.loading ||
        refreshing != other.refreshing ||
        loadingMore != other.loadingMore ||
        end != other.end ||
        initialized != other.initialized ||
        refreshError != other.refreshError ||
        loadMoreError != other.loadMoreError
    ) {
        return false
    }
    return items === other.items || items == other.items
}

/** 未加载 Tab 共享的首屏骨架状态，避免每次组合都分配新对象。 */
private val DefaultFeedStates: Map<FeedTab, HomeFeedState> =
    FeedTab.entries.associateWith { tab -> HomeFeedState(tab = tab) }
