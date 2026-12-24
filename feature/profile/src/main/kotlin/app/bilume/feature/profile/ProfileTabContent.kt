@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.bilume.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bilume.core.common.formatDuration
import app.bilume.core.common.formatRelativeTime
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.BiliImageUrl
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UiMessage
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade

@Composable
internal fun ProfileTabContent(
    state: ProfileUiState,
    horizontalPadding: Dp,
    actions: ProfileActions,
    modifier: Modifier = Modifier,
) {
    when (state.selectedTab) {
        ProfileTab.History -> HistoryTabContent(
            state = state.history,
            horizontalPadding = horizontalPadding,
            actions = actions,
            modifier = modifier,
        )

        ProfileTab.Favorites -> FavoritesTabContent(
            favorites = state.favorites,
            horizontalPadding = horizontalPadding,
            actions = actions,
            modifier = modifier,
        )

        ProfileTab.WatchLater -> WatchLaterTabContent(
            state = state.watchLater,
            horizontalPadding = horizontalPadding,
            actions = actions,
            modifier = modifier,
        )
    }
}

@Composable
private fun HistoryTabContent(
    state: ProfileContentState<HistoryItem>,
    horizontalPadding: Dp,
    actions: ProfileActions,
    modifier: Modifier = Modifier,
) {
    val nowSec = remember { System.currentTimeMillis() / 1_000L }
    ProfileListPane(
        state = state,
        empty = StatusPageState.Empty(
            title = "还没有观看历史",
            description = "看过的视频会显示在这里",
            icon = BilumeIcons.History,
        ),
        horizontalPadding = horizontalPadding,
        onRefresh = actions.onRefresh,
        onRetry = actions.onRetry,
        hasMore = state.hasMore,
        isLoadingMore = state.isLoadingMore,
        isRefreshing = state.isRefreshing,
        onLoadMore = actions.onLoadMoreHistory,
        modifier = modifier,
        header = {
            ProfileSectionHeader(
                title = "历史记录",
                horizontalPadding = horizontalPadding,
                actionLabel = if (state.items.isNotEmpty()) "清空" else null,
                actionEnabled = !state.isRefreshing,
                onAction = actions.onRequestClearHistory,
            )
        },
    ) { items ->
        items(items = items, key = { it.bvid }, contentType = { "history" }) { item ->
            HistoryRow(
                item = item,
                nowSec = nowSec,
                onClick = { actions.onVideoClick(item.bvid) },
                onDelete = { actions.onHistoryDelete(item) },
            )
        }
        if (state.hasMore) {
            item(key = "history_load_more", contentType = "load_more") {
                LoadMoreItem(
                    isLoading = state.isLoadingMore,
                    onLoadMore = actions.onLoadMoreHistory,
                )
            }
        }
    }
}

@Composable
private fun FavoritesTabContent(
    favorites: ProfileFavoritesState,
    horizontalPadding: Dp,
    actions: ProfileActions,
    modifier: Modifier = Modifier,
) {
    val nowSec = remember { System.currentTimeMillis() / 1_000L }
    val selectedFolder = favorites.selectedFolder
    if (selectedFolder == null) {
        ProfileListPane(
            state = favorites.folders,
            empty = StatusPageState.Empty(
                title = "还没有收藏夹",
                description = "在视频页点收藏，收藏夹会出现在这里",
                icon = BilumeIcons.FavoriteBorder,
            ),
            horizontalPadding = horizontalPadding,
            onRefresh = actions.onRefresh,
            onRetry = actions.onRetry,
            modifier = modifier,
            header = {
                ProfileSectionHeader(
                    title = "收藏夹",
                    horizontalPadding = horizontalPadding,
                )
            },
        ) { items ->
            items(items = items, key = { it.mediaId }, contentType = { "favorite_folder" }) { folder ->
                FavoriteFolderRow(
                    folder = folder,
                    nowSec = nowSec,
                    onClick = { actions.onFolderClick(folder) },
                )
            }
        }
    } else {
        ProfileListPane(
            state = favorites.items,
            empty = StatusPageState.Empty(
                title = "收藏夹是空的",
                description = "在视频页点收藏，视频会出现在这里",
                icon = BilumeIcons.FavoriteBorder,
            ),
            horizontalPadding = horizontalPadding,
            onRefresh = actions.onRefresh,
            onRetry = actions.onRetry,
            hasMore = favorites.items.hasMore,
            isLoadingMore = favorites.items.isLoadingMore,
            isRefreshing = favorites.items.isRefreshing,
            onLoadMore = actions.onLoadMoreFavoriteItems,
            modifier = modifier,
            header = {
                FavoriteFolderHeader(
                    title = selectedFolder.title,
                    horizontalPadding = horizontalPadding,
                    onBack = actions.onFolderBack,
                )
            },
        ) { items ->
            items(items = items, key = { "${it.mediaId}:${it.bvid}" }, contentType = { "favorite_item" }) { item ->
                FavoriteItemRow(
                    item = item,
                    nowSec = nowSec,
                    onClick = { actions.onVideoClick(item.bvid) },
                    onUnfavorite = { actions.onFavoriteUnfavorite(item) },
                )
            }
            if (favorites.items.hasMore) {
                item(key = "favorite_items_load_more", contentType = "load_more") {
                    LoadMoreItem(
                        isLoading = favorites.items.isLoadingMore,
                        onLoadMore = actions.onLoadMoreFavoriteItems,
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchLaterTabContent(
    state: ProfileContentState<WatchLaterItem>,
    horizontalPadding: Dp,
    actions: ProfileActions,
    modifier: Modifier = Modifier,
) {
    val nowSec = remember { System.currentTimeMillis() / 1_000L }
    ProfileListPane(
        state = state,
        empty = StatusPageState.Empty(
            title = "稍后再看是空的",
            description = "在视频页点稍后再看，视频会出现在这里",
            icon = BilumeIcons.Bookmark,
        ),
        horizontalPadding = horizontalPadding,
        onRefresh = actions.onRefresh,
        onRetry = actions.onRetry,
        modifier = modifier,
        header = {
            ProfileSectionHeader(
                title = "稍后再看",
                horizontalPadding = horizontalPadding,
            )
        },
    ) { items ->
        items(items = items, key = { it.bvid }, contentType = { "watch_later" }) { item ->
            WatchLaterRow(
                item = item,
                nowSec = nowSec,
                onClick = { actions.onVideoClick(item.bvid) },
                onRemove = { actions.onWatchLaterRemove(item) },
            )
        }
    }
}

@Composable
private fun <T> ProfileListPane(
    state: ProfileContentState<T>,
    empty: StatusPageState,
    horizontalPadding: Dp,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    hasMore: Boolean = false,
    isLoadingMore: Boolean = false,
    isRefreshing: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    listContent: LazyListScope.(List<T>) -> Unit,
) {
    val listState = rememberLazyListState()
    val loadMoreGate = remember { LoadMoreGate() }
    val effectiveHasMore = hasMore && state.items.isNotEmpty()
    val currentHasMore by rememberUpdatedState(effectiveHasMore)
    val currentIsLoadingMore by rememberUpdatedState(isLoadingMore)
    val currentIsRefreshing by rememberUpdatedState(isRefreshing)
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)

    LaunchedEffect(listState, loadMoreGate) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            LoadMoreLayout(
                totalItems = layoutInfo.totalItemsCount,
                lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1,
                hasMore = currentHasMore,
                isLoadingMore = currentIsLoadingMore,
                isRefreshing = currentIsRefreshing,
            )
        }.collect { layout ->
            if (loadMoreGate.update(layout)) {
                currentOnLoadMore?.invoke()
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (header != null) {
            header()
        }
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when {
                state.isLoading && state.items.isEmpty() -> ProfileListSkeleton(
                    horizontalPadding = horizontalPadding,
                )

                state.items.isEmpty() -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = horizontalPadding),
                ) {
                    item(key = "profile_state") {
                        StatusPage(
                            state = state.toStatusState(empty),
                            modifier = Modifier.fillParentMaxSize(),
                            onRetry = onRetry,
                        )
                    }
                }

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        top = BilumeSpacing.CompactGap,
                        bottom = BilumeSpacing.CardPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
                ) {
                    val error = state.error
                    if (error != null) {
                        item(key = "profile_inline_error") {
                            ProfileInlineError(
                                error = error,
                                isOffline = state.isOffline,
                                onRetry = onRetry,
                            )
                        }
                    }
                    listContent(state.items)
                }
            }
        }
    }
}

private fun ProfileContentState<*>.toStatusState(empty: StatusPageState): StatusPageState {
    val error = error ?: return empty
    return if (isOffline) {
        StatusPageState.Offline(
            title = error.title,
            description = error.description,
            canRetry = error.canRetry,
        )
    } else {
        StatusPageState.Error(
            title = error.title,
            description = error.description,
            icon = BilumeIcons.Warning,
            canRetry = error.canRetry,
        )
    }
}

@Composable
private fun ProfileSectionHeader(
    title: String,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = horizontalPadding, end = horizontalPadding, top = BilumeSpacing.FineGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                enabled = actionEnabled,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        }
    }
}

@Composable
private fun FavoriteFolderHeader(
    title: String,
    horizontalPadding: Dp,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = horizontalPadding, end = horizontalPadding, top = BilumeSpacing.FineGap, bottom = BilumeSpacing.FineGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BilumeIconButton(
            icon = BilumeIcons.ArrowBack,
            contentDescription = "返回收藏夹",
            onClick = onBack,
        )
        Text(
            text = title,
            modifier = Modifier
                .weight(1f)
                .padding(start = BilumeSpacing.FineGap),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ProfileInlineError(
    error: UiMessage,
    isOffline: Boolean,
    onRetry: () -> Unit,
) {
    val containerColor = if (isOffline) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (isOffline) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(start = BilumeSpacing.CardPadding, end = BilumeSpacing.CompactGap, top = BilumeSpacing.CompactGap, bottom = BilumeSpacing.CompactGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isOffline) "离线模式，显示本地记录" else error.title,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                if (!isOffline && error.description.isNotBlank()) {
                    Text(
                        text = error.description,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (error.canRetry) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                    colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
                ) {
                    Text(
                        text = "重试",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileListSkeleton(horizontalPadding: Dp) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = horizontalPadding,
                end = horizontalPadding,
                top = BilumeSpacing.CompactGap,
                bottom = BilumeSpacing.CardPadding,
            ),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        repeat(4) {
            ProfileSkeletonRow()
        }
    }
}

@Composable
private fun ProfileSkeletonRow(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(BilumeSpacing.ListItemGap),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            BilumeSkeleton(
                modifier = Modifier
                    .width(ProfileCoverTargetWidth)
                    .aspectRatio(16f / 10f),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
            ) {
                BilumeSkeleton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp),
                )
                BilumeSkeleton(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(16.dp),
                )
                BilumeSkeleton(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(12.dp),
                )
                BilumeSkeleton(
                    modifier = Modifier
                        .fillMaxWidth(0.35f)
                        .height(12.dp),
                )
            }
        }
    }
}

@Composable
internal fun LoadMoreItem(
    isLoading: Boolean,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = BilumeSpacing.TouchTarget),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoading) {
            BilumeLoading()
        } else {
            TextButton(
                onClick = onLoadMore,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            ) {
                Text(
                    text = "加载更多",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        }
    }
}

@Composable
private fun HistoryRow(
    item: HistoryItem,
    nowSec: Long,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val titleLines = adaptiveTitleLines()
    BilumeCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(BilumeSpacing.ListItemGap),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            ProfileCover(
                url = item.coverUrl,
                modifier = Modifier
                    .width(ProfileCoverTargetWidth)
                    .aspectRatio(16f / 10f),
                progress = item.progressFraction.takeIf { it > 0f },
                durationLabel = item.durationMs.takeIf { it > 0L }?.let { formatDuration(it / 1_000L) },
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = titleLines,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.upName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (item.durationMs > 0L) {
                            Text(
                                text = "看到 ${formatDuration(item.progressMs / 1_000L)} / " +
                                    formatDuration(item.durationMs / 1_000L),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                        if (item.updatedAtSec > 0L) {
                            Text(
                                text = formatRelativeTime(item.updatedAtSec, nowSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    BilumeIconButton(
                        icon = BilumeIcons.Delete,
                        contentDescription = "删除历史记录：${item.title}",
                        onClick = onDelete,
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoriteFolderRow(
    folder: FavoriteFolder,
    nowSec: Long,
    onClick: () -> Unit,
) {
    val meta = buildString {
        append("${folder.count} 个视频")
        if (folder.updatedAtSec > 0L) {
            append(" · 更新于 ")
            append(formatRelativeTime(folder.updatedAtSec, nowSec))
        }
    }
    BilumeCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(BilumeSpacing.CardPadding),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(BilumeSpacing.FineGap),
            ) {
                Text(
                    text = folder.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = adaptiveTitleLines(),
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            BilumeIcon(
                icon = BilumeIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FavoriteItemRow(
    item: FavoriteItem,
    nowSec: Long,
    onClick: () -> Unit,
    onUnfavorite: () -> Unit,
) {
    BilumeCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(BilumeSpacing.ListItemGap),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            ProfileCover(
                url = item.coverUrl,
                modifier = Modifier
                    .width(ProfileCoverTargetWidth)
                    .aspectRatio(16f / 10f),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = adaptiveTitleLines(),
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.upName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.addedAtSec > 0L) {
                        Text(
                            text = "收藏于 ${formatRelativeTime(item.addedAtSec, nowSec)}",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    BilumeIconButton(
                        icon = BilumeIcons.Favorite,
                        contentDescription = "取消收藏：${item.title}",
                        onClick = onUnfavorite,
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchLaterRow(
    item: WatchLaterItem,
    nowSec: Long,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    BilumeCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(BilumeSpacing.ListItemGap),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            ProfileCover(
                url = item.coverUrl,
                modifier = Modifier
                    .width(ProfileCoverTargetWidth)
                    .aspectRatio(16f / 10f),
                progress = if (item.durationMs > 0L) {
                    (item.progressMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                        .takeIf { it > 0f }
                } else {
                    null
                },
                durationLabel = item.durationMs.takeIf { it > 0L }?.let { formatDuration(it / 1_000L) },
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = adaptiveTitleLines(),
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.upName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.addedAtSec > 0L) {
                        Text(
                            text = "添加于 ${formatRelativeTime(item.addedAtSec, nowSec)}",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    BilumeIconButton(
                        icon = BilumeIcons.Delete,
                        contentDescription = "移出稍后再看：${item.title}",
                        onClick = onRemove,
                    )
                }
            }
        }
    }
}

/** 历史/收藏/稍后再看行卡封面固定宽度，请求与布局共用。 */
private val ProfileCoverTargetWidth: Dp = 112.dp

@Composable
private fun ProfileCover(
    url: String,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    durationLabel: String? = null,
) {
    val shape = MaterialTheme.shapes.medium
    val density = LocalDensity.current
    val context = LocalPlatformContext.current
    var loadFailed by remember(url) { mutableStateOf(false) }
    var retriedOriginal by remember(url) { mutableStateOf(false) }
    val widthPx = with(density) { ProfileCoverTargetWidth.roundToPx() }
    val heightPx = widthPx * 10 / 16
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        BilumeIcon(
            icon = if (loadFailed) BilumeIcons.Warning else BilumeIcons.OndemandVideo,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val sizedUrl = remember(url, widthPx) { BiliImageUrl.cover(url, widthPx) }
        val fallbackUrl = remember(url) { BiliImageUrl.original(url) }
        val requestUrl = remember(sizedUrl, fallbackUrl, retriedOriginal) {
            if (retriedOriginal) fallbackUrl ?: sizedUrl else sizedUrl
        }
        val request = remember(context, requestUrl, widthPx, heightPx) {
            requestUrl?.let { target ->
                ImageRequest.Builder(context)
                    .data(target)
                    .apply {
                        if (widthPx > 0 && heightPx > 0) {
                            size(widthPx, heightPx)
                        }
                    }
                    .crossfade(false)
                    .allowHardware(true)
                    .build()
            }
        }
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                onState = { state ->
                    when (state) {
                        is AsyncImagePainter.State.Success -> loadFailed = false
                        is AsyncImagePainter.State.Error -> {
                            if (!retriedOriginal && fallbackUrl != null && fallbackUrl != requestUrl) {
                                retriedOriginal = true
                            } else {
                                loadFailed = true
                            }
                        }

                        else -> Unit
                    }
                },
            )
        }
        if (progress != null && progress > 0f) {
            val clamped = progress.coerceIn(0f, 1f)
            val progressModifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
            LinearProgressIndicator(
                progress = { clamped },
                modifier = progressModifier.height(4.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (durationLabel != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(start = BilumeSpacing.FineGap, end = BilumeSpacing.FineGap, top = BilumeSpacing.FineGap, bottom = 6.dp),
                shape = MaterialTheme.shapes.extraSmall,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Text(
                    text = durationLabel,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun adaptiveTitleLines(): Int {
    val fontScale = LocalDensity.current.fontScale
    return if (fontScale > 1.3f) Int.MAX_VALUE else 2
}
