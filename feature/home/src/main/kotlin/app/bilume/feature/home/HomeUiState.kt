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
    fun feed(tab: FeedTab): HomeFeedState = feeds[tab] ?: HomeFeedState(tab = tab)
}

/** 一次性提示：刷新失败时以 snackbar 展示，并携带重试目标 Tab。 */
@Immutable
data class HomeMessage(
    val error: AppError,
    val retryTab: FeedTab,
)
