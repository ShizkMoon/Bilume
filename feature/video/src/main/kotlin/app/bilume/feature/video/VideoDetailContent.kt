package app.bilume.feature.video

import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bilume.core.common.formatCount
import app.bilume.core.common.formatDate
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.rememberBilumeWidthClass
import app.bilume.core.designsystem.rememberReduceMotion
import kotlinx.coroutines.delay
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoPage
import app.bilume.core.model.VideoSummary
import app.bilume.core.ui.RichText
import app.bilume.core.ui.UserAvatar
import app.bilume.core.ui.VideoCard
import app.bilume.core.ui.VideoCardLayout
import app.bilume.core.ui.toVideoCardData
import app.bilume.core.ui.videoCardBoundsKey

/** 标题、统计、发布时间/分区、分 P、UP 主、操作栏与简介。 */
@Composable
fun VideoInfoSection(
    uiState: VideoUiState,
    onPageSelected: (VideoPage) -> Unit,
    onUserClick: (Long) -> Unit,
    onToggleLike: () -> Unit,
    onAddCoin: () -> Unit,
    onToggleFavorite: () -> Unit,
    onForward: () -> Unit,
    onShare: () -> Unit,
    onToggleFollow: () -> Unit,
    onDownload: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val detail = uiState.detail ?: return
    val horizontalPadding = rememberBilumeWidthClass().horizontalPadding
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = detail.title,
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            VideoStatsRow(detail = detail)
            val meta = listOfNotNull(
                formatDate(detail.publishedAtSec),
                detail.categoryName.takeIf { it.isNotBlank() },
                detail.bvid,
            ).joinToString(" · ")
            Text(
                text = meta,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (detail.pages.size > 1) {
                VideoPagesRow(
                    pages = detail.pages,
                    selectedCid = uiState.selectedCid,
                    selectedPage = uiState.selectedPage,
                    onPageSelected = onPageSelected,
                )
            }
            VideoUpRow(
                detail = detail,
                followerCount = uiState.upActionState.followerCount,
                followed = uiState.upActionState.followed,
                onUserClick = onUserClick,
                onToggleFollow = onToggleFollow,
            )
            VideoActionBar(
                uiState = uiState,
                onToggleLike = onToggleLike,
                onAddCoin = onAddCoin,
                onToggleFavorite = onToggleFavorite,
                onForward = onForward,
                onShare = onShare,
                onDownload = onDownload,
            )
            VideoDescriptionSection(description = detail.description)
        }
    }
}

@Composable
private fun VideoStatsRow(detail: VideoDetail) {
    val stat = detail.stat
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "播放 ${formatCount(stat.viewCount)}",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "弹幕 ${formatCount(stat.danmakuCount)}",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VideoPagesRow(
    pages: List<VideoPage>,
    selectedCid: Long,
    selectedPage: Int,
    onPageSelected: (VideoPage) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "选集（${pages.size}）",
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            pages.forEach { page ->
                val selected = page.cid == selectedCid && page.page == selectedPage
                ToggleButton(
                    checked = selected,
                    onCheckedChange = { checked -> if (checked) onPageSelected(page) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.medium)
                        .semantics { contentDescription = "第 ${page.page} P ${page.title}" },
                ) {
                    Text(
                        text = "P${page.page} ${page.title}",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoUpRow(
    detail: VideoDetail,
    followerCount: Int,
    followed: Boolean,
    onUserClick: (Long) -> Unit,
    onToggleFollow: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .bilumeFocusBorder(MaterialTheme.shapes.medium)
                .clickable { onUserClick(detail.up.mid) }
                .semantics(mergeDescendants = true) {
                    contentDescription =
                        "UP 主 ${detail.up.name}，${formatCount(followerCount.toLong())} 粉丝"
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            UserAvatar(
                url = detail.up.avatarUrl,
                name = detail.up.name,
                size = 44.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = detail.up.name,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val vipLabel = detail.up.vipLabel
                    if (!vipLabel.isNullOrBlank()) {
                        Text(
                            text = vipLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${formatCount(followerCount.toLong())} 粉丝",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        BilumeButton(
            text = if (followed) "已关注" else "关注",
            onClick = onToggleFollow,
            style = if (followed) BilumeButtonStyle.Secondary else BilumeButtonStyle.Primary,
            icon = if (followed) BilumeIcons.Check else BilumeIcons.Add,
            modifier = Modifier.heightIn(min = 48.dp),
        )
    }
}

@Composable
private fun VideoActionBar(
    uiState: VideoUiState,
    onToggleLike: () -> Unit,
    onAddCoin: () -> Unit,
    onToggleFavorite: () -> Unit,
    onForward: () -> Unit,
    onShare: () -> Unit,
    onDownload: () -> Unit,
) {
    val action = uiState.actionState
    val itemCount = 6
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoActionItem(
            icon = BilumeIcons.ThumbUp,
            text = formatCount(action.likeCount.toLong()),
            description = "点赞",
            shape = actionSegmentShape(index = 0, count = itemCount),
            toggleValue = action.liked,
            stateLabel = if (action.liked) "已点赞" else "未点赞",
            onClick = onToggleLike,
            modifier = Modifier.weight(1f),
        )
        VideoActionItem(
            text = formatCount(action.coinCount.toLong()),
            description = "投币",
            shape = actionSegmentShape(index = 1, count = itemCount),
            active = action.coined,
            stateLabel = if (action.coined) "已投币" else "未投币",
            glyph = { tint, _ -> CoinGlyph(tint = tint) },
            onClick = onAddCoin,
            modifier = Modifier.weight(1f),
        )
        VideoActionItem(
            icon = BilumeIcons.Star,
            text = formatCount(action.favoriteCount.toLong()),
            description = "收藏",
            shape = actionSegmentShape(index = 2, count = itemCount),
            toggleValue = action.favorited,
            stateLabel = if (action.favorited) "已收藏" else "未收藏",
            iconSize = 24.dp,
            onClick = onToggleFavorite,
            modifier = Modifier.weight(1f),
        )
        VideoActionItem(
            icon = BilumeIcons.History,
            text = if (uiState.watchLaterAdded) "已加入" else "稍后",
            description = "稍后再看",
            semanticLabel = "稍后再看",
            shape = actionSegmentShape(index = 3, count = itemCount),
            active = uiState.watchLaterAdded,
            stateLabel = if (uiState.watchLaterAdded) "已加入稍后再看" else "未加入稍后再看",
            onClick = onForward,
            modifier = Modifier.weight(1f),
        )
        VideoActionItem(
            icon = BilumeIcons.Share,
            text = "分享",
            description = "分享",
            shape = actionSegmentShape(index = 4, count = itemCount),
            onClick = onShare,
            modifier = Modifier.weight(1f),
        )
        VideoActionItem(
            icon = BilumeIcons.Download,
            text = "下载",
            description = "下载",
            shape = actionSegmentShape(index = 5, count = itemCount),
            onClick = onDownload,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun actionSegmentShape(index: Int, count: Int): Shape {
    val outer = 16.dp
    val inner = 4.dp
    val start = if (index == 0) outer else inner
    val end = if (index == count - 1) outer else inner
    return RoundedCornerShape(
        topStart = start,
        bottomStart = start,
        topEnd = end,
        bottomEnd = end,
    )
}

@Composable
private fun VideoActionItem(
    text: String,
    description: String,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconSize: Dp = 20.dp,
    toggleValue: Boolean? = null,
    active: Boolean = false,
    stateLabel: String? = null,
    semanticLabel: String? = null,
    glyph: (@Composable (tint: Color, container: Color) -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReduceMotion()
    val emphasized = active || toggleValue == true
    val container by animateColorAsState(
        targetValue = if (emphasized) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        animationSpec = BilumeMotion.effectsFast(),
        label = "videoActionContainer",
    )
    val contentColor = if (emphasized) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    var popActive by remember { mutableStateOf(false) }
    var previousEmphasized by remember { mutableStateOf(emphasized) }
    LaunchedEffect(emphasized) {
        val shouldPop = emphasized && !previousEmphasized && !reducedMotion
        previousEmphasized = emphasized
        popActive = false
        if (shouldPop) {
            popActive = true
            try {
                delay(ActionPopMillis)
            } finally {
                popActive = false
            }
        }
    }
    val scale by animateFloatAsState(
        targetValue = when {
            reducedMotion -> 1f
            popActive -> ActionPopScale
            pressed -> ActionPressScale
            else -> 1f
        },
        animationSpec = BilumeMotion.spatialFast(),
        label = "videoActionScale",
    )
    val interactionModifier = if (toggleValue != null) {
        Modifier.toggleable(
            value = toggleValue,
            onValueChange = { onClick() },
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = Role.Button,
        )
    } else {
        Modifier.clickable(
            onClick = onClick,
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = Role.Button,
        )
    }
    Column(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(container)
            .bilumeFocusBorder(shape)
            .then(interactionModifier)
            .semantics(mergeDescendants = true) {
                contentDescription = semanticLabel
                    ?: if (description == text) description else "$description $text"
                if (stateLabel != null) {
                    stateDescription = stateLabel
                }
            }
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                glyph != null -> glyph(contentColor, container)
                icon != null -> BilumeIcon(
                    icon = icon,
                    contentDescription = null,
                    size = iconSize,
                    tint = contentColor,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = text,
            style = if (emphasized) {
                MaterialTheme.typography.labelSmallEmphasized
            } else {
                MaterialTheme.typography.labelSmall
            },
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val ActionPressScale = 0.95f
private const val ActionPopScale = 1.06f
private const val ActionPopMillis = 140L

@Composable
private fun CoinGlyph(tint: Color) {
    Box(
        modifier = Modifier
            .size(20.dp)
            .border(1.5.dp, tint, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "币",
            style = MaterialTheme.typography.labelSmallEmphasized.copy(
                fontSize = 10.sp,
                lineHeight = 10.sp,
            ),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun VideoDescriptionSection(description: String) {
    if (description.isBlank()) {
        Text(
            text = "暂无简介",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    RichText(
        text = description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/** 相关推荐卡片，复用 core:ui 的列表卡片。 */
@Composable
fun VideoRelatedItem(
    summary: VideoSummary,
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    VideoCard(
        data = summary.toVideoCardData(),
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        layout = VideoCardLayout.List,
        sharedBoundsKey = videoCardBoundsKey(summary.bvid),
    )
}

/** 调用系统分享面板分享视频链接；无可用应用时静默忽略。 */
fun shareVideo(context: Context, detail: VideoDetail) {
    val url = "https://www.bilibili.com/video/${detail.bvid}"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, detail.title)
        putExtra(Intent.EXTRA_TEXT, "${detail.title} $url")
    }
    try {
        context.startActivity(Intent.createChooser(intent, "分享视频"))
    } catch (_: Exception) {
        // 无分享目标时忽略。
    }
}
