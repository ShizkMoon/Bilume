package app.bilume.core.model

enum class SearchType {
    All,
    Video,
    User,
}

/**
 * 搜索一页结果，[items] 可混合视频与用户。
 */
data class SearchResult(
    val keyword: String = "",
    val type: SearchType = SearchType.All,
    val page: Int = 1,
    val totalPages: Int = 0,
    val total: Int = 0,
    val items: List<SearchItem> = emptyList(),
    val end: Boolean = false,
)

sealed interface SearchItem {
    data class Video(
        val video: VideoSummary,
        val highlightTitle: String? = null,
    ) : SearchItem

    data class User(
        val user: UserSummary,
        val fanCount: Int = 0,
        val videoCount: Int = 0,
    ) : SearchItem

    data class Unknown(
        val rawType: String = "",
        val title: String = "",
    ) : SearchItem
}
