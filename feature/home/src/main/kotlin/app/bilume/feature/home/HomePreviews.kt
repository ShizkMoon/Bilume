package app.bilume.feature.home

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import app.bilume.core.common.AppError
import app.bilume.core.data.feed.FeedTab
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.ui.VideoCardData

private val previewVideos = listOf(
    VideoCardData(
        id = "BV1xx411c7mD",
        title = "Kotlin 协程：从取消到结构化并发",
        coverUrl = "",
        upName = "示例 UP 主",
        playCount = 128_400L,
        durationSec = 512L,
    ),
    VideoCardData(
        id = "BV2xx411c7mE",
        title = "Material 3 Expressive 动效与自适应布局实践",
        coverUrl = "",
        upName = "设计系统笔记",
        playCount = 23_400L,
        durationSec = 1_284L,
    ),
    VideoCardData(
        id = "BV3xx411c7mF",
        title = "Android 大屏：五档宽度断点怎么排内容",
        coverUrl = "",
        upName = "大屏开发指南",
        playCount = 9_800L,
        durationSec = 743L,
    ),
    VideoCardData(
        id = "BV4xx411c7mG",
        title = "用 Room 做离线首屏快照",
        coverUrl = "",
        upName = "本地优先",
        playCount = 5_120L,
        durationSec = 318L,
    ),
    VideoCardData(
        id = "BV5xx411c7mH",
        title = "分页状态机：刷新、重试与预取",
        coverUrl = "",
        upName = "工程实践",
        playCount = 41_000L,
        durationSec = 965L,
    ),
    VideoCardData(
        id = "BV6xx411c7mI",
        title = "无障碍语义：TalkBack 与列表",
        coverUrl = "",
        upName = "可用性手记",
        playCount = 3_300L,
        durationSec = 425L,
    ),
)

private val previewContinueWatching = listOf(
    ContinueWatchingItem(
        bvid = "BV1xx411c7mD",
        title = "Kotlin 协程：从取消到结构化并发",
        upName = "示例 UP 主",
        progressFraction = 0.42f,
        coverUrl = "https://i0.hdslb.com/bfs/archive/preview-continue-1.jpg",
        durationMs = 1_800_000L,
        progressMs = 756_000L,
    ),
    ContinueWatchingItem(
        bvid = "BV2xx411c7mE",
        title = "Material 3 Expressive 动效与自适应布局实践",
        upName = "设计系统笔记",
        progressFraction = 0.68f,
        coverUrl = "https://i0.hdslb.com/bfs/archive/preview-continue-2.jpg",
        durationMs = 1_200_000L,
        progressMs = 816_000L,
    ),
    ContinueWatchingItem(
        bvid = "BV3xx411c7mF",
        title = "Android 大屏：五档宽度断点怎么排内容",
        upName = "大屏开发指南",
        progressFraction = 0.15f,
        coverUrl = "",
        durationMs = 900_000L,
        progressMs = 135_000L,
    ),
)

@Composable
private fun PreviewFrame(
    widthClass: BilumeWidthClass,
    state: HomeUiState,
) {
    BilumeTheme(dynamicColor = false) {
        CompositionLocalProvider(LocalBilumeWidthClass provides widthClass) {
            HomeScreenContent(
                state = state,
                snackbarHostState = remember { SnackbarHostState() },
                onVideoClick = {},
                onSearch = {},
                onProfile = {},
                onTabSelected = {},
                onRefresh = {},
                onRetryRefresh = {},
                onRetryLoadMore = {},
                onVisibleItemChanged = { _, _ -> },
            )
        }
    }
}

private fun loadedFeed(
    tab: FeedTab = FeedTab.Recommend,
    items: List<VideoCardData> = previewVideos,
    end: Boolean = false,
    loadingMore: Boolean = false,
    refreshError: AppError? = null,
    loadMoreError: AppError? = null,
): HomeUiState = HomeUiState(
    selectedTab = tab,
    tabs = listOf(FeedTab.Recommend, FeedTab.Popular),
    feeds = mapOf(
        tab to HomeFeedState(
            tab = tab,
            items = items,
            loading = false,
            initialized = true,
            end = end,
            loadingMore = loadingMore,
            refreshError = refreshError,
            loadMoreError = loadMoreError,
        ),
    ),
    continueWatching = previewContinueWatching,
)

@Preview(name = "Home Compact", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun HomeCompactPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = loadedFeed(loadingMore = true),
    )
}

@Preview(name = "Home Compact empty", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun HomeCompactEmptyPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = loadedFeed(items = emptyList(), end = true).copy(continueWatching = emptyList()),
    )
}

@Preview(name = "Home Compact offline", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun HomeCompactOfflinePreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = HomeUiState(
            feeds = mapOf(
                FeedTab.Recommend to HomeFeedState(
                    tab = FeedTab.Recommend,
                    loading = false,
                    initialized = true,
                    refreshError = AppError.NetworkUnavailable,
                ),
            ),
        ),
    )
}

@Preview(name = "Home Compact skeleton", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun HomeCompactSkeletonPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = HomeUiState(
            feeds = mapOf(
                FeedTab.Recommend to HomeFeedState(tab = FeedTab.Recommend, loading = true),
            ),
        ),
    )
}

@Preview(name = "Home Medium", widthDp = 700, heightDp = 900, showBackground = true)
@Composable
private fun HomeMediumPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Medium,
        state = loadedFeed(end = true),
    )
}

@Preview(name = "Home Expanded inline error", widthDp = 1000, heightDp = 900, showBackground = true)
@Composable
private fun HomeExpandedInlineErrorPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Expanded,
        state = loadedFeed(
            refreshError = AppError.Timeout,
            loadMoreError = AppError.Timeout,
        ),
    )
}

@Preview(name = "Home Large", widthDp = 1300, heightDp = 900, showBackground = true)
@Composable
private fun HomeLargePreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Large,
        state = loadedFeed(tab = FeedTab.Popular),
    )
}

@Preview(name = "Home XL", widthDp = 1700, heightDp = 1000, showBackground = true)
@Composable
private fun HomeXlPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.XL,
        state = loadedFeed(),
    )
}

@Preview(name = "Home top bar compact", widthDp = 412, showBackground = true)
@Composable
private fun HomeTopBarCompactPreview() {
    BilumeTheme(dynamicColor = false) {
        HomeTopBar(onSearch = {}, onProfile = {})
    }
}

@Preview(name = "Home top bar wide", widthDp = 1000, showBackground = true)
@Composable
private fun HomeTopBarWidePreview() {
    BilumeTheme(dynamicColor = false) {
        HomeTopBar(onSearch = {}, onProfile = {})
    }
}
