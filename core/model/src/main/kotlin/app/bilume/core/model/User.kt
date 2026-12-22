package app.bilume.core.model

/**
 * 通用用户摘要，用于 UP 主、评论作者、私信对方等场景。
 */
data class UserSummary(
    val mid: Long = 0L,
    val name: String = "",
    val avatarUrl: String = "",
    val level: Int = 0,
    val isVip: Boolean = false,
    val vipLabel: String? = null,
    val sign: String = "",
)
