package app.bilume.feature.profile

import androidx.compose.runtime.Immutable
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.UiMessage

/** 登录后个人中心的三类本地内容。 */
@Immutable
enum class ProfileTab(val label: String) {
    History("历史"),
    Favorites("收藏"),
    WatchLater("稍后再看"),
}

/** 当前账号区域状态；访客页不展示伪造的个人资料。 */
@Immutable
sealed interface ProfileAccount {
    /** 启动恢复登录态或读取账号信息中。 */
    data object Loading : ProfileAccount

    /** 未登录；展示访客账号卡、快捷服务入口与登录入口。 */
    data object Guest : ProfileAccount

    /** 已登录；账号摘要先来自会话，[profile] 由资料接口补齐。 */
    data class LoggedIn(
        val mid: Long,
        val uname: String,
        val avatarUrl: String? = null,
        val profile: UserSummary? = null,
        val isLoadingProfile: Boolean = false,
        val profileError: UiMessage? = null,
    ) : ProfileAccount
}

/**
 * 单个内容列表的分页与刷新状态。
 *
 * [items] 为空且 [isLoading] 为 true 时展示列表骨架；[error] 非空且 [items] 非空时在列表顶部
 * 展示可重试提示并保留已缓存数据。
 */
@Immutable
data class ProfileContentState<T>(
    val items: List<T> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val error: UiMessage? = null,
    val isOffline: Boolean = false,
)

/** 收藏标签页：收藏夹列表与进入文件夹后的条目列表。 */
@Immutable
data class ProfileFavoritesState(
    val folders: ProfileContentState<FavoriteFolder> = ProfileContentState(),
    val selectedFolder: FavoriteFolder? = null,
    val items: ProfileContentState<FavoriteItem> = ProfileContentState(),
)

/** 个人中心整页状态。 */
@Immutable
data class ProfileUiState(
    val account: ProfileAccount = ProfileAccount.Loading,
    val selectedTab: ProfileTab = ProfileTab.History,
    val history: ProfileContentState<HistoryItem> = ProfileContentState(),
    val favorites: ProfileFavoritesState = ProfileFavoritesState(),
    val watchLater: ProfileContentState<WatchLaterItem> = ProfileContentState(),
    val showLogoutDialog: Boolean = false,
    val isLoggingOut: Boolean = false,
    val showClearHistoryDialog: Boolean = false,
    val isClearingHistory: Boolean = false,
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

/** 收藏条目只携带 bvid，由视频详情按第一个分集加载。 */
internal fun FavoriteItem.toVideoTarget(): ProfileVideoTarget = ProfileVideoTarget(
    bvid = bvid,
    cid = null,
    page = 1,
)

/** 稍后再看条目只携带 bvid，由视频详情按第一个分集加载。 */
internal fun WatchLaterItem.toVideoTarget(): ProfileVideoTarget = ProfileVideoTarget(
    bvid = bvid,
    cid = null,
    page = 1,
)

/** 收藏夹内有选中夹时系统返回先回到收藏夹列表。 */
internal fun shouldHandleFavoriteFolderBack(selectedFolder: FavoriteFolder?): Boolean =
    selectedFolder != null

/** 可撤销操作；撤销时由 ViewModel 重新执行对应的服务端与本地写入。 */
sealed interface ProfileUndo {
    data class WatchLater(val item: WatchLaterItem) : ProfileUndo
}

/** 一次性提示；页面只负责展示 snackbar，并在用户点“撤销”时回传 [ProfileUndo]。 */
sealed interface ProfileEffect {
    data class Message(val text: String) : ProfileEffect

    data class UndoableMessage(val text: String, val undo: ProfileUndo) : ProfileEffect
}
