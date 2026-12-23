package app.bilume.feature.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.tooling.preview.Preview
import app.bilume.core.common.AppError
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.ui.VideoCardData

private val previewVideo = VideoCardData(
    id = "BV1xx411c7mD",
    title = "Kotlin 协程：从取消到结构化并发",
    coverUrl = "",
    upName = "示例 UP 主",
    playCount = 128_400L,
    durationSec = 512L,
)

private val previewResults = listOf(
    SearchResultItem.Video(card = previewVideo, keyword = "kotlin"),
    SearchResultItem.Video(
        card = previewVideo.copy(
            id = "BV2xx411c7mE",
            title = "Kotlin 多平台工程结构实践",
            durationSec = 1284L,
        ),
        keyword = "kotlin",
    ),
    SearchResultItem.User(
        mid = 1001L,
        name = "Kotlin 开发者",
        avatarUrl = "",
        sign = "记录 Kotlin 与 Android 的日常",
        fanCount = 23_400,
        videoCount = 128,
        level = 5,
        keyword = "kotlin",
    ),
)

@Composable
private fun PreviewFrame(
    widthClass: BilumeWidthClass,
    state: SearchUiState,
) {
    BilumeTheme(dynamicColor = false) {
        CompositionLocalProvider(LocalBilumeWidthClass provides widthClass) {
            SearchScreenContent(
                state = state,
                focusRequester = remember { FocusRequester() },
                onBack = {},
                onBrowseHome = {},
                onQueryChange = {},
                onSearch = {},
                onClearQuery = {},
                onHistoryClick = {},
                onDeleteHistory = {},
                onRequestClearHistory = {},
                onDismissClearHistory = {},
                onConfirmClearHistory = {},
                onTabSelected = {},
                onListScrolled = {},
                onRetry = {},
                onRetryLoadMore = {},
                onVideoClick = {},
                onUserClick = {},
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 720, name = "Search history compact")
@Composable
private fun SearchHistoryCompactPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = SearchUiState(
            history = listOf("kotlin 协程", "Material 3 Expressive", "Compose 自适应布局"),
        ),
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 720, name = "Search suggestions compact")
@Composable
private fun SearchSuggestionsCompactPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = SearchUiState(
            query = "kotlin",
            history = listOf("kotlin 协程", "Kotlin 多平台", "Compose"),
            suggestions = listOf("kotlin 协程", "Kotlin 多平台"),
        ),
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 720, name = "Search results compact")
@Composable
private fun SearchResultsCompactPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = SearchUiState(
            query = "kotlin",
            submittedQuery = "kotlin",
            results = previewResults,
            initialized = true,
            end = true,
        ),
    )
}

@Preview(showBackground = true, widthDp = 700, heightDp = 900, name = "Search results medium")
@Composable
private fun SearchResultsMediumPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Medium,
        state = SearchUiState(
            query = "kotlin",
            submittedQuery = "kotlin",
            results = previewResults,
            initialized = true,
            isLoadingMore = true,
        ),
    )
}

@Preview(showBackground = true, widthDp = 1000, heightDp = 900, name = "Search results expanded")
@Composable
private fun SearchResultsExpandedPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Expanded,
        state = SearchUiState(
            query = "kotlin",
            submittedQuery = "kotlin",
            results = previewResults,
            initialized = true,
            end = true,
        ),
    )
}

@Preview(showBackground = true, widthDp = 700, heightDp = 900, name = "Search users medium")
@Composable
private fun SearchUsersMediumPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Medium,
        state = SearchUiState(
            query = "kotlin",
            submittedQuery = "kotlin",
            selectedTab = SearchTab.User,
            results = listOf(
                SearchResultItem.User(
                    mid = 1001L,
                    name = "Kotlin 开发者",
                    avatarUrl = "",
                    sign = "记录 Kotlin 与 Android 的日常",
                    fanCount = 23_400,
                    videoCount = 128,
                    level = 5,
                    keyword = "kotlin",
                ),
            ),
            initialized = true,
            end = true,
        ),
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 720, name = "Search empty")
@Composable
private fun SearchEmptyPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = SearchUiState(
            query = "没有结果的关键词",
            submittedQuery = "没有结果的关键词",
            initialized = true,
        ),
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 720, name = "Search error")
@Composable
private fun SearchErrorPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = SearchUiState(
            query = "kotlin",
            submittedQuery = "kotlin",
            initialized = true,
            refreshError = AppError.NetworkUnavailable,
        ),
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 720, name = "Search loading")
@Composable
private fun SearchLoadingPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = SearchUiState(
            query = "kotlin",
            submittedQuery = "kotlin",
            isRefreshing = true,
        ),
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 720, name = "Clear history dialog")
@Composable
private fun ClearHistoryDialogPreview() {
    PreviewFrame(
        widthClass = BilumeWidthClass.Compact,
        state = SearchUiState(
            history = listOf("kotlin 协程", "Compose"),
            showClearHistoryDialog = true,
        ),
    )
}
