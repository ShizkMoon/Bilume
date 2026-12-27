package app.bilume.feature.profile

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.carousel.CarouselDefaults
import androidx.compose.material3.carousel.CarouselItemScope
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.carousel.CarouselItemDrawInfo
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMediaTheme
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSkeletonPulseProvider
import app.bilume.core.designsystem.LocalPointerSource
import app.bilume.core.designsystem.BilumePointerSource
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.BiliImageUrl
import coil3.compose.AsyncImage

private const val FavoriteMediaIdMaxLength = 128

/** 与 FavoritesRoute 的 mediaId 校验保持一致：非空、已裁剪、无空白/控制字符且不超长。 */
internal fun isValidFavoriteFolderMediaId(mediaId: String): Boolean =
    mediaId.isNotEmpty() &&
        mediaId.length <= FavoriteMediaIdMaxLength &&
        mediaId == mediaId.trim() &&
        mediaId.none { it.isISOControl() || it.isWhitespace() }

/**
 * 历史记录货架：最近 [SHELF_MAX_COUNT] 条，点视频卡打开对应分集。
 */
@Composable
internal fun HistorySection(
    state: ProfilePreviewState<HistoryItem>,
    wide: Boolean,
    onVideoClick: (ProfileVideoTarget) -> Unit,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PreviewSection(
        title = ProfileShelfKind.History.title,
        emptyText = ProfileShelfKind.History.emptyText,
        state = state,
        wide = wide,
        onOpen = onOpen,
        onRetry = onRetry,
        modifier = modifier,
    ) { item ->
        CarouselVideoCard(
            item = item.toShelfVideo(),
            onClick = { onVideoClick(item.toVideoTarget()) },
        )
    }
}

/** 稍后再看货架：队列条目只携带 bvid，由视频详情定位分集。 */
@Composable
internal fun WatchLaterSection(
    state: ProfilePreviewState<WatchLaterItem>,
    wide: Boolean,
    onVideoClick: (ProfileVideoTarget) -> Unit,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PreviewSection(
        title = ProfileShelfKind.WatchLater.title,
        emptyText = ProfileShelfKind.WatchLater.emptyText,
        state = state,
        wide = wide,
        onOpen = onOpen,
        onRetry = onRetry,
        modifier = modifier,
    ) { item ->
        CarouselVideoCard(
            item = item.toShelfVideo(),
            onClick = { onVideoClick(item.toVideoTarget()) },
        )
    }
}

/**
 * 离线缓存货架：按缓存时间倒序最多展示 [SHELF_MAX_COUNT] 条；标题元信息给出全部已完成条数与
 * 占用空间。没有已完成条目时展示空态文案，不隐藏整节。
 */
@Composable
internal fun OfflineSection(
    items: List<ProfileOfflineItem>,
    usedBytes: Long,
    wide: Boolean,
    onVideoClick: (ProfileVideoTarget) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    val recent = remember(items) {
        items.sortedByDescending { it.createdAtMs }.take(SHELF_MAX_COUNT)
    }
    val summary = remember(items.size, usedBytes) { offlineSummary(items.size, usedBytes) }
    Column(modifier = modifier.padding(bottom = 16.dp)) {
        ShelfTitle(
            title = ProfileShelfKind.Offline.title,
            meta = summary.takeIf { items.isNotEmpty() },
            onSeeAll = onOpen.takeIf { items.isNotEmpty() },
        )
        if (recent.isEmpty()) {
            if (loading) {
                CarouselSkeleton(wide = wide)
            } else {
                InlineSectionMessage(ProfileShelfKind.Offline.emptyText)
            }
        } else {
            ProfileCarousel(items = recent, wide = wide) { item ->
                CarouselVideoCard(
                    item = item.toShelfVideo(),
                    onClick = { onVideoClick(item.toVideoTarget()) },
                )
            }
        }
    }
}

@Composable
private fun <T> PreviewSection(
    title: String,
    emptyText: String,
    state: ProfilePreviewState<T>,
    wide: Boolean,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    card: @Composable CarouselItemScope.(item: T) -> Unit,
) {
    Column(modifier = modifier.padding(bottom = 16.dp)) {
        ShelfTitle(title = title, onSeeAll = onOpen.takeIf { state.items.isNotEmpty() })
        SectionBody(
            state = state,
            onRetry = onRetry,
            emptyText = emptyText,
            skeleton = { CarouselSkeleton(wide = wide) },
        ) { items ->
            ProfileCarousel(items = items, wide = wide, itemContent = card)
        }
    }
}

/**
 * 收藏夹货架：标题行始终带“展示全部”，点卡片进入收藏夹回调，长按复制标题。
 */
@Composable
internal fun FavoriteFoldersSection(
    state: ProfilePreviewState<ProfileFavoriteFolder>,
    wide: Boolean,
    onOpenFolder: (mediaId: String) -> Unit,
    onCopyTitle: (String) -> Unit,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(bottom = 16.dp)) {
        ShelfTitle(title = ProfileShelfKind.Favorites.title, onSeeAll = onOpen)
        SectionBody(
            state = state,
            onRetry = onRetry,
            emptyText = ProfileShelfKind.Favorites.emptyText,
            skeleton = { CarouselSkeleton(wide = wide) },
        ) { folders ->
            ProfileCarousel(items = folders, wide = wide) { folder ->
                CarouselFavFolderCard(
                    folder = folder,
                    onClick = { onOpenFolder(folder.mediaId) },
                    onCopyTitle = onCopyTitle,
                    clickableEnabled = isValidFavoriteFolderMediaId(folder.mediaId),
                )
            }
        }
    }
}

/**
 * 货架标题行：标题 + 可选等宽数字摘要 + 可选“展示全部”箭头，最小触控高 48dp。
 */
@Composable
internal fun ShelfTitle(
    title: String,
    meta: String? = null,
    onSeeAll: (() -> Unit)? = null,
) {
    val shape = MaterialTheme.shapes.small
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val hoverActive = hovered && LocalPointerSource.current == BilumePointerSource.Mouse
    val containerColor by animateColorAsState(
        targetValue = if (hoverActive) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            Color.Transparent
        },
        animationSpec = if (rememberReduceMotion()) snap() else tween(150),
        label = "ShelfTitleHoverColor",
    )
    val rowModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .padding(horizontal = 8.dp)
        .then(
            if (onSeeAll != null) {
                Modifier
                    .clip(shape)
                    .background(containerColor)
                    .hoverable(interactionSource = interactionSource)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClick = onSeeAll,
                    )
                    .bilumeFocusBorder(shape)
                    .semantics { contentDescription = "$title，展示全部" }
            } else {
                Modifier.clip(shape)
            },
        )
        .padding(horizontal = 8.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = rowModifier,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
            meta?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
        if (onSeeAll != null) {
            BilumeIcon(
                icon = BilumeIcons.ChevronRight,
                contentDescription = "展示全部",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = 24.dp,
            )
        }
    }
}

/**
 * M3 Expressive 旋转木马货架：常规态使用 `HorizontalMultiBrowseCarousel`，减弱动态时
 * 回退等宽的 `HorizontalUncontainedCarousel`。卡宽窄屏 196dp、宽屏 216dp，间距 8dp。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> ProfileCarousel(
    items: List<T>,
    wide: Boolean,
    modifier: Modifier = Modifier,
    itemContent: @Composable CarouselItemScope.(item: T) -> Unit,
) {
    val carouselState = rememberCarouselState { items.size }
    val reducedMotion = rememberReduceMotion()
    val preferredWidth = profileShelfWidth(wide)
    val cardHeight = profileShelfHeight(wide)
    val carouselModifier = modifier
        .fillMaxWidth()
        .height(cardHeight)
    val contentPadding = PaddingValues(horizontal = ProfileCardHorizontalPadding)
    if (reducedMotion) {
        HorizontalUncontainedCarousel(
            state = carouselState,
            itemWidth = preferredWidth,
            modifier = carouselModifier,
            itemSpacing = ProfileCardSpacing,
            contentPadding = contentPadding,
        ) { index ->
            items.getOrNull(index)?.let { itemContent(it) }
        }
    } else {
        HorizontalMultiBrowseCarousel(
            state = carouselState,
            preferredItemWidth = preferredWidth,
            modifier = carouselModifier,
            itemSpacing = ProfileCardSpacing,
            flingBehavior = CarouselDefaults.multiBrowseFlingBehavior(
                state = carouselState,
                snapAnimationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            ),
            contentPadding = contentPadding,
        ) { index ->
            items.getOrNull(index)?.let { itemContent(it) }
        }
    }
}

/**
 * 旋转木马视频卡：满幅封面 + `largeIncreased`（20dp）遮罩裁剪，右上时长角标，
 * 底部渐变叠层放标题与进度文案，底边 3dp 进度条。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
private fun CarouselItemScope.CarouselVideoCard(
    item: ProfileShelfVideo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val cardShape = MaterialTheme.shapes.largeIncreased
    Box(modifier = modifier.fillMaxSize().maskClip(cardShape)) {
        val cardDescription = listOfNotNull(
            item.title.takeIf { it.isNotBlank() },
            item.meta,
        ).joinToString("，").ifEmpty { "视频" }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colorScheme.surfaceContainerHigh)
                .clickable(enabled = item.enabled, role = Role.Button, onClick = onClick)
                .bilumeFocusBorder(cardShape)
                .semantics { contentDescription = cardDescription }
                .alpha(if (item.enabled) 1f else ProfileDisabledAlpha),
        ) {
            ProfileCover(
                url = item.coverUrl,
                modifier = Modifier.fillMaxSize(),
            )
            if (item.typeBadge.isNotEmpty()) {
                MediaBadge(
                    text = item.typeBadge,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                )
            }
            if (item.durationText.isNotEmpty()) {
                MediaBadge(
                    text = item.durationText,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val ratio = carouselItemDrawInfo.shrinkRatio()
                        alpha = ((ratio - 0.52f) / 0.48f).coerceIn(0f, 1f)
                    }
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.38f to MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f).copy(alpha = 0.68f),
                            1f to MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                        ),
                    )
                    .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
            ) {
                BilumeMediaTheme {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    item.meta?.let { meta ->
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                val ratio = carouselItemDrawInfo.shrinkRatio()
                                alpha = ((ratio - 0.68f) / 0.32f).coerceIn(0f, 1f)
                            },
                        )
                    }
                }
                }
            }
            item.progressFraction?.takeIf { it > 0f }?.let { fraction ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(ProfileProgressBarHeight)
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(colorScheme.primary),
                    )
                }
            }
        }
    }
}

/**
 * 收藏夹卡：`extraLarge`（28dp）遮罩裁剪，空封面走文件夹图标；非公开夹左上角有锁角标；
 * 底部显示标题与“视频数  公开/私密”，长按弹出复制标题菜单。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
private fun CarouselItemScope.CarouselFavFolderCard(
    folder: ProfileFavoriteFolder,
    onClick: () -> Unit,
    onCopyTitle: (String) -> Unit,
    modifier: Modifier = Modifier,
    clickableEnabled: Boolean = true,
) {
    val colorScheme = MaterialTheme.colorScheme
    val cardShape = MaterialTheme.shapes.extraLarge
    var menuExpanded by remember { mutableStateOf(false) }
    Box(modifier = modifier.fillMaxSize().maskClip(cardShape)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colorScheme.surfaceContainerHigh)
                .combinedClickable(
                    enabled = clickableEnabled,
                    role = Role.Button,
                    onClick = onClick,
                    onLongClick = { menuExpanded = true },
                )
                .bilumeFocusBorder(cardShape)
                .semantics {
                    contentDescription = "${folder.title}，${favoriteFolderMeta(folder.count, folder.isPublic)}"
                },
            contentAlignment = Alignment.Center,
        ) {
            if (folder.coverUrl.isNotBlank()) {
                ProfileCover(
                    url = folder.coverUrl,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                BilumeIcon(
                    icon = BilumeIcons.Folder,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    size = 36.dp,
                )
            }
            if (!folder.isPublic) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    BilumeIcon(
                        icon = BilumeIcons.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        size = 12.dp,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val ratio = carouselItemDrawInfo.shrinkRatio()
                        alpha = ((ratio - 0.52f) / 0.48f).coerceIn(0f, 1f)
                    }
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
                        ),
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = folder.title,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = favoriteFolderMeta(folder.count, folder.isPublic),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            val ratio = carouselItemDrawInfo.shrinkRatio()
                            alpha = ((ratio - 0.68f) / 0.32f).coerceIn(0f, 1f)
                        },
                    )
                }
            }
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            shape = MaterialTheme.shapes.large,
        ) {
            DropdownMenuItem(
                text = { Text("复制标题") },
                leadingIcon = {
                    BilumeIcon(
                        icon = BilumeIcons.ContentCopy,
                        contentDescription = null,
                        size = 20.dp,
                    )
                },
                onClick = {
                    menuExpanded = false
                    onCopyTitle(folder.title)
                },
            )
        }
    }
}

private fun CarouselItemDrawInfo.shrinkRatio(): Float =
    size / maxSize.coerceAtLeast(1f)

/**
 * 货架四态：加载骨架、错误重试、空态文案、数据轮播。错误优先于已有数据，与 Bilby 一致。
 */
@Composable
private fun <T> SectionBody(
    state: ProfilePreviewState<T>,
    onRetry: () -> Unit,
    emptyText: String,
    skeleton: @Composable () -> Unit,
    content: @Composable (List<T>) -> Unit,
) {
    Crossfade(
        targetState = state.toShelfPhase(),
        animationSpec = if (rememberReduceMotion()) snap() else MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "profile-section",
    ) { phase ->
        when (phase) {
            ProfileShelfPhase.Loading -> skeleton()
            is ProfileShelfPhase.Failed -> InlineSectionError(phase.message.description, onRetry)
            ProfileShelfPhase.Empty -> InlineSectionMessage(emptyText)
            ProfileShelfPhase.Content -> content(state.items)
        }
    }
}

@Composable
private fun CarouselSkeleton(wide: Boolean) {
    val width = profileShelfWidth(wide)
    val height = profileShelfHeight(wide)
    BilumeSkeletonPulseProvider {
        Row(
            horizontalArrangement = Arrangement.spacedBy(ProfileCardSpacing),
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .padding(horizontal = ProfileCardHorizontalPadding),
        ) {
            repeat(ProfileCarouselSkeletonCount) { index ->
                val itemWidth = if (index == ProfileCarouselSkeletonCount - 1) {
                    width * ProfileCarouselSkeletonLastRatio
                } else {
                    width
                }
                BilumeSkeleton(
                    modifier = Modifier
                        .width(itemWidth)
                        .height(height),
                    shape = MaterialTheme.shapes.largeIncreased,
                    showAfterMillis = 0L,
                )
            }
        }
    }
}

@Composable
private fun InlineSectionError(message: String, onRetry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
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
private fun InlineSectionMessage(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** 封面右上/左上的小型白字遮罩角标。 */
@Composable
internal fun MediaBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    BilumeMediaTheme {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = modifier
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f), MaterialTheme.shapes.extraSmall)
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ProfileCover(
    url: String,
    modifier: Modifier = Modifier,
) {
    if (url.isBlank()) return
    val model = remember(url) {
        BiliImageUrl.cover(url, 480) ?: BiliImageUrl.original(url)
    }
    if (model != null) {
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}
