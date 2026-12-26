@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.bilume.feature.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.designsystem.bilumeTwoPaneFits
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.LevelBadge
import app.bilume.core.ui.RichText
import app.bilume.core.ui.SemanticBadge
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UserAvatar
import app.bilume.core.ui.UiMessage

/**
 * 个人中心页面入口。
 *
 * 未登录时展示账号卡、快捷服务入口与登录入口；已登录后按宽度等级切换单列（顶部个人头 + 页内 Tab）或
 * 两栏（左侧个人头、导航、设置与退出，右侧内容）。视频播放、设置页与登录页的跳转由调用方
 * 通过回调完成，本模块不依赖 app 导航图。
 *
 * @param viewModel 个人中心状态持有者，通常由 [ProfileViewModel.factory] 创建。
 * @param onVideoClick 点击历史、收藏条目或稍后再看条目时回调 bvid、分集 cid 与页码。
 * @param onOpenSettings 点击设置入口时回调。
 * @param onLogin 访客页点击登录时回调。
 */
@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    onVideoClick: (bvid: String, cid: Long?, page: Int) -> Unit,
    onOpenSettings: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDownloads: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val actions = remember(viewModel, onVideoClick, onOpenSettings, onLogin, onOpenDownloads) {
        ProfileActions(
            onVideoClick = onVideoClick,
            onOpenSettings = onOpenSettings,
            onOpenDownloads = onOpenDownloads,
            onLogin = onLogin,
            onGuestTabClick = { tab ->
                viewModel.onGuestTabRequest(tab)
                onLogin()
            },
            onRefresh = viewModel::onRefresh,
            onRetry = viewModel::onRetry,
            onTabSelected = viewModel::onTabSelected,
            onRetryProfile = viewModel::onRetryProfile,
            onLoadMoreHistory = viewModel::onLoadMoreHistory,
            onHistoryDelete = viewModel::onHistoryDelete,
            onRequestClearHistory = viewModel::onRequestClearHistory,
            onFolderClick = viewModel::onFolderClick,
            onFolderBack = viewModel::onFolderBack,
            onLoadMoreFavoriteItems = viewModel::onLoadMoreFavoriteItems,
            onFavoriteUnfavorite = viewModel::onFavoriteUnfavorite,
            onWatchLaterRemove = viewModel::onWatchLaterRemove,
            onLogoutClick = viewModel::onLogoutClick,
            onLogoutDismiss = viewModel::onLogoutDismiss,
            onLogoutConfirm = viewModel::onLogoutConfirm,
            onClearHistoryDismiss = viewModel::onDismissClearHistoryDialog,
            onConfirmClearHistory = viewModel::onConfirmClearHistory,
        )
    }
    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ProfileEffect.Message -> snackbarHostState.showSnackbar(effect.text)
                is ProfileEffect.UndoableMessage -> {
                    val result = snackbarHostState.showSnackbar(
                        message = effect.text,
                        actionLabel = "撤销",
                        withDismissAction = false,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.onUndo(effect.undo)
                    }
                }
            }
        }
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
    val onGuestTabClick: (ProfileTab) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onTabSelected: (ProfileTab) -> Unit = {},
    val onRetryProfile: () -> Unit = {},
    val onLoadMoreHistory: () -> Unit = {},
    val onHistoryDelete: (HistoryItem) -> Unit = {},
    val onRequestClearHistory: () -> Unit = {},
    val onFolderClick: (FavoriteFolder) -> Unit = {},
    val onFolderBack: () -> Unit = {},
    val onLoadMoreFavoriteItems: () -> Unit = {},
    val onFavoriteUnfavorite: (FavoriteItem) -> Unit = {},
    val onWatchLaterRemove: (WatchLaterItem) -> Unit = {},
    val onLogoutClick: () -> Unit = {},
    val onLogoutDismiss: () -> Unit = {},
    val onLogoutConfirm: () -> Unit = {},
    val onClearHistoryDismiss: () -> Unit = {},
    val onConfirmClearHistory: () -> Unit = {},
)

@Composable
internal fun ProfileScreenContent(
    state: ProfileUiState,
    snackbarHostState: SnackbarHostState,
    actions: ProfileActions,
    modifier: Modifier = Modifier,
) {
    val contentWidth = currentBilumeContentWidth
    val widthClass = bilumeContentWidthClass(contentWidth)
    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (val account = state.account) {
                ProfileAccount.Loading -> StatusPage(
                    state = StatusPageState.Loading,
                    modifier = Modifier.fillMaxSize(),
                )

                ProfileAccount.Guest -> Column(modifier = Modifier.fillMaxSize()) {
                    ProfileTopAppBar(
                        isLoggedIn = false,
                        showActions = true,
                        actions = actions,
                    )
                    GuestContent(
                        actions = actions,
                        horizontalPadding = widthClass.horizontalPadding,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                is ProfileAccount.LoggedIn -> LoggedInScaffold(
                    account = account,
                    state = state,
                    contentWidth = contentWidth,
                    widthClass = widthClass,
                    actions = actions,
                )
            }
            BilumeSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = widthClass.horizontalPadding, vertical = BilumeSpacing.ListItemGap),
            )
            if (state.showLogoutDialog) {
                LogoutConfirmDialog(state = state, actions = actions)
            }
            if (state.showClearHistoryDialog) {
                ClearHistoryConfirmDialog(state = state, actions = actions)
            }
        }
    }
}

@Composable
private fun ProfileTopAppBar(
    isLoggedIn: Boolean,
    showActions: Boolean,
    actions: ProfileActions,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    BilumeTopAppBar(
        title = "我的",
        actions = {
            if (showActions) {
                BilumeIconButton(
                    icon = BilumeIcons.Download,
                    contentDescription = "离线下载",
                    onClick = actions.onOpenDownloads,
                )
                BilumeIconButton(
                    icon = BilumeIcons.Settings,
                    contentDescription = "设置",
                    onClick = actions.onOpenSettings,
                )
                if (isLoggedIn) {
                    Box {
                        BilumeIconButton(
                            icon = BilumeIcons.MoreVert,
                            contentDescription = "更多操作",
                            onClick = { menuExpanded = true },
                        )
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            modifier = Modifier.widthIn(min = 160.dp),
                            shape = MaterialTheme.shapes.large,
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "退出登录",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    actions.onLogoutClick()
                                },
                                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                            )
                        }
                    }
                }
            }
        },
    )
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
                .widthIn(max = BilumeWidthTokens.GuestColumnMax)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = BilumeSpacing.CompactGap,
                    bottom = BilumeSpacing.SectionGap,
                ),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.SectionGap),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                GuestAccountCard(
                    onLogin = actions.onLogin,
                    modifier = Modifier
                        .widthIn(max = BilumeWidthTokens.GuestAccountCardMax)
                        .fillMaxWidth(),
                )
            }
            GuestServices(
                onGuestTabClick = actions.onGuestTabClick,
                onOpenDownloads = actions.onOpenDownloads,
            )
            Text(
                text = "登录会话加密保存在本机；Bilume 不集成分析或广告 SDK。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = BilumeSpacing.FineGap),
            )
        }
    }
}

@Composable
private fun GuestAccountCard(
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val loginFocus = remember { FocusRequester() }
    BilumeCard(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.largeIncreased,
        contentPadding = PaddingValues(BilumeSpacing.CardPadding),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CardPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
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
                        size = 36.dp,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(BilumeSpacing.FineGap),
            ) {
                Text(
                    text = "登录 Bilume",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "同步观看历史、收藏与稍后再看",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(BilumeSpacing.CardPadding))
        BilumeButton(
            text = "登录",
            onClick = onLogin,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BilumeSpacing.TouchTarget)
                .bilumeInitialFocus(loginFocus),
            style = BilumeButtonStyle.Primary,
        )
    }
}

@Composable
private fun GuestServices(
    onGuestTabClick: (ProfileTab) -> Unit,
    onOpenDownloads: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
        Text(
            text = "我的服务",
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = BilumeSpacing.FineGap),
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.largeIncreased,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            GuestServiceRow(
                label = "离线下载",
                icon = BilumeIcons.Download,
                onClick = onOpenDownloads,
            )
            GuestServiceRow(
                label = "观看历史",
                icon = BilumeIcons.History,
                onClick = { onGuestTabClick(ProfileTab.History) },
            )
            GuestServiceRow(
                label = "我的收藏",
                icon = BilumeIcons.Favorite,
                onClick = { onGuestTabClick(ProfileTab.Favorites) },
            )
            GuestServiceRow(
                label = "稍后再看",
                icon = BilumeIcons.Bookmark,
                onClick = { onGuestTabClick(ProfileTab.WatchLater) },
            )
        }
    }
}

@Composable
private fun GuestServiceRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BilumeSpacing.TouchTarget)
            .clip(MaterialTheme.shapes.large)
            .bilumeFocusBorder(MaterialTheme.shapes.large)
            .clickable(onClick = onClick),
        leadingContent = {
            BilumeIcon(
                icon = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        headlineContent = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        trailingContent = {
            BilumeIcon(
                icon = BilumeIcons.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

/**
 * 个人中心双栏条件：按内容宽度判断，右侧内容至少保留 360dp。
 *
 * [profileTwoPaneFits] 使用内容宽度和左右水平内边距计算可用栏宽，供布局与单测复用。
 */
internal fun profileTwoPaneFits(contentWidth: Dp, horizontalPadding: Dp): Boolean {
    val available = (contentWidth.coerceAtMost(BilumeWidthTokens.ProfileTwoPaneMax) - horizontalPadding * 2)
        .coerceAtLeast(0.dp)
    return bilumeTwoPaneFits(
        contentWidth = available,
        primaryPaneWidth = BilumeWidthTokens.ProfileSidebarWidth,
        secondaryPaneMinWidth = BilumeWidthTokens.ProfileSecondaryPaneMin,
        gap = BilumeSpacing.SectionGap,
    )
}

@Composable
private fun LoggedInScaffold(
    account: ProfileAccount.LoggedIn,
    state: ProfileUiState,
    contentWidth: Dp,
    widthClass: BilumeWidthClass,
    actions: ProfileActions,
) {
    val twoPane = profileTwoPaneFits(contentWidth, widthClass.horizontalPadding)
    Column(modifier = Modifier.fillMaxSize()) {
        ProfileTopAppBar(
            isLoggedIn = true,
            showActions = !twoPane,
            actions = actions,
        )
        if (twoPane) {
            ExpandedLoggedInContent(
                account = account,
                state = state,
                widthClass = widthClass,
                actions = actions,
            )
        } else {
            CompactLoggedInContent(
                account = account,
                state = state,
                widthClass = widthClass,
                actions = actions,
            )
        }
    }
}

@Composable
private fun CompactLoggedInContent(
    account: ProfileAccount.LoggedIn,
    state: ProfileUiState,
    widthClass: BilumeWidthClass,
    actions: ProfileActions,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.Reading)
                .fillMaxSize(),
        ) {
            ProfileIdentity(
                account = account,
                onRetryProfile = actions.onRetryProfile,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = widthClass.horizontalPadding, vertical = BilumeSpacing.ListItemGap),
                avatarSize = 64.dp,
            )
            ProfileTabs(
                selectedTab = state.selectedTab,
                onTabSelected = actions.onTabSelected,
            )
            ProfileTabContent(
                state = state,
                horizontalPadding = widthClass.horizontalPadding,
                actions = actions,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
    }
}

@Composable
private fun ExpandedLoggedInContent(
    account: ProfileAccount.LoggedIn,
    state: ProfileUiState,
    widthClass: BilumeWidthClass,
    actions: ProfileActions,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.ProfileTwoPaneMax)
                .fillMaxSize()
                .padding(horizontal = widthClass.horizontalPadding),
        ) {
            Column(
                modifier = Modifier
                    .width(BilumeWidthTokens.ProfileSidebarWidth)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(top = BilumeSpacing.CardPadding, bottom = BilumeSpacing.CardPadding),
                verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CardPadding),
            ) {
                ProfileIdentity(
                    account = account,
                    onRetryProfile = actions.onRetryProfile,
                    modifier = Modifier.fillMaxWidth(),
                    avatarSize = 72.dp,
                )
                ProfileSidebarNav(
                    selectedTab = state.selectedTab,
                    onTabSelected = actions.onTabSelected,
                )
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    ListItem(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = BilumeSpacing.TouchTarget)
                            .clip(MaterialTheme.shapes.large)
                            .bilumeFocusBorder(MaterialTheme.shapes.large)
                            .clickable(onClick = actions.onOpenDownloads),
                        leadingContent = {
                            BilumeIcon(
                                icon = BilumeIcons.Download,
                                contentDescription = null,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = "离线下载",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                    )
                    ListItem(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = BilumeSpacing.TouchTarget)
                            .clip(MaterialTheme.shapes.large)
                            .bilumeFocusBorder(MaterialTheme.shapes.large)
                            .clickable(onClick = actions.onOpenSettings),
                        leadingContent = {
                            BilumeIcon(
                                icon = BilumeIcons.Settings,
                                contentDescription = null,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = "设置",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                    )
                    ListItem(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = BilumeSpacing.TouchTarget)
                            .clip(MaterialTheme.shapes.large)
                            .bilumeFocusBorder(MaterialTheme.shapes.large)
                            .clickable(onClick = actions.onLogoutClick),
                        colors = ListItemDefaults.colors(
                            headlineColor = MaterialTheme.colorScheme.error,
                        ),
                        headlineContent = {
                            Text(
                                text = "退出登录",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.width(BilumeSpacing.SectionGap))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.TopStart,
            ) {
                ProfileTabContent(
                    state = state,
                    horizontalPadding = 0.dp,
                    actions = actions,
                    modifier = Modifier
                        .widthIn(max = BilumeWidthTokens.ProfileSecondaryMax)
                        .fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun ProfileTabs(
    selectedTab: ProfileTab,
    onTabSelected: (ProfileTab) -> Unit,
) {
    val firstTabFocus = remember { FocusRequester() }
    PrimaryTabRow(
        selectedTabIndex = selectedTab.ordinal,
        modifier = Modifier.fillMaxWidth(),
    ) {
        ProfileTab.entries.forEach { tab ->
            val selected = selectedTab == tab
            Tab(
                selected = selected,
                onClick = { onTabSelected(tab) },
                modifier = Modifier
                    .heightIn(min = BilumeSpacing.TouchTarget)
                    .then(
                        if (tab == ProfileTab.entries.first()) {
                            Modifier.bilumeInitialFocus(firstTabFocus)
                        } else {
                            Modifier
                        },
                    ),
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = {
                    Text(
                        text = tab.label,
                        style = if (selected) {
                            MaterialTheme.typography.titleSmallEmphasized
                        } else {
                            MaterialTheme.typography.titleSmall
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun ProfileSidebarNav(
    selectedTab: ProfileTab,
    onTabSelected: (ProfileTab) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        ProfileTab.entries.forEachIndexed { index, tab ->
            val selected = selectedTab == tab
            SegmentedListItem(
                selected = selected,
                onClick = { onTabSelected(tab) },
                shapes = ListItemDefaults.segmentedShapes(
                    index = index,
                    count = ProfileTab.entries.size,
                ),
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                leadingContent = {
                    BilumeIcon(
                        icon = tab.icon(),
                        contentDescription = null,
                    )
                },
                content = {
                    Text(
                        text = tab.label,
                        style = if (selected) {
                            MaterialTheme.typography.titleSmallEmphasized
                        } else {
                            MaterialTheme.typography.titleSmall
                        },
                    )
                },
            )
        }
    }
}

private fun ProfileTab.icon(): ImageVector = when (this) {
    ProfileTab.History -> BilumeIcons.History
    ProfileTab.Favorites -> BilumeIcons.FavoriteBorder
    ProfileTab.WatchLater -> BilumeIcons.Bookmark
}

@Composable
private fun ProfileIdentity(
    account: ProfileAccount.LoggedIn,
    onRetryProfile: () -> Unit,
    modifier: Modifier = Modifier,
    avatarSize: Dp = 64.dp,
) {
    val profile = account.profile
    val name = profile?.name?.takeIf { it.isNotBlank() } ?: account.uname
    val avatarUrl = profile?.avatarUrl?.takeIf { it.isNotBlank() } ?: account.avatarUrl
    val mid = profile?.mid?.takeIf { it > 0L } ?: account.mid
    val nameLines = adaptiveMaxLines(normal = 2)
    val signLines = adaptiveMaxLines(normal = 3)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CardPadding),
        ) {
            UserAvatar(
                url = avatarUrl,
                name = name,
                size = avatarSize,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(BilumeSpacing.FineGap),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = nameLines,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                ) {
                    if (profile != null) {
                        LevelBadge(level = profile.level)
                    }
                    val vipLabel = profile?.vipLabel?.takeIf { it.isNotBlank() }
                        ?: if (profile?.isVip == true) "大会员" else null
                    if (vipLabel != null) {
                        SemanticBadge(
                            text = vipLabel,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Text(
                    text = "UID $mid",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        when {
            profile != null -> {
                val sign = profile.sign.ifBlank { "暂无签名" }
                RichText(
                    text = sign,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = signLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            account.profileError != null -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${account.profileError.title}，${account.profileError.description}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = adaptiveMaxLines(normal = 2),
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = onRetryProfile,
                        modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                    ) {
                        Text(
                            text = "重试",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            account.isLoadingProfile -> {
                BilumeSkeleton(
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .height(14.dp),
                )
            }

            else -> Unit
        }
    }
}

@Composable
private fun LogoutConfirmDialog(
    state: ProfileUiState,
    actions: ProfileActions,
) {
    AlertDialog(
        onDismissRequest = {
            if (!state.isLoggingOut) {
                actions.onLogoutDismiss()
            }
        },
        title = {
            Text(
                text = "退出登录",
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
        },
        text = {
            Text(
                text = "退出后清空本地缓存，历史、收藏和稍后再看将不再显示。",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            BilumeButton(
                text = if (state.isLoggingOut) "正在退出…" else "退出登录",
                onClick = actions.onLogoutConfirm,
                enabled = !state.isLoggingOut,
                style = BilumeButtonStyle.Destructive,
            )
        },
        dismissButton = {
            TextButton(
                onClick = actions.onLogoutDismiss,
                enabled = !state.isLoggingOut,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            ) {
                Text(
                    text = "取消",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        },
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ClearHistoryConfirmDialog(
    state: ProfileUiState,
    actions: ProfileActions,
) {
    AlertDialog(
        onDismissRequest = {
            if (!state.isClearingHistory) {
                actions.onClearHistoryDismiss()
            }
        },
        title = {
            Text(
                text = "清空历史记录",
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
        },
        text = {
            Text(
                text = "清空后本机与服务端的历史记录将一起删除，无法恢复。",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(
                onClick = actions.onConfirmClearHistory,
                enabled = !state.isClearingHistory,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(
                    text = if (state.isClearingHistory) "正在清空…" else "清空",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = actions.onClearHistoryDismiss,
                enabled = !state.isClearingHistory,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            ) {
                Text(
                    text = "取消",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        },
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun adaptiveMaxLines(normal: Int): Int {
    val fontScale = LocalDensity.current.fontScale
    return if (fontScale > 1.3f) Int.MAX_VALUE else normal
}

private val PreviewUser = UserSummary(
    mid = 123456L,
    name = "示例用户名",
    avatarUrl = "",
    level = 5,
    isVip = true,
    vipLabel = "年度大会员",
    sign = "这里是一段个人签名，用来检查长文本在窄屏和大字体下的换行。",
)

private val PreviewHistory = listOf(
    HistoryItem(
        bvid = "BV1xx411c7mD",
        cid = 1001L,
        title = "示例视频：一个比较长的标题用来检查换行与截断行为是否合理",
        coverUrl = "",
        upName = "示例UP主",
        progressMs = 125_000L,
        durationMs = 600_000L,
        updatedAtSec = 1_700_000_000L,
    ),
    HistoryItem(
        bvid = "BV1yy411c7mE",
        cid = 1002L,
        title = "第二个示例视频",
        coverUrl = "",
        upName = "另一个UP主",
        progressMs = 0L,
        durationMs = 0L,
        updatedAtSec = 1_700_100_000L,
    ),
)

private val PreviewFolders = listOf(
    FavoriteFolder(mediaId = "1001", title = "默认收藏夹", count = 12, updatedAtSec = 1_700_000_000L),
    FavoriteFolder(mediaId = "1002", title = "稍后学习", count = 3, updatedAtSec = 1_699_000_000L),
)

private val PreviewFavoriteItems = listOf(
    FavoriteItem(
        mediaId = "1001",
        bvid = "BV1aa411c7mF",
        title = "收藏夹里的第一个视频，标题较长用于检查多行显示",
        coverUrl = "",
        upName = "示例UP主",
        addedAtSec = 1_700_050_000L,
    ),
)

private val PreviewWatchLater = listOf(
    WatchLaterItem(
        bvid = "BV1bb411c7mG",
        title = "稍后再看的示例视频",
        coverUrl = "",
        upName = "示例UP主",
        progressMs = 30_000L,
        durationMs = 240_000L,
        addedAtSec = 1_700_200_000L,
    ),
)

private fun previewLoggedIn(
    selectedTab: ProfileTab = ProfileTab.History,
    history: ProfileContentState<HistoryItem> = ProfileContentState(items = PreviewHistory),
    favorites: ProfileFavoritesState = ProfileFavoritesState(
        folders = ProfileContentState(items = PreviewFolders),
    ),
    watchLater: ProfileContentState<WatchLaterItem> = ProfileContentState(items = PreviewWatchLater),
): ProfileUiState = ProfileUiState(
    account = ProfileAccount.LoggedIn(
        mid = PreviewUser.mid,
        uname = PreviewUser.name,
        avatarUrl = PreviewUser.avatarUrl,
        profile = PreviewUser,
    ),
    selectedTab = selectedTab,
    history = history,
    favorites = favorites,
    watchLater = watchLater,
)

@Preview(name = "我的 访客 Compact", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun ProfileGuestPreview() {
    ProfilePreview(
        state = ProfileUiState(account = ProfileAccount.Guest),
        widthClass = BilumeWidthClass.Compact,
    )
}

@Preview(name = "我的 Compact 历史", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun ProfileCompactHistoryPreview() {
    ProfilePreview(
        state = previewLoggedIn(),
        widthClass = BilumeWidthClass.Compact,
    )
}

@Preview(name = "我的 Expanded 收藏夹内容", widthDp = 1100, heightDp = 760, showBackground = true)
@Composable
private fun ProfileExpandedFavoritesPreview() {
    ProfilePreview(
        state = previewLoggedIn(
            selectedTab = ProfileTab.Favorites,
            favorites = ProfileFavoritesState(
                folders = ProfileContentState(items = PreviewFolders),
                selectedFolder = PreviewFolders.first(),
                items = ProfileContentState(items = PreviewFavoriteItems, hasMore = false),
            ),
        ),
        widthClass = BilumeWidthClass.Expanded,
    )
}

@Preview(name = "我的 Large 稍后再看", widthDp = 1400, heightDp = 900, showBackground = true)
@Composable
private fun ProfileLargeWatchLaterPreview() {
    ProfilePreview(
        state = previewLoggedIn(selectedTab = ProfileTab.WatchLater),
        widthClass = BilumeWidthClass.Large,
    )
}

@Preview(name = "我的 Compact 离线大字体", widthDp = 360, heightDp = 800, fontScale = 1.5f, showBackground = true)
@Composable
private fun ProfileCompactOfflineLargeFontPreview() {
    ProfilePreview(
        state = previewLoggedIn(
            history = ProfileContentState(
                items = PreviewHistory,
                error = UiMessage(
                    title = "网络不可用",
                    description = "检查网络连接后重试",
                    canRetry = true,
                ),
                isOffline = true,
            ),
        ),
        widthClass = BilumeWidthClass.Compact,
    )
}

@Composable
private fun ProfilePreview(
    state: ProfileUiState,
    widthClass: BilumeWidthClass,
) {
    BilumeTheme(dynamicColor = false) {
        CompositionLocalProvider(LocalBilumeWidthClass provides widthClass) {
            ProfileScreenContent(
                state = state,
                snackbarHostState = remember { SnackbarHostState() },
                actions = ProfileActions(),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
