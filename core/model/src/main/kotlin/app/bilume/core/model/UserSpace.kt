package app.bilume.core.model

/**
 * 用户空间资料与投稿摘要。
 */
data class UserSpace(
    val user: UserSummary = UserSummary(),
    val bannerUrl: String = "",
    val followerCount: Int = 0,
    val followingCount: Int = 0,
    val videoCount: Int = 0,
    val isFollowing: Boolean = false,
    val videos: List<VideoSummary> = emptyList(),
)
