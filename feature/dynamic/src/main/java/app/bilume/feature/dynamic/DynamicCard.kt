package app.bilume.feature.dynamic

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.common.formatCount
import app.bilume.core.common.formatDuration
import app.bilume.core.common.formatRelativeTime
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.model.DynamicItem
import app.bilume.core.model.DynamicStats
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoSummary
import app.bilume.core.ui.SemanticBadge
import app.bilume.core.ui.UserAvatar

/**
 * One followed-dynamic card.
 *
 * The outer container is `surfaceContainerLow` with the 20dp shape; inner video/article blocks
 * use `surfaceContainerHigh` with the 16dp shape and forwarded quotes use `surfaceContainerHighest`
 * with the 12dp shape. All colors, type styles and shapes come from the active Material theme.
 */
@Composable
internal fun DynamicCard(
    card: DynamicCardUi,
    nowSec: Long,
    onUserClick: (Long) -> Unit,
    onVideoClick: (String) -> Unit,
    onCommentClick: (String) -> Unit,
    onLikeClick: (DynamicItem) -> Unit,
    onForwardClick: (DynamicItem) -> Unit,
    onFollowClick: (DynamicItem) -> Unit,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = card.item
    BilumeCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = PaddingValues(16.dp),
    ) {
        DynamicAuthorHeader(
            author = item.author,
            publishedAtSec = item.publishedAtSec,
            nowSec = nowSec,
            followed = card.authorFollowed,
            followPending = card.followPending,
            onUserClick = { onUserClick(item.author.mid) },
            onFollowClick = { onFollowClick(item) },
        )
        Spacer(Modifier.height(12.dp))
        DynamicItemBody(
            item = item,
            nowSec = nowSec,
            depth = 0,
            onVideoClick = onVideoClick,
            onImageClick = onImageClick,
        )
        Spacer(Modifier.height(8.dp))
        DynamicActionBar(
            card = card,
            onCommentClick = onCommentClick,
            onLikeClick = { onLikeClick(item) },
            onForwardClick = { onForwardClick(item) },
        )
    }
}

@Composable
private fun DynamicAuthorHeader(
    author: UserSummary,
    publishedAtSec: Long,
    nowSec: Long,
    followed: Boolean,
    followPending: Boolean,
    onUserClick: () -> Unit,
    onFollowClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.medium)
                .clickable(
                    enabled = author.mid > 0L,
                    onClickLabel = "查看用户主页",
                    role = Role.Button,
                    onClick = onUserClick,
                )
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(
                url = author.avatarUrl,
                name = author.name,
                size = 40.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = author.name.ifBlank { "未知用户" },
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    val vipLabel = author.vipLabel
                    if (author.isVip && !vipLabel.isNullOrBlank()) {
                        Spacer(Modifier.width(6.dp))
                        SemanticBadge(text = vipLabel)
                    }
                }
                Text(
                    text = formatRelativeTime(publishedAtSec, nowSec),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (author.mid > 0L) {
            Spacer(Modifier.width(8.dp))
            FollowButton(
                followed = followed,
                pending = followPending,
                onClick = onFollowClick,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FollowButton(
    followed: Boolean,
    pending: Boolean,
    onClick: () -> Unit,
) {
    val modifier = Modifier
        .heightIn(min = 48.dp)
        .semantics { stateDescription = if (followed) "已关注" else "未关注" }
    val contentPadding = PaddingValues(horizontal = 12.dp)
    if (followed) {
        OutlinedButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            enabled = !pending,
            modifier = modifier,
            contentPadding = contentPadding,
        ) {
            Text(text = "已关注", style = MaterialTheme.typography.labelLargeEmphasized)
        }
    } else {
        FilledTonalButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            enabled = !pending,
            modifier = modifier,
            contentPadding = contentPadding,
        ) {
            Text(text = "关注", style = MaterialTheme.typography.labelLargeEmphasized)
        }
    }
}

@Composable
private fun DynamicItemBody(
    item: DynamicItem,
    nowSec: Long,
    depth: Int,
    onVideoClick: (String) -> Unit,
    onImageClick: (String) -> Unit,
) {
    when (item) {
        is DynamicItem.Video -> Column {
            if (item.content.isNotBlank()) {
                ExpandableRichText(text = item.content, collapsedMaxLines = if (depth > 0) 3 else 6)
                Spacer(Modifier.height(8.dp))
            }
            DynamicVideoBlock(video = item.video, depth = depth, onVideoClick = onVideoClick)
        }

        is DynamicItem.ImageText -> Column {
            val title = item.title
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
            }
            if (item.content.isNotBlank()) {
                ExpandableRichText(text = item.content, collapsedMaxLines = if (depth > 0) 3 else 6)
            }
            if (item.images.isNotEmpty()) {
                if (item.content.isNotBlank()) Spacer(Modifier.height(8.dp))
                val images = if (depth > 0) displayedImages(item.images).take(3) else item.images
                DynamicImageGrid(
                    images = images,
                    onImageClick = onImageClick,
                    contentInset = if (depth > 0) DynamicContentNestedInset else 0.dp,
                )
            }
        }

        is DynamicItem.Text -> ExpandableRichText(
            text = item.content,
            collapsedMaxLines = if (depth > 0) 4 else 6,
        )

        is DynamicItem.Forward -> Column {
            if (item.content.isNotBlank()) {
                ExpandableRichText(text = item.content, collapsedMaxLines = if (depth > 0) 3 else 6)
                Spacer(Modifier.height(8.dp))
            }
            ForwardQuote(
                original = item.original,
                unavailable = item.originalUnavailable,
                nowSec = nowSec,
                depth = depth,
                onVideoClick = onVideoClick,
                onImageClick = onImageClick,
            )
        }

        is DynamicItem.Article -> ArticleBlock(item = item, depth = depth)

        is DynamicItem.Unknown -> UnknownBlock()
    }
}

@Composable
private fun DynamicVideoBlock(
    video: VideoSummary,
    depth: Int,
    onVideoClick: (String) -> Unit,
) {
    val targetInset = if (depth > 0) {
        DynamicContentNestedInset + DynamicContentNestedInset
    } else {
        DynamicContentNestedInset
    }
    val enabled = video.bvid.isNotBlank()
    BilumeCard(
        onClick = { if (enabled) onVideoClick(video.bvid) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentPadding = PaddingValues(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f),
        ) {
            DynamicRemoteImage(
                url = video.coverUrl,
                targetWidth = dynamicContentWidth(extraInset = targetInset),
                modifier = Modifier.matchParentSize(),
                shape = MaterialTheme.shapes.medium,
                coverBucket = true,
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Text(
                    text = "视频",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (video.durationSec > 0L) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                ) {
                    Text(
                        text = formatDuration(video.durationSec),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                        ),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = video.title.ifBlank { "无标题" },
            style = MaterialTheme.typography.titleMediumEmphasized,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = video.up.name.ifBlank { "未知 UP" },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${formatCount(video.stat.viewCount)} 播放",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ForwardQuote(
    original: DynamicItem?,
    unavailable: Boolean,
    nowSec: Long,
    depth: Int,
    onVideoClick: (String) -> Unit,
    onImageClick: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            when {
                unavailable || original == null -> Text(
                    text = "原动态已删除或不可见",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                depth >= 2 -> Text(
                    text = "转发内容已折叠",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        UserAvatar(
                            url = original.author.avatarUrl,
                            name = original.author.name,
                            size = 24.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = original.author.name.ifBlank { "未知用户" },
                                style = MaterialTheme.typography.titleSmallEmphasized,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = formatRelativeTime(original.publishedAtSec, nowSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    DynamicItemBody(
                        item = original,
                        nowSec = nowSec,
                        depth = depth + 1,
                        onVideoClick = onVideoClick,
                        onImageClick = onImageClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArticleBlock(item: DynamicItem.Article, depth: Int) {
    val targetInset = if (depth > 0) {
        DynamicContentNestedInset + DynamicContentNestedInset
    } else {
        DynamicContentNestedInset
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            val coverUrl = item.coverUrl
            if (!coverUrl.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 10f),
                ) {
                    DynamicRemoteImage(
                        url = coverUrl,
                        targetWidth = dynamicContentWidth(extraInset = targetInset),
                        modifier = Modifier.matchParentSize(),
                        shape = MaterialTheme.shapes.medium,
                        coverBucket = true,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = item.title.ifBlank { "文章" },
                style = MaterialTheme.typography.titleMediumEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.summary.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun UnknownBlock() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BilumeIcon(
                icon = BilumeIcons.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "暂不支持展示这条动态",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DynamicActionBar(
    card: DynamicCardUi,
    onCommentClick: (String) -> Unit,
    onLikeClick: () -> Unit,
    onForwardClick: () -> Unit,
) {
    val item = card.item
    val bvid = (item as? DynamicItem.Video)?.video?.bvid?.takeIf { it.isNotBlank() }
    val stats = card.stats
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        ActionCount(
            icon = BilumeIcons.Comment,
            count = stats.commentCount,
            label = "评论",
            onClick = bvid?.let { id -> { onCommentClick(id) } },
        )
        if (bvid != null) {
            ActionCount(
                icon = BilumeIcons.ThumbUp,
                count = stats.likeCount,
                label = "点赞",
                selected = stats.liked,
                enabled = !card.likePending,
                stateDescription = if (stats.liked) "已点赞" else "未点赞",
                onClick = onLikeClick,
            )
            ActionCount(
                icon = BilumeIcons.Share,
                count = stats.forwardCount,
                label = "转发",
                selected = stats.forwarded,
                enabled = !card.forwardPending,
                stateDescription = if (stats.forwarded) "已转发" else "未转发",
                onClick = onForwardClick,
            )
        } else {
            ActionCount(
                icon = BilumeIcons.ThumbUp,
                count = stats.likeCount,
                label = "点赞",
                selected = stats.liked,
                onClick = null,
            )
            ActionCount(
                icon = BilumeIcons.Share,
                count = stats.forwardCount,
                label = "转发",
                selected = stats.forwarded,
                onClick = null,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionCount(
    icon: ImageVector,
    count: Int,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    stateDescription: String? = null,
    onClick: (() -> Unit)?,
) {
    val countText = formatCount(count.toLong())
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    if (onClick == null) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BilumeIcon(
                icon = icon,
                contentDescription = label,
                tint = contentColor,
            )
            Text(
                text = countText,
                style = MaterialTheme.typography.labelMediumEmphasized.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = contentColor,
            )
        }
    } else {
        TextButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            enabled = enabled,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics {
                    if (stateDescription != null) this.stateDescription = stateDescription
                },
            colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            BilumeIcon(
                icon = icon,
                contentDescription = label,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = countText,
                style = MaterialTheme.typography.labelMediumEmphasized.copy(
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}
