package app.bilume.feature.profile

import android.content.ClipData
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumePointerSource
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSkeletonPulseProvider
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.model.UserSummary
import app.bilume.core.designsystem.LocalPointerSource
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.ui.CoinGlyph
import app.bilume.core.ui.LevelBadge
import app.bilume.core.ui.SemanticBadge
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UserAvatar
import kotlinx.coroutines.launch

/**
 * 个人中心（我的）。
 *
 * 页面结构与 Bilby 的「我的」页一致：顶栏标题与刷新、无卡片外框的身份区、关注/硬币/消息/设置
 * 四段快捷胶囊，以及历史记录、稍后再看、收藏夹、离线缓存四个横向旋转木马货架。
 *
 * 现有调用参数保持兼容；新增路由回调全部带默认值，由应用层按需接线。
 *
 * @param viewModel 个人中心状态持有者，由 [ProfileViewModel.factory] 创建。
 * @param onVideoClick 打开视频；历史与离线条目带 cid 与分 P，稍后再看只带 bvid。
 * @param onOpenSettings 设置入口。
 * @param onLogin 游客态点击登录。
 * @param modifier 页面根修饰符。
 * @param onOpenDownloads 离线下载页入口；[onOpenOffline] 的默认值。
 * @param onOpenHistory 历史记录“展示全部”。
 * @param onOpenWatchLater 稍后再看“展示全部”。
 * @param onOpenFavorites 收藏夹列表“展示全部”。
 * @param onOpenFavFolder 点击收藏夹卡，参数为 mediaId。
 * @param onOpenMessages 消息入口。
 * @param onOpenFollowings 关注列表入口。
 * @param onOpenCoinLog 硬币记录入口。
 * @param onOpenUserSpace 点击身份区进入自己的空间。
 * @param onOpenOffline 离线缓存“展示全部”，默认复用 [onOpenDownloads]。
 */
@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    onVideoClick: (bvid: String, cid: Long?, page: Int) -> Unit,
    onOpenSettings: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDownloads: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenWatchLater: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenFavFolder: (mediaId: String) -> Unit = {},
    onOpenMessages: () -> Unit = {},
    onOpenFollowings: () -> Unit = {},
    onOpenCoinLog: () -> Unit = {},
    onOpenUserSpace: (mid: Long) -> Unit = {},
    onOpenOffline: () -> Unit = onOpenDownloads,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val actions = remember(
        viewModel,
        onVideoClick,
        onOpenSettings,
        onLogin,
        onOpenDownloads,
        onOpenHistory,
        onOpenWatchLater,
        onOpenFavorites,
        onOpenFavFolder,
        onOpenMessages,
        onOpenFollowings,
        onOpenCoinLog,
        onOpenUserSpace,
        onOpenOffline,
    ) {
        ProfileActions(
            onVideoClick = onVideoClick,
            onOpenSettings = onOpenSettings,
            onOpenDownloads = onOpenDownloads,
            onLogin = onLogin,
            onOpenHistory = onOpenHistory,
            onOpenWatchLater = onOpenWatchLater,
            onOpenFavorites = onOpenFavorites,
            onOpenFavFolder = onOpenFavFolder,
            onOpenMessages = onOpenMessages,
            onOpenFollowings = onOpenFollowings,
            onOpenCoinLog = onOpenCoinLog,
            onOpenUserSpace = onOpenUserSpace,
            onOpenOffline = onOpenOffline,
            onRefresh = viewModel::onRefresh,
            onRetryProfile = viewModel::onRetryProfile,
            onRetryHistory = viewModel::onRetryHistory,
            onRetryWatchLater = viewModel::onRetryWatchLater,
            onRetryFavoriteFolders = viewModel::onRetryFavoriteFolders,
        )
    }
    ProfileScreenContent(
        state = state,
        snackbarHostState = snackbarHostState,
        actions = actions,
        modifier = modifier,
    )
}

/**
 * 页面级回调集合。
 *
 * 由 [ProfileScreen] 绑定到 ViewModel 与调用方回调；预览和组件测试可直接构造。
 */
@Stable
internal class ProfileActions(
    val onVideoClick: (bvid: String, cid: Long?, page: Int) -> Unit = { _, _, _ -> },
    val onOpenSettings: () -> Unit = {},
    val onOpenDownloads: () -> Unit = {},
    val onLogin: () -> Unit = {},
    val onOpenHistory: () -> Unit = {},
    val onOpenWatchLater: () -> Unit = {},
    val onOpenFavorites: () -> Unit = {},
    val onOpenFavFolder: (mediaId: String) -> Unit = {},
    val onOpenMessages: () -> Unit = {},
    val onOpenFollowings: () -> Unit = {},
    val onOpenCoinLog: () -> Unit = {},
    val onOpenUserSpace: (mid: Long) -> Unit = {},
    val onOpenOffline: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onRetryProfile: () -> Unit = {},
    val onRetryHistory: () -> Unit = {},
    val onRetryWatchLater: () -> Unit = {},
    val onRetryFavoriteFolders: () -> Unit = {},
)

internal fun ProfileActions.segmentHandler(key: AccountSegmentKey): () -> Unit = when (key) {
    AccountSegmentKey.Followings -> onOpenFollowings
    AccountSegmentKey.Coins -> onOpenCoinLog
    AccountSegmentKey.Messages -> onOpenMessages
    AccountSegmentKey.Settings -> onOpenSettings
}

@Composable
internal fun ProfileScreenContent(
    state: ProfileUiState,
    snackbarHostState: SnackbarHostState,
    actions: ProfileActions,
    modifier: Modifier = Modifier,
) {
    val contentWidth = currentBilumeContentWidth
    val widthClass = bilumeContentWidthClass(contentWidth)
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val onCopy: (label: String, text: String) -> Unit = remember(clipboard, scope, snackbarHostState) {
        { label, text ->
            scope.launch {
                val copied = try {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, text)))
                    true
                } catch (_: Exception) {
                    false
                }
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = if (copied) "已复制" else "无法复制",
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }
    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (val account = state.account) {
                ProfileAccount.Loading -> StatusPage(
                    state = StatusPageState.Loading,
                    modifier = Modifier.fillMaxSize(),
                )

                ProfileAccount.Guest -> Column(modifier = Modifier.fillMaxSize()) {
                    ProfileHeader(title = "我的", onRefresh = null)
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        GuestContent(
                            actions = actions,
                            horizontalPadding = widthClass.horizontalPadding,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                is ProfileAccount.LoggedIn -> LoggedInContent(
                    account = account,
                    state = state,
                    widthClass = widthClass,
                    actions = actions,
                    onCopy = onCopy,
                )
            }
            BilumeSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = widthClass.horizontalPadding, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun ProfileHeader(
    title: String,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BilumeSpacing.TouchTarget)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmallEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onRefresh != null) {
            if (refreshing) {
                Box(
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(BilumeSpacing.TouchTarget)
                        .semantics { contentDescription = "正在刷新" },
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        strokeWidth = 2.dp,
                    )
                }
            } else {
                BilumeIconButton(
                    icon = BilumeIcons.Refresh,
                    contentDescription = "刷新",
                    onClick = onRefresh,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
        Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun GuestContent(
    actions: ProfileActions,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.LoginSingleColumnMax)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = BilumeSpacing.SectionGap,
                    bottom = BilumeSpacing.SectionGap,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(
                modifier = Modifier.size(80.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    BilumeIcon(
                        icon = BilumeIcons.AccountCircle,
                        contentDescription = null,
                        size = 40.dp,
                    )
                }
            }
            Text(
                text = "登录后查看我的内容",
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "登录 Bilume 后可查看历史记录、稍后再看、收藏夹与离线缓存。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            BilumeButton(
                text = "登录",
                onClick = actions.onLogin,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = BilumeSpacing.TouchTarget),
                style = BilumeButtonStyle.Primary,
            )
        }
    }
}

@Composable
private fun LoggedInContent(
    account: ProfileAccount.LoggedIn,
    state: ProfileUiState,
    widthClass: BilumeWidthClass,
    actions: ProfileActions,
    onCopy: (label: String, text: String) -> Unit,
) {
    val wide = profileIsWideLayout(widthClass)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        ProfileHeader(
            title = "我的",
            refreshing = profileHeaderRefreshing(state),
            onRefresh = actions.onRefresh,
        )
        AccountCard(
            account = account,
            wide = wide,
            actions = actions,
            onCopy = onCopy,
        )
        Spacer(modifier = Modifier.height(4.dp))
        HistorySection(
            state = state.history,
            wide = wide,
            onVideoClick = { target -> actions.onVideoClick(target.bvid, target.cid, target.page) },
            onOpen = actions.onOpenHistory,
            onRetry = actions.onRetryHistory,
        )
        WatchLaterSection(
            state = state.toView,
            wide = wide,
            onVideoClick = { target -> actions.onVideoClick(target.bvid, target.cid, target.page) },
            onOpen = actions.onOpenWatchLater,
            onRetry = actions.onRetryWatchLater,
        )
        FavoriteFoldersSection(
            state = state.favFolders,
            wide = wide,
            onOpenFolder = actions.onOpenFavFolder,
            onCopyTitle = { title -> onCopy("收藏夹标题", title) },
            onOpen = actions.onOpenFavorites,
            onRetry = actions.onRetryFavoriteFolders,
        )
        OfflineSection(
            items = state.offline,
            usedBytes = state.offlineUsedBytes,
            loading = state.offlineLoading,
            wide = wide,
            onVideoClick = { target -> actions.onVideoClick(target.bvid, target.cid, target.page) },
            onOpen = actions.onOpenOffline,
        )
        Spacer(modifier = Modifier.height(16.dp))
    }
}

/**
 * 身份区与四段胶囊：直接落在页面背景上，不使用整宽卡片外框。
 * 宽屏（>= 840dp）身份在左、胶囊靠右；窄屏上下排列，胶囊按可用宽度切换两行或溢出菜单。
 */
@Composable
private fun AccountCard(
    account: ProfileAccount.LoggedIn,
    wide: Boolean,
    actions: ProfileActions,
    onCopy: (label: String, text: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = account.profile
    val identityBlock: @Composable (Modifier) -> Unit = { blockModifier ->
        Box(modifier = blockModifier) {
            when {
                profile != null -> AccountIdentityRow(
                    mid = account.mid,
                    profile = profile,
                    wide = wide,
                    onOpenSelf = actions.onOpenUserSpace,
                    onCopy = onCopy,
                )

                account.profileError != null -> AccountIdentityError(
                    message = account.profileError.description,
                    onRetry = actions.onRetryProfile,
                )

                else -> AccountIdentitySkeleton()
            }
        }
    }
    if (wide) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            identityBlock(Modifier.weight(1f))
            AccountActions(
                following = profile?.following,
                coins = profile?.coins,
                compact = false,
                fillWidth = false,
                actions = actions,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
    } else {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            identityBlock(Modifier.fillMaxWidth())
            val density = LocalDensity.current
            var actionsWidth by remember { mutableStateOf(0.dp) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .onSizeChanged { with(density) { actionsWidth = it.width.toDp() } },
            ) {
                AccountActions(
                    following = profile?.following,
                    coins = profile?.coins,
                    compact = shouldStackAccountSegments(actionsWidth),
                    fillWidth = true,
                    collapsed = shouldCollapseAccountSegments(actionsWidth),
                    actions = actions,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AccountIdentityRow(
    mid: Long,
    profile: ProfileSummary,
    wide: Boolean,
    onOpenSelf: (Long) -> Unit,
    onCopy: (label: String, text: String) -> Unit,
) {
    val user = profile.user
    val hasBio = user.sign.isNotBlank()
    var menuExpanded by remember { mutableStateOf(false) }
    val identityShape = MaterialTheme.shapes.large
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(identityShape)
                .combinedClickable(
                    role = Role.Button,
                    onClick = { onOpenSelf(mid) },
                    onLongClick = { menuExpanded = true },
                )
                .bilumeFocusBorder(identityShape)
                .semantics { contentDescription = "查看个人空间 ${user.name}" }
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            UserAvatar(
                url = user.avatarUrl,
                name = user.name,
                size = 56.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AccountIdentityTitleRow(
                    mid = mid,
                    user = user,
                    onCopyUid = { onCopy("复制 UID", mid.toString()) },
                )
                if (hasBio) {
                    Text(
                        text = user.sign,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (wide) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            BilumeIcon(
                icon = BilumeIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = 20.dp,
            )
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            shape = MaterialTheme.shapes.large,
        ) {
            DropdownMenuItem(
                text = { Text("复制昵称") },
                leadingIcon = { CopyMenuIcon() },
                onClick = {
                    menuExpanded = false
                    onCopy("复制昵称", user.name)
                },
            )
            DropdownMenuItem(
                text = { Text("复制 UID") },
                leadingIcon = { CopyMenuIcon() },
                onClick = {
                    menuExpanded = false
                    onCopy("复制 UID", mid.toString())
                },
            )
            if (hasBio) {
                DropdownMenuItem(
                    text = { Text("复制签名") },
                    leadingIcon = { CopyMenuIcon() },
                    onClick = {
                        menuExpanded = false
                        onCopy("复制签名", user.sign)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountIdentityTitleRow(
    mid: Long,
    user: UserSummary,
    onCopyUid: () -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = user.name,
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            LevelBadge(level = user.level)
            if (user.isVip) {
                SemanticBadge(
                    text = user.vipLabel?.takeIf { it.isNotBlank() } ?: "大会员",
                )
            }
        }
        AccountUidPill(mid = mid, onCopy = onCopyUid)
    }
}

@Composable
private fun CopyMenuIcon() {
    BilumeIcon(
        icon = BilumeIcons.ContentCopy,
        contentDescription = null,
        size = 20.dp,
    )
}

@Composable
internal fun AccountUidPill(
    mid: Long,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.extraSmall
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = shape,
        modifier = modifier
            .clip(shape)
            .clickable(role = Role.Button, onClick = onCopy)
            .bilumeFocusBorder(shape)
            .semantics { contentDescription = "复制 UID $mid" },
    ) {
        Text(
            text = "UID: $mid",
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun AccountIdentityError(
    message: String,
    onRetry: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(
                text = "重试",
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        }
    }
}

@Composable
private fun AccountIdentitySkeleton() {
    BilumeSkeletonPulseProvider {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            BilumeSkeleton(
                modifier = Modifier.size(56.dp),
                shape = CircleShape,
                showAfterMillis = 0L,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BilumeSkeleton(
                    modifier = Modifier
                        .widthIn(max = 180.dp)
                        .fillMaxWidth(0.45f)
                        .height(20.dp),
                    shape = MaterialTheme.shapes.small,
                    showAfterMillis = 0L,
                )
                BilumeSkeleton(
                    modifier = Modifier
                        .widthIn(max = 260.dp)
                        .fillMaxWidth(0.65f)
                        .height(14.dp),
                    shape = MaterialTheme.shapes.small,
                    showAfterMillis = 0L,
                )
            }
        }
    }
}

@Composable
private fun AccountActions(
    following: Int?,
    coins: Double?,
    compact: Boolean,
    fillWidth: Boolean,
    actions: ProfileActions,
    modifier: Modifier = Modifier,
    collapsed: Boolean = false,
) {
    val segments = remember(following, coins) { accountSegmentModels(following, coins) }
    if (collapsed) {
        AccountActionsOverflow(
            segments = segments,
            actions = actions,
            modifier = modifier,
        )
        return
    }
    Row(
        modifier = modifier.height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(AccountSegmentGap),
    ) {
        segments.forEachIndexed { index, model ->
            AccountSegment(
                model = model,
                compact = compact,
                shape = segmentShape(index, segments.size),
                onClick = actions.segmentHandler(model.key),
                modifier = if (fillWidth) {
                    Modifier.weight(1f).fillMaxHeight()
                } else {
                    Modifier.fillMaxHeight()
                },
            )
        }
    }
}

@Composable
private fun AccountActionsOverflow(
    segments: List<AccountSegmentModel>,
    actions: ProfileActions,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(AccountSegmentOuterCorner)
    val interactionSource = remember { MutableInteractionSource() }
    val pressScale = BilumeMotion.pressScaleLayer(
        interactionSource = interactionSource,
        pressedScale = 0.985f,
    )
    Box(modifier = modifier, contentAlignment = Alignment.CenterEnd) {
        Box(
            modifier = Modifier
                .heightIn(min = AccountSegmentMinHeight)
                .then(pressScale)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClick = { expanded = true },
                )
                .bilumeFocusBorder(shape)
                .semantics { contentDescription = "更多操作" }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            BilumeIcon(
                icon = BilumeIcons.MoreHoriz,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = AccountSegmentIconSize,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = MaterialTheme.shapes.large,
        ) {
            segments.forEach { model ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (model.value != null) {
                                "${model.label}$MetaSeparator${model.value}"
                            } else {
                                model.label
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    onClick = {
                        expanded = false
                        actions.segmentHandler(model.key)()
                    },
                )
            }
        }
    }
}

@Composable
private fun AccountSegment(
    model: AccountSegmentModel,
    compact: Boolean,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressScale = BilumeMotion.pressScaleLayer(
        interactionSource = interactionSource,
        pressedScale = 0.985f,
    )
    val hovered by interactionSource.collectIsHoveredAsState()
    val hoverActive = hovered && LocalPointerSource.current == BilumePointerSource.Mouse
    val containerColor by animateColorAsState(
        targetValue = if (hoverActive) colorScheme.surfaceContainerHigh else colorScheme.surfaceContainer,
        animationSpec = if (rememberReduceMotion()) snap() else tween(150),
        label = "AccountSegmentHoverColor",
    )
    val segmentModifier = modifier
        .heightIn(min = AccountSegmentMinHeight)
        .then(pressScale)
        .clip(shape)
        .background(containerColor)
        .hoverable(interactionSource = interactionSource)
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = Role.Button,
            onClick = onClick,
        )
        .bilumeFocusBorder(shape)
        .semantics { contentDescription = model.contentDescription }
    if (compact) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            modifier = segmentModifier.padding(horizontal = 4.dp, vertical = 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SegmentIcon(model.key, colorScheme.onSurfaceVariant, colorScheme.surfaceContainer)
                model.value?.let { value ->
                    Text(
                        text = value,
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            }
            Text(
                text = model.label,
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    } else {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = segmentModifier.padding(horizontal = 12.dp),
        ) {
            SegmentIcon(model.key, colorScheme.onSurfaceVariant, colorScheme.surfaceContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                model.value?.let { value ->
                    Text(
                        text = value,
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier
                            .alignByBaseline()
                            .clearAndSetSemantics {},
                    )
                }
                Text(
                    text = model.label,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .alignByBaseline()
                        .clearAndSetSemantics {},
                )
            }
        }
    }
}

@Composable
private fun SegmentIcon(
    key: AccountSegmentKey,
    tint: Color,
    cutout: Color,
) {
    when (key) {
        AccountSegmentKey.Followings -> BilumeIcon(
            icon = BilumeIcons.PeopleAlt,
            contentDescription = null,
            tint = tint,
            size = AccountSegmentIconSize,
        )

        AccountSegmentKey.Coins -> CoinGlyph(
            tint = tint,
            filled = false,
            cutout = cutout,
            size = AccountSegmentCoinSize,
        )

        AccountSegmentKey.Messages -> BilumeIcon(
            icon = BilumeIcons.Mail,
            contentDescription = null,
            tint = tint,
            size = AccountSegmentIconSize,
        )

        AccountSegmentKey.Settings -> BilumeIcon(
            icon = BilumeIcons.Settings,
            contentDescription = null,
            tint = tint,
            size = AccountSegmentIconSize,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun segmentShape(index: Int, count: Int): Shape = when (index) {
    0 -> ButtonGroupDefaults.connectedLeadingButtonShape
    count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShape
    else -> ButtonGroupDefaults.connectedMiddleButtonShapes().shape
}
