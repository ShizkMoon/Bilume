package app.bilume.feature.search

import androidx.compose.runtime.Immutable
import app.bilume.core.common.AppError
import app.bilume.core.model.SearchType
import app.bilume.core.ui.VideoCardData

/** 搜索页结果 Tab，对应 core:model [SearchType]。 */
enum class SearchTab(val type: SearchType, val label: String) {
    All(SearchType.All, "综合"),
    Video(SearchType.Video, "视频"),
    User(SearchType.User, "用户"),
}

/** 稳定的搜索结果展示模型，避免列表项持有非 @Immutable 的网络模型。 */
@Immutable
sealed interface SearchResultItem {
    val key: String

    @Immutable
    data class Video(
        val card: VideoCardData,
        val keyword: String,
    ) : SearchResultItem {
        override val key: String get() = "video:${card.id}"
    }

    @Immutable
    data class User(
        val mid: Long,
        val name: String,
        val avatarUrl: String,
        val sign: String,
        val fanCount: Int,
        val videoCount: Int,
        val level: Int,
        val keyword: String,
    ) : SearchResultItem {
        override val key: String get() = "user:$mid"
    }
}

/**
 * 搜索页完整状态。
 *
 * [query] 是输入框当前内容；[submittedQuery] 是最近一次提交的关键词。仅当两者去空白后相等时
 * 展示结果，否则展示历史或本地历史建议。
 */
@Immutable
data class SearchUiState(
    val query: String = "",
    val submittedQuery: String = "",
    val history: List<String> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val selectedTab: SearchTab = SearchTab.All,
    val results: List<SearchResultItem> = emptyList(),
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val end: Boolean = false,
    val initialized: Boolean = false,
    val refreshError: AppError? = null,
    val loadMoreError: AppError? = null,
    val showClearHistoryDialog: Boolean = false,
) {
    /** 是否展示搜索结果区。 */
    val showingResults: Boolean
        get() = submittedQuery.isNotEmpty() && query.trim() == submittedQuery

    /** 清空输入或尚未提交时展示搜索历史。 */
    val showHistory: Boolean
        get() = query.isBlank() && !showingResults

    /** 正在输入且未提交时展示建议。 */
    val showSuggestions: Boolean
        get() = query.isNotBlank() && !showingResults

    /** 首屏加载中：有已提交关键词、暂无结果且尚未完成或正在刷新。 */
    val isInitialLoading: Boolean
        get() = showingResults && results.isEmpty() && refreshError == null &&
            (!initialized || isRefreshing)

    /** 首屏失败且没有可保留的旧结果。 */
    val initialError: AppError?
        get() = if (showingResults && results.isEmpty()) refreshError else null

    /** 空结果：已初始化、非刷新、无错误且没有可展示条目。 */
    val isEmpty: Boolean
        get() = showingResults && initialized && !isRefreshing && refreshError == null &&
            results.isEmpty()
}
