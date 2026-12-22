package app.bilume.feature.video

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.common.formatCount
import app.bilume.core.common.formatDate
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.rememberBilumeWidthClass
import app.bilume.core.model.Comment
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoPage
import app.bilume.core.model.VideoSummary
import app.bilume.core.ui.RichText
import app.bilume.core.ui.UserAvatar
import app.bilume.core.ui.VideoCard
import app.bilume.core.ui.VideoCardLayout
import app.bilume.core.ui.toVideoCardData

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
    modifier: Modifier = Modifier,
) {
    val detail = uiState.detail ?: return
    val horizontalPadding = rememberBilumeWidthClass().horizontalPadding
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = detail.title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        VideoStatsRow(detail = detail)
        val meta = listOfNotNull(
            formatDate(detail.publishedAtSec),
            detail.categoryName.takeIf { it.isNotBlank() },
            detail.bvid,
        ).joinToString(" · ")
        Text(
            text = meta,
            style = MaterialTheme.typography.bodySmall,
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
        )
        VideoDescriptionSection(description = detail.description)
    }
}

@Composable
private fun VideoStatsRow(detail: VideoDetail) {
    val stat = detail.stat
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "播放 ${formatCount(stat.viewCount)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "弹幕 ${formatCount(stat.danmakuCount)}",
            style = MaterialTheme.typography.bodySmall,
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
                        style = MaterialTheme.typography.labelMedium,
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
) {
    val action = uiState.actionState
    BilumeCard(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.largeIncreased,
        contentPadding = PaddingValues(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VideoActionItem(
                icon = BilumeIcons.ThumbUp,
                label = "点赞",
                count = action.likeCount.toLong(),
                toggleValue = action.liked,
                stateLabel = if (action.liked) "已点赞" else "未点赞",
                onClick = onToggleLike,
                modifier = Modifier.weight(1f),
            )
            VideoActionItem(
                icon = BilumeIcons.Star,
                label = "投币",
                count = action.coinCount.toLong(),
                onClick = onAddCoin,
                modifier = Modifier.weight(1f),
            )
            VideoActionItem(
                icon = BilumeIcons.Bookmark,
                label = "收藏",
                count = action.favoriteCount.toLong(),
                toggleValue = action.favorited,
                stateLabel = if (action.favorited) "已收藏" else "未收藏",
                onClick = onToggleFavorite,
                modifier = Modifier.weight(1f),
            )
            VideoActionItem(
                icon = BilumeIcons.Send,
                label = "转发",
                count = action.forwardCount.toLong(),
                active = action.forwarded,
                stateLabel = if (action.forwarded) "已转发" else "未转发",
                onClick = onForward,
                modifier = Modifier.weight(1f),
            )
            VideoActionItem(
                icon = BilumeIcons.Share,
                label = "分享",
                count = null,
                onClick = onShare,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun VideoActionItem(
    icon: ImageVector,
    label: String,
    count: Long?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    toggleValue: Boolean? = null,
    active: Boolean = false,
    stateLabel: String? = null,
) {
    val shape = MaterialTheme.shapes.large
    val interactionSource = remember { MutableInteractionSource() }
    val pressScale = BilumeMotion.pressScaleLayer(
        interactionSource = interactionSource,
        pressedScale = 0.96f,
    )
    val emphasized = active || toggleValue == true
    val containerColor = if (emphasized) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        Color.Transparent
    }
    val contentColor = if (emphasized) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val labelColor = if (emphasized) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val countLabel = count?.let { formatCount(it) }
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
            .defaultMinSize(minWidth = 48.dp, minHeight = 64.dp)
            .then(pressScale)
            .clip(shape)
            .background(containerColor)
            .then(interactionModifier)
            .semantics(mergeDescendants = true) {
                contentDescription = if (countLabel != null) "$label $countLabel" else label
                if (stateLabel != null) {
                    stateDescription = stateLabel
                }
            }
            .padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BilumeIcon(
            icon = icon,
            contentDescription = null,
            size = 24.dp,
            tint = contentColor,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMediumEmphasized,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier.height(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (countLabel != null) {
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelSmallEmphasized,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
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
    var expanded by rememberSaveable(description) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RichText(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .semantics { contentDescription = if (expanded) "收起简介" else "展开简介" },
        ) {
            Text(
                text = if (expanded) "收起简介" else "展开简介",
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        }
    }
}

/** 评论预览：最多 5 条，点击“查看全部”打开评论子页。 */
@Composable
fun VideoCommentsPreviewSection(
    uiState: VideoUiState,
    onOpenComments: () -> Unit,
    onRetry: () -> Unit,
    onLike: (Comment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val horizontalPadding = rememberBilumeWidthClass().horizontalPadding
    val detail = uiState.detail
    val replyCount = detail?.stat?.replyCount ?: 0L
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "评论 ${formatCount(replyCount)}",
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onOpenComments,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = "查看全部评论" },
            ) {
                Text(
                    text = "查看全部",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        }
        val error = uiState.commentsPreviewError
        when {
            uiState.commentsPreviewLoading && uiState.commentsPreview.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BilumeLoading()
                }
            }
            error != null && uiState.commentsPreview.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = error.title,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = error.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BilumeButton(
                        text = "重试",
                        onClick = onRetry,
                        style = BilumeButtonStyle.Secondary,
                        icon = BilumeIcons.Refresh,
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            uiState.commentsPreview.isEmpty() -> {
                Text(
                    text = "还没有评论，来抢沙发吧",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    uiState.commentsPreview.take(5).forEach { comment ->
                        androidx.compose.runtime.key(comment.rpid) {
                            VideoCommentRow(
                                comment = comment,
                                onLike = onLike,
                                showReplies = false,
                                maxContentLines = 3,
                            )
                        }
                    }
                }
            }
        }
    }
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
