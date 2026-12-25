package app.bilume.feature.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.common.formatCount
import app.bilume.core.common.formatRelativeTime
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.model.Comment
import app.bilume.core.model.Reply
import app.bilume.core.ui.UserAvatar

/**
 * 单条根评论：头像、昵称、时间、正文（文字/表情/图片/链接）、点赞与点踩。
 *
 * 默认最多预览 3 条回复并显示“共 N 条回复/查看全部”；[onOpenReplies] 打开完整回复线程面板。
 * 按钮均满足 48dp 触摸目标，状态通过图标、颜色与语义同时表达。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoCommentRow(
    comment: Comment,
    onLike: (Comment) -> Unit,
    modifier: Modifier = Modifier,
    onReply: ((Comment) -> Unit)? = null,
    onDislike: (Comment) -> Unit = {},
    onOpenReplies: ((Comment) -> Unit)? = null,
    showReplies: Boolean = false,
    maxContentLines: Int = 6,
    isUpAuthor: Boolean = false,
    upAuthorMid: Long? = null,
) {
    val nowSec = remember { System.currentTimeMillis() / 1000L }
    var expanded by rememberSaveable(comment.rpid) { mutableStateOf(false) }
    var canExpand by remember(comment.rpid) { mutableStateOf(false) }
    val collapsedLines = maxContentLines.coerceAtLeast(1)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            UserAvatar(
                url = comment.author.avatarUrl,
                name = comment.author.name,
                size = 36.dp,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = comment.author.name.ifBlank { "我" },
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isUpAuthor || (upAuthorMid != null && comment.author.mid == upAuthorMid)) {
                    Spacer(Modifier.width(8.dp))
                    CommentTonalLabel(
                        text = "UP",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                if (comment.isPinned) {
                    Spacer(Modifier.width(8.dp))
                    CommentTonalLabel(
                        text = "置顶",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (comment.rpid < 0L) "发送中…" else formatRelativeTime(comment.createdAtSec, nowSec),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            CommentBody(
                content = comment.content,
                images = comment.images,
                emotes = comment.emotes,
                textStyle = MaterialTheme.typography.bodyMedium,
                textColor = MaterialTheme.colorScheme.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (!expanded && result.hasVisualOverflow && !canExpand) {
                        canExpand = true
                    }
                },
            )
            if (canExpand || expanded) {
                TextButton(
                    onClick = { expanded = !expanded },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.medium)
                        .semantics {
                            contentDescription = if (expanded) "收起评论" else "展开评论"
                        },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (expanded) "收起" else "展开",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
            if (showReplies && (comment.replies.isNotEmpty() || comment.replyCount > 0)) {
                val total = maxOf(comment.replyCount, comment.replies.size)
                val preview = comment.replies.take(REPLY_PREVIEW_LIMIT)
                if (preview.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        preview.forEach { reply ->
                            ReplyRow(
                                reply = reply,
                                nowSec = nowSec,
                                isUpAuthor = upAuthorMid != null && reply.author.mid == upAuthorMid,
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "共 ${formatCount(total.toLong())} 条回复",
                        style = MaterialTheme.typography.labelMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onOpenReplies != null) {
                        val allShown = total <= preview.size
                        TextButton(
                            onClick = { onOpenReplies(comment) },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .bilumeFocusBorder(MaterialTheme.shapes.medium)
                                .semantics {
                                    contentDescription = if (allShown) {
                                        "查看 ${total} 条回复"
                                    } else {
                                        "查看全部 ${total} 条回复"
                                    }
                                },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (allShown) "查看回复" else "查看全部",
                                style = MaterialTheme.typography.labelLargeEmphasized,
                            )
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ReactionToggleButton(
                    active = comment.liked,
                    icon = BilumeIcons.ThumbUp,
                    count = comment.likeCount,
                    activeDescription = "取消点赞，当前 ${comment.likeCount} 赞",
                    inactiveDescription = "点赞，当前 ${comment.likeCount} 赞",
                    nextActive = !comment.liked,
                    onClick = { onLike(comment) },
                )
                ReactionToggleButton(
                    active = comment.disliked,
                    icon = BilumeIcons.ThumbDown,
                    count = 0,
                    activeDescription = "取消点踩",
                    inactiveDescription = "点踩",
                    nextActive = !comment.disliked,
                    onClick = { onDislike(comment) },
                    showCount = false,
                )
                Spacer(Modifier.weight(1f))
                if (onReply != null) {
                    TextButton(
                        onClick = { onReply(comment) },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .bilumeFocusBorder(MaterialTheme.shapes.medium)
                            .semantics { contentDescription = "回复 ${comment.author.name}" },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "回复",
                            style = MaterialTheme.typography.labelLargeEmphasized,
                        )
                    }
                }
            }
        }
    }
}

/** 根评论回复预览条数上限。 */
internal const val REPLY_PREVIEW_LIMIT = 3

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReactionToggleButton(
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    count: Int,
    activeDescription: String,
    inactiveDescription: String,
    nextActive: Boolean,
    onClick: () -> Unit,
    showCount: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    TextButton(
        onClick = {
            haptic.performHapticFeedback(if (nextActive) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onClick()
        },
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .bilumeFocusBorder(MaterialTheme.shapes.medium)
            .semantics {
                contentDescription = if (active) activeDescription else inactiveDescription
            },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) {
        BilumeIcon(
            icon = icon,
            contentDescription = null,
            size = 18.dp,
            tint = tint,
        )
        if (showCount) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = formatCount(count.toLong()),
                style = MaterialTheme.typography.labelMediumEmphasized,
                color = tint,
            )
        }
    }
}

@Composable
private fun CommentTonalLabel(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmallEmphasized,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1,
        )
    }
}

/**
 * 回复条目（预览与回复线程面板共用）。面板中传入互动回调后显示点赞/点踩/回复按钮。
 */
@Composable
internal fun ReplyRow(
    reply: Reply,
    nowSec: Long,
    modifier: Modifier = Modifier,
    onLike: ((Reply) -> Unit)? = null,
    onDislike: ((Reply) -> Unit)? = null,
    onReply: ((Reply) -> Unit)? = null,
    maxLines: Int = 3,
    isUpAuthor: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UserAvatar(
            url = reply.author.avatarUrl,
            name = reply.author.name,
            size = 24.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val target = reply.replyToName?.takeIf { it.isNotBlank() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = buildString {
                        append(reply.author.name.ifBlank { "我" })
                        if (target != null) append(" 回复 $target")
                    },
                    style = MaterialTheme.typography.labelMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isUpAuthor) {
                    Spacer(Modifier.width(8.dp))
                    CommentTonalLabel(
                        text = "UP",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            CommentBody(
                content = reply.content,
                images = reply.images,
                emotes = reply.emotes,
                textStyle = MaterialTheme.typography.bodySmall,
                textColor = MaterialTheme.colorScheme.onSurface,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (reply.rpid < 0L) "发送中…" else formatRelativeTime(reply.createdAtSec, nowSec),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onLike != null || onDislike != null || onReply != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (onLike != null) {
                        ReactionToggleButton(
                            active = reply.liked,
                            icon = BilumeIcons.ThumbUp,
                            count = reply.likeCount,
                            activeDescription = "取消回复点赞，当前 ${reply.likeCount} 赞",
                            inactiveDescription = "点赞回复，当前 ${reply.likeCount} 赞",
                            nextActive = !reply.liked,
                            onClick = { onLike(reply) },
                        )
                    }
                    if (onDislike != null) {
                        ReactionToggleButton(
                            active = reply.disliked,
                            icon = BilumeIcons.ThumbDown,
                            count = 0,
                            activeDescription = "取消回复点踩",
                            inactiveDescription = "点踩回复",
                            nextActive = !reply.disliked,
                            onClick = { onDislike(reply) },
                            showCount = false,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (onReply != null) {
                        TextButton(
                            onClick = { onReply(reply) },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .bilumeFocusBorder(MaterialTheme.shapes.medium)
                                .semantics { contentDescription = "回复 ${reply.author.name}" },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "回复",
                                style = MaterialTheme.typography.labelLargeEmphasized,
                            )
                        }
                    }
                }
            }
        }
    }
}
