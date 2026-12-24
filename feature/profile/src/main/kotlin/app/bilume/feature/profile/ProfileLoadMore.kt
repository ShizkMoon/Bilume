package app.bilume.feature.profile

/** 距离列表末尾多少项以内视作接近末尾，可触发自动加载下一页。 */
internal const val PROFILE_LOAD_MORE_THRESHOLD: Int = 3

/** 某次布局快照下与“加载更多”相关的输入。 */
internal data class LoadMoreLayout(
    val totalItems: Int,
    val lastVisibleIndex: Int,
    val hasMore: Boolean,
    val isLoadingMore: Boolean,
    val isRefreshing: Boolean = false,
)

/** 列表空或尚未布局时不算接近末尾。 */
internal fun isNearListEnd(
    totalItems: Int,
    lastVisibleIndex: Int,
    threshold: Int = PROFILE_LOAD_MORE_THRESHOLD,
): Boolean {
    if (totalItems <= 0 || lastVisibleIndex < 0) return false
    return totalItems - 1 - lastVisibleIndex <= threshold
}

/** 单次判断是否允许发起加载更多：无更多、加载中、刷新中或未接近末尾都拒绝。 */
internal fun shouldTriggerLoadMore(
    hasMore: Boolean,
    isLoadingMore: Boolean,
    isRefreshing: Boolean = false,
    totalItems: Int,
    lastVisibleIndex: Int,
    threshold: Int = PROFILE_LOAD_MORE_THRESHOLD,
): Boolean {
    if (!hasMore || isLoadingMore || isRefreshing) return false
    return isNearListEnd(totalItems, lastVisibleIndex, threshold)
}

/**
 * 接近末尾的一次性闸门：每次靠近末尾最多触发一次加载，离开末尾后重新武装。
 *
 * 这样新一页追加后即使仍处于末尾阈值内，也不会连续自动拉完所有页；用户继续滚动或点击
 * “加载更多”按钮才会发起下一次请求。
 */
internal class LoadMoreGate(
    private val threshold: Int = PROFILE_LOAD_MORE_THRESHOLD,
) {
    private var armed: Boolean = true

    fun update(layout: LoadMoreLayout): Boolean {
        val nearEnd = isNearListEnd(layout.totalItems, layout.lastVisibleIndex, threshold)
        if (!nearEnd) {
            armed = true
            return false
        }
        if (!armed) return false
        armed = false
        return shouldTriggerLoadMore(
            hasMore = layout.hasMore,
            isLoadingMore = layout.isLoadingMore,
            isRefreshing = layout.isRefreshing,
            totalItems = layout.totalItems,
            lastVisibleIndex = layout.lastVisibleIndex,
            threshold = threshold,
        )
    }
}
