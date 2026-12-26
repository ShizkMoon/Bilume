package app.bilume.feature.dynamic

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.common.formatCount
import app.bilume.core.common.formatDuration
import app.bilume.core.common.formatRelativeTime
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeFixedColors
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.model.CommentTarget
import app.bilume.core.model.DynamicItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoSummary
import app.bilume.core.ui.SemanticBadge
import app.bilume.core.ui.UserAvatar

/** Unified collapsed line count for dynamic body text (DESIGN.md long-form threshold). */
private const val DynamicCollapsedMaxLines: Int = 6

/** Compact author avatar inside a quoted dynamic; aligns with the standard 24dp icon grid size. */
private val DynamicQuotedAuthorAvatarSize = BilumeSpacing.Icon

/**
 * One followed-dynamic card.
 *
 * The feed keeps one container layer per item: a `surfaceContainerLow` card with the shared 16dp
 * shape. Embedded video, article and forwarded content are separated by media, indentation,
 * spacing and type weight rather than additional filled card containers.
 */
@Composable
internal fun DynamicCard(
    card: DynamicCardUi,
    nowSec: Long,
    onUserClick: (Long) -> Unit,
    onVideoClick: (String) -> Unit,
    onCommentClick: (CommentTarget) -> Unit,
    onLikeClick: (DynamicItem) -> Unit,
    onForwardClick: (DynamicItem) -> Unit,
    onFollowClick: (DynamicItem) -> Unit,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialFocusRequester: FocusRequester? = null,
    onArticleClick: (String) -> Unit = {},
    onLinkClick: ((String) -> Unit)? = null,
) {
    val item = card.item
    BilumeCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = PaddingValues(BilumeSpacing.CardPadding),
    ) {
        DynamicAuthorHeader(
            author = item.author,
            publishedAtSec = item.publishedAtSec,
            nowSec = nowSec,
            followed = card.authorFollowed,
            followPending = card.followPending,
            onUserClick = { onUserClick(item.author.mid) },
            onFollowClick = { onFollowClick(item) },
            initialFocusRequester = initialFocusRequester,
        )
        Spacer(Modifier.height(BilumeSpacing.ListItemGap))
        DynamicItemBody(
            item = item,
            nowSec = nowSec,
            depth = 0,
            onVideoClick = onVideoClick,
            onImageClick = onImageClick,
            onArticleClick = onArticleClick,
            onLinkClick = onLinkClick,
        )
        val target = item.commentTarget?.takeIf { it.validCommentTarget() }
        val hasForward = (item as? DynamicItem.Video)?.video?.bvid?.isNotBlank() == true
        if (target != null || hasForward) {
            Spacer(Modifier.height(BilumeSpacing.CompactGap))
            DynamicActionBar(
                card = card,
                onCommentClick = onCommentClick,
                onLikeClick = { onLikeClick(item) },
                onForwardClick = { onForwardClick(item) },
            )
        }
    }
}

/** Comment routes require a positive oid and type; invalid targets are not clickable. */
internal fun CommentTarget.validCommentTarget(): Boolean = oid > 0L && type > 0

@Composable
private fun DynamicAuthorHeader(
    author: UserSummary,
    publishedAtSec: Long,
    nowSec: Long,
    followed: Boolean,
    followPending: Boolean,
    onUserClick: () -> Unit,
    onFollowClick: () -> Unit,
    initialFocusRequester: FocusRequester?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val authorShape = MaterialTheme.shapes.medium
        val initialFocusModifier = initialFocusRequester?.let { requester ->
            Modifier.bilumeInitialFocus(requester)
        } ?: Modifier
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = BilumeSpacing.TouchTarget)
                .then(initialFocusModifier)
                .bilumeFocusBorder(authorShape)
                .clip(authorShape)
                .clickable(
                    enabled = author.mid > 0L,
                    onClickLabel = "查看用户主页",
                    role = Role.Button,
                    onClick = { if (author.mid > 0L) onUserClick() },
                )
                .semantics(mergeDescendants = true) {}
                .testTag("dynamic-author"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(
                url = author.avatarUrl,
                name = author.name,
                size = 40.dp,
            )
            Spacer(Modifier.width(BilumeSpacing.ListItemGap))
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
            Spacer(Modifier.width(BilumeSpacing.CompactGap))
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
        .heightIn(min = BilumeSpacing.TouchTarget)
        .bilumeFocusBorder(ButtonDefaults.shape)
        .testTag("dynamic-follow")
        .semantics { stateDescription = if (followed) "已关注" else "未关注" }
    val contentPadding = PaddingValues(horizontal = BilumeSpacing.ListItemGap)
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
    onArticleClick: (String) -> Unit,
    onLinkClick: ((String) -> Unit)? = null,
) {
    when (item) {
        is DynamicItem.Video -> Column {
            if (item.content.isNotBlank()) {
                ExpandableRichText(
                    text = item.content,
                    collapsedMaxLines = DynamicCollapsedMaxLines,
                    onLinkClick = onLinkClick,
                )
                Spacer(Modifier.height(BilumeSpacing.CompactGap))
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
                Spacer(Modifier.height(BilumeSpacing.FineGap))
            }
            if (item.content.isNotBlank()) {
                ExpandableRichText(
                    text = item.content,
                    collapsedMaxLines = DynamicCollapsedMaxLines,
                    onLinkClick = onLinkClick,
                )
            }
            if (item.images.isNotEmpty()) {
                if (item.content.isNotBlank()) Spacer(Modifier.height(BilumeSpacing.CompactGap))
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
            collapsedMaxLines = DynamicCollapsedMaxLines,
            onLinkClick = onLinkClick,
        )

        is DynamicItem.Forward -> Column {
            if (item.content.isNotBlank()) {
                ExpandableRichText(
                    text = item.content,
                    collapsedMaxLines = DynamicCollapsedMaxLines,
                    onLinkClick = onLinkClick,
                )
                Spacer(Modifier.height(BilumeSpacing.CompactGap))
            }
            ForwardQuote(
                original = item.original,
                unavailable = item.originalUnavailable,
                nowSec = nowSec,
                depth = depth,
                onVideoClick = onVideoClick,
                onImageClick = onImageClick,
                onArticleClick = onArticleClick,
                onLinkClick = onLinkClick,
            )
        }

        is DynamicItem.Article -> ArticleBlock(
            item = item,
            depth = depth,
            onArticleClick = onArticleClick,
        )

        is DynamicItem.Unknown -> UnknownBlock()
    }
}

@Composable
private fun DynamicVideoBlock(
    video: VideoSummary,
    depth: Int,
    onVideoClick: (String) -> Unit,
) {
    val targetInset = if (depth > 0) DynamicContentNestedInset else 0.dp
    val bvid = video.bvid.trim()
    val enabled = bvid.isNotEmpty()
    val blockShape = MaterialTheme.shapes.large
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bilumeFocusBorder(blockShape)
            .clip(blockShape)
            .clickable(
                enabled = enabled,
                onClickLabel = "打开视频",
                role = Role.Button,
                onClick = { if (bvid.isNotEmpty()) onVideoClick(bvid) },
            )
            .semantics(mergeDescendants = true) {}
            .testTag("dynamic-video"),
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
                    modifier = Modifier.padding(
                        horizontal = BilumeSpacing.CompactGap,
                        vertical = 2.dp,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (video.durationSec > 0L) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = BilumeFixedColors.DurationBadgeScrim,
                    contentColor = BilumeFixedColors.PlayerChrome,
                ) {
                    Text(
                        text = formatDuration(video.durationSec),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
        Spacer(Modifier.height(BilumeSpacing.CompactGap))
        Text(
            text = video.title.ifBlank { "无标题" },
            style = MaterialTheme.typography.titleMediumEmphasized,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(BilumeSpacing.FineGap))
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
            Spacer(Modifier.width(BilumeSpacing.CompactGap))
            Text(
                text = "${formatCount(video.stat.viewCount)} 播放",
                style = MaterialTheme.typography.labelMedium,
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
    onArticleClick: (String) -> Unit,
    onLinkClick: ((String) -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = BilumeSpacing.ListItemGap),
    ) {
        when {
            unavailable || original == null -> Text(
                text = "原动态已删除或不可见",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            depth >= 2 -> Text(
                text = "转发内容已折叠",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    UserAvatar(
                        url = original.author.avatarUrl,
                        name = original.author.name,
                        size = DynamicQuotedAuthorAvatarSize,
                    )
                    Spacer(Modifier.width(BilumeSpacing.CompactGap))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = original.author.name.ifBlank { "未知用户" },
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatRelativeTime(original.publishedAtSec, nowSec),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(BilumeSpacing.CompactGap))
                DynamicItemBody(
                    item = original,
                    nowSec = nowSec,
                    depth = depth + 1,
                    onVideoClick = onVideoClick,
                    onImageClick = onImageClick,
                    onArticleClick = onArticleClick,
                    onLinkClick = onLinkClick,
                )
            }
        }
    }
}

@Composable
private fun ArticleBlock(
    item: DynamicItem.Article,
    depth: Int,
    onArticleClick: (String) -> Unit,
) {
    val targetInset = if (depth > 0) DynamicContentNestedInset else 0.dp
    val articleUrl = item.url?.trim()?.takeIf { it.isNotEmpty() }
    val blockShape = MaterialTheme.shapes.large
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (articleUrl != null) {
                    Modifier
                        .testTag("dynamic-article")
                        .bilumeFocusBorder(blockShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.Button,
                        ) { onArticleClick(articleUrl) }
                } else {
                    Modifier
                },
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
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
                Spacer(Modifier.height(BilumeSpacing.CompactGap))
            }
            Text(
                text = item.title.ifBlank { "文章" },
                style = MaterialTheme.typography.titleMediumEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.summary.isNotBlank()) {
                Spacer(Modifier.height(BilumeSpacing.FineGap))
                Text(
                    text = item.summary,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (articleUrl != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(blockShape)
                    .indication(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                    ),
            )
        }
    }
}

@Composable
private fun UnknownBlock() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BilumeIcon(
            icon = BilumeIcons.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(BilumeSpacing.CompactGap))
        Text(
            text = "暂不支持展示这条动态",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DynamicActionBar(
    card: DynamicCardUi,
    onCommentClick: (CommentTarget) -> Unit,
    onLikeClick: () -> Unit,
    onForwardClick: () -> Unit,
) {
    val item = card.item
    val target = item.commentTarget?.takeIf { it.validCommentTarget() }
    val hasForward = (item as? DynamicItem.Video)?.video?.bvid?.isNotBlank() == true
    if (target == null && !hasForward) return
    val stats = card.stats
    Row(modifier = Modifier.fillMaxWidth()) {
        if (target != null) {
            ActionTextButton(
                icon = BilumeIcons.Comment,
                count = stats.commentCount,
                label = "评论",
                onClick = { onCommentClick(target) },
                modifier = Modifier.weight(1f).testTag("dynamic-comment"),
            )
        }
        ActionToggleButton(
            icon = BilumeIcons.ThumbUp,
            count = stats.likeCount,
            label = "点赞",
            checked = stats.liked,
            enabled = !card.likePending,
            stateDescription = if (stats.liked) "已点赞" else "未点赞",
            onClick = onLikeClick,
            modifier = Modifier.weight(1f).testTag("dynamic-like"),
        )
        if (hasForward) {
            ActionToggleButton(
                icon = BilumeIcons.Share,
                count = stats.forwardCount,
                label = "转发",
                checked = stats.forwarded,
                enabled = !card.forwardPending,
                stateDescription = if (stats.forwarded) "已转发" else "未转发",
                onClick = onForwardClick,
                modifier = Modifier.weight(1f).testTag("dynamic-forward"),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionTextButton(
    icon: ImageVector,
    count: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = modifier
            .heightIn(min = BilumeSpacing.TouchTarget)
            .bilumeFocusBorder(ButtonDefaults.shape),
        colors = ButtonDefaults.textButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(horizontal = BilumeSpacing.CompactGap),
    ) {
        ActionButtonContent(icon = icon, count = count, label = label)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionToggleButton(
    icon: ImageVector,
    count: Int,
    label: String,
    checked: Boolean,
    enabled: Boolean,
    stateDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shapes = ToggleButtonDefaults.shapesFor(ToggleButtonDefaults.size)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focusShape = when {
        pressed -> shapes.pressedShape
        checked -> shapes.checkedShape
        else -> shapes.shape
    }
    ToggleButton(
        checked = checked,
        onCheckedChange = { onClick() },
        enabled = enabled,
        shapes = shapes,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = BilumeSpacing.TouchTarget)
            .bilumeFocusBorder(focusShape)
            .semantics { this.stateDescription = stateDescription },
        colors = ToggleButtonDefaults.colors(
            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        contentPadding = PaddingValues(horizontal = BilumeSpacing.CompactGap),
    ) {
        ActionButtonContent(icon = icon, count = count, label = label)
    }
}

@Composable
private fun ActionButtonContent(
    icon: ImageVector,
    count: Int,
    label: String,
) {
    BilumeIcon(
        icon = icon,
        contentDescription = label,
    )
    Spacer(Modifier.width(BilumeSpacing.CompactGap))
    Text(
        text = formatCount(count.toLong()),
        style = MaterialTheme.typography.labelMediumEmphasized,
        maxLines = 1,
    )
}
