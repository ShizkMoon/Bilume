package app.bilume.feature.profile

import androidx.compose.runtime.Immutable
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.UiMessage

/** 货架最多展示的条目数；与 Bilby 的 `ShelfMaxCount` 一致。 */
internal const val SHELF_MAX_COUNT = 10

/**
 * 身份区所需账号资料。
 *
 * [following] 与 [coins] 为空时快捷胶囊只展示图标与标签，不显示占位数字。
 */
@Immutable
data class ProfileSummary(
    val user: UserSummary,
    val following: Int? = null,
    val coins: Double? = null,
)

/**
 * 单个货架概览状态。
 *
 * [loading] 为 true 且 [items] 为空时展示骨架；[error] 非空时展示行内错误与重试，即使已有旧
 * [items] 也以错误态为准；[items] 为空时展示空态文案。
 */
@Immutable
data class ProfilePreviewState<T>(
    val loading: Boolean = true,
    val error: UiMessage? = null,
    val items: List<T> = emptyList(),
)

/** 当前账号区域状态；访客不展示伪造的个人资料。 */
@Immutable
sealed interface ProfileAccount {
    data object Loading : ProfileAccount
    data object Guest : ProfileAccount
    data class LoggedIn(
        val mid: Long,
        val uname: String,
        val avatarUrl: String? = null,
        val profile: ProfileSummary? = null,
        val isLoadingProfile: Boolean = false,
        val profileError: UiMessage? = null,
    ) : ProfileAccount
}

/**
 * 收藏夹货架条目。
 *
 * core:model 的 [app.bilume.core.model.FavoriteFolder] 暂无封面与公开性字段，仓库映射时使用
 * 空封面（展示文件夹图标）与公开默认值。
 */
@Immutable
data class ProfileFavoriteFolder(
    val mediaId: String,
    val title: String,
    val count: Int = 0,
    val coverUrl: String = "",
    val isPublic: Boolean = true,
)

/** 离线货架条目：一行是一个已完成的缓存分 P。 */
@Immutable
data class ProfileOfflineItem(
    val id: String,
    val bvid: String,
    val cid: Long,
    val page: Int,
    val title: String,
    val coverUrl: String,
    val upName: String,
    val pageTitle: String,
    val durationMs: Long,
    val downloadedBytes: Long,
    val createdAtMs: Long,
)

/** 个人中心整页状态。 */
@Immutable
data class ProfileUiState(
    val account: ProfileAccount = ProfileAccount.Loading,
    val history: ProfilePreviewState<HistoryItem> = ProfilePreviewState(),
    val toView: ProfilePreviewState<WatchLaterItem> = ProfilePreviewState(),
    val favFolders: ProfilePreviewState<ProfileFavoriteFolder> = ProfilePreviewState(),
    val offline: List<ProfileOfflineItem> = emptyList(),
    val offlineUsedBytes: Long = 0L,
    val offlineLoading: Boolean = false,
)

/** 列表条目打开视频页所需的目标信息。 */
@Immutable
data class ProfileVideoTarget(
    val bvid: String,
    val cid: Long?,
    val page: Int,
)

/** 历史条目保留播放分集 cid，多 P 视频可从对应分集续播。 */
internal fun HistoryItem.toVideoTarget(): ProfileVideoTarget = ProfileVideoTarget(
    bvid = bvid,
    cid = cid.takeIf { it > 0L },
    page = 1,
)

/** 稍后再看条目只携带 bvid，由视频详情按第一个分集加载。 */
internal fun WatchLaterItem.toVideoTarget(): ProfileVideoTarget = ProfileVideoTarget(
    bvid = bvid,
    cid = null,
    page = 1,
)

/** 离线条目携带 bvid、cid 与分 P 序号，直接打开对应分集。 */
internal fun ProfileOfflineItem.toVideoTarget(): ProfileVideoTarget = ProfileVideoTarget(
    bvid = bvid,
    cid = cid.takeIf { it > 0L },
    page = page.coerceAtLeast(1),
)
