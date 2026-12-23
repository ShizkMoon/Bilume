package app.bilume.feature.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import app.bilume.core.ui.RichText
import app.bilume.core.ui.UserAvatar

/**
 * 单条评论：头像、昵称、时间、正文（RichText）、点赞与回复数。
 *
 * 预览列表与评论 BottomSheet 共用；[onReply] 非空时显示“回复”入口。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoCommentRow(
    comment: Comment,
    onLike: (Comment) -> Unit,
    modifier: Modifier = Modifier,
    onReply: ((Comment) -> Unit)? = null,
    showReplies: Boolean = false,
    maxContentLines: Int = 6,
    isUpAuthor: Boolean = false,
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
                    text = comment.author.name,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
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
                    text = formatRelativeTime(comment.createdAtSec, nowSec),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            RichText(
                text = comment.content,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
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
            if (showReplies && comment.replies.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    comment.replies.take(2).forEach { reply ->
                        ReplyRow(reply = reply, nowSec = nowSec)
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val liked = comment.liked
                TextButton(
                    onClick = { onLike(comment) },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.medium)
                        .semantics {
                            contentDescription = if (liked) {
                                "取消点赞，当前 ${comment.likeCount} 赞"
                            } else {
                                "点赞，当前 ${comment.likeCount} 赞"
                            }
                        },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    BilumeIcon(
                        icon = BilumeIcons.ThumbUp,
                        contentDescription = null,
                        size = 18.dp,
                        tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = formatCount(comment.likeCount.toLong()),
                        style = MaterialTheme.typography.labelMediumEmphasized,
                        color = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (comment.replyCount > 0) {
                    Text(
                        text = "回复 ${formatCount(comment.replyCount.toLong())}",
                        style = MaterialTheme.typography.labelMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onReply != null) {
                    Spacer(Modifier.weight(1f))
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

@Composable
private fun ReplyRow(reply: Reply, nowSec: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UserAvatar(
            url = reply.author.avatarUrl,
            name = reply.author.name,
            size = 24.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
            val target = reply.replyToName?.takeIf { it.isNotBlank() }
            Text(
                text = buildString {
                    append(reply.author.name)
                    if (target != null) append(" 回复 $target")
                },
                style = MaterialTheme.typography.labelMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            RichText(
                text = reply.content,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatRelativeTime(reply.createdAtSec, nowSec),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
