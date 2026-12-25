package app.bilume.feature.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeCircularWavyProgressIndicator
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumePaneSheet
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.bilumeAnimateItem
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.model.Comment
import app.bilume.core.model.Reply

/**
 * Legacy comment pane retained for callers that explicitly open comments as a secondary panel.
 * The primary video page embeds the same list and composer through [VideoCommentsPage].
 */
@Composable
fun VideoCommentSheet(
    state: CommentSheetUiState,
    isLoggedIn: Boolean,
    onDismiss: () -> Unit,
    onSortChange: (VideoCommentSort) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onLike: (Comment) -> Unit,
    onDislike: (Comment) -> Unit,
    onReplyTarget: (Comment?) -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    upAuthorMid: Long? = null,
    isWide: Boolean = false,
    onOpenReplies: ((Comment) -> Unit)? = null,
) {
    BilumePaneSheet(
        isWide = isWide,
        onDismissRequest = onDismiss,
        modifier = modifier,
        requiresFullExpansion = true,
        title = {
            Text(
                text = "评论",
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        headerTrailing = {
            BilumeIconButton(
                icon = BilumeIcons.Close,
                contentDescription = "关闭评论",
                onClick = onDismiss,
            )
        },
        subheader = {
            Row(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CommentSortToggle(
                    label = "热门",
                    selected = state.sort == VideoCommentSort.Hot,
                    onClick = { onSortChange(VideoCommentSort.Hot) },
                )
                CommentSortToggle(
                    label = "最新",
                    selected = state.sort == VideoCommentSort.Latest,
                    onClick = { onSortChange(VideoCommentSort.Latest) },
                )
            }
        },
        footer = {
            CommentComposer(
                state = state,
                isLoggedIn = isLoggedIn,
                onDraftChange = onDraftChange,
                onSend = onSend,
                onReplyTarget = onReplyTarget,
                onLogin = onLogin,
            )
        },
    ) {
        CommentListPane(
            state = state,
            upAuthorMid = upAuthorMid,
            onSortChange = onSortChange,
            onRefresh = onRefresh,
            onLoadMore = onLoadMore,
            onLike = onLike,
            onDislike = onDislike,
            onReplyTarget = onReplyTarget,
            onOpenReplies = onOpenReplies,
            onDismiss = onDismiss,
            listState = rememberLazyListState(),
            includeHeader = false,
        )
    }
}

/** Embedded comments page used by the video detail pager. */
@Composable
fun VideoCommentsPage(
    state: CommentSheetUiState,
    isLoggedIn: Boolean,
    upAuthorMid: Long?,
    onSortChange: (VideoCommentSort) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onLike: (Comment) -> Unit,
    onDislike: (Comment) -> Unit,
    onReplyTarget: (Comment?) -> Unit,
    onLogin: () -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    onOpenReplies: ((Comment) -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        CommentListPane(
            state = state,
            upAuthorMid = upAuthorMid,
            onSortChange = onSortChange,
            onRefresh = onRefresh,
            onLoadMore = onLoadMore,
            onLike = onLike,
            onDislike = onDislike,
            onReplyTarget = onReplyTarget,
            onOpenReplies = onOpenReplies,
            onDismiss = onDismiss,
            listState = listState,
            modifier = Modifier.weight(1f),
            showTitle = false,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            CommentComposer(
                state = state,
                isLoggedIn = isLoggedIn,
                onDraftChange = onDraftChange,
                onSend = onSend,
                onReplyTarget = onReplyTarget,
                onLogin = onLogin,
            )
        }
    }
}

@Composable
private fun CommentListPane(
    state: CommentSheetUiState,
    upAuthorMid: Long?,
    onSortChange: (VideoCommentSort) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onLike: (Comment) -> Unit,
    onDislike: (Comment) -> Unit,
    onReplyTarget: (Comment?) -> Unit,
    onOpenReplies: ((Comment) -> Unit)?,
    onDismiss: (() -> Unit)?,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    includeHeader: Boolean = true,
    showTitle: Boolean = true,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (includeHeader) {
            CommentSheetHeader(
                sort = state.sort,
                onSortChange = onSortChange,
                onDismiss = onDismiss,
                showTitle = showTitle,
            )
        }
        when {
            state.refreshing && state.items.isEmpty() -> {
                BilumeStateMessage(
                    state = BilumeState.Loading,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
            state.items.isEmpty() && state.refreshError != null -> {
                BilumeStateMessage(
                    state = state.refreshError.toBilumeState(canRetry = true),
                    onRetry = onRefresh,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
            state.initialized && state.items.isEmpty() -> {
                BilumeStateMessage(
                    state = BilumeState.Empty(
                        title = "还没有评论",
                        description = "来说两句吧",
                        icon = BilumeIcons.Chat,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.refreshError != null) {
                        item(key = "refresh-error", contentType = "error") {
                            BilumeStateMessage(
                                state = state.refreshError.toBilumeState(canRetry = true),
                                onRetry = onRefresh,
                            )
                        }
                    }
                    items(
                        items = state.items,
                        key = { it.rpid },
                        contentType = { "comment" },
                    ) { comment ->
                        VideoCommentRow(
                            comment = comment,
                            onLike = onLike,
                            onDislike = onDislike,
                            onReply = { onReplyTarget(comment) },
                            onOpenReplies = onOpenReplies,
                            modifier = bilumeAnimateItem(),
                            showReplies = true,
                            maxContentLines = 6,
                            upAuthorMid = upAuthorMid,
                        )
                    }
                    item(key = "load-more", contentType = "footer") {
                        CommentLoadMoreFooter(
                            loadingMore = state.loadingMore,
                            loadMoreError = state.loadMoreError?.description,
                            end = state.end,
                            itemCount = state.items.size,
                            onLoadMore = onLoadMore,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentSheetHeader(
    sort: VideoCommentSort,
    onSortChange: (VideoCommentSort) -> Unit,
    onDismiss: (() -> Unit)?,
    showTitle: Boolean = true,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
    ) {
        if (showTitle) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "评论",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (onDismiss != null) {
                    BilumeIconButton(
                        icon = BilumeIcons.Close,
                        contentDescription = "关闭评论",
                        onClick = onDismiss,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CommentSortToggle(
                label = "热门",
                selected = sort == VideoCommentSort.Hot,
                onClick = { onSortChange(VideoCommentSort.Hot) },
            )
            CommentSortToggle(
                label = "最新",
                selected = sort == VideoCommentSort.Latest,
                onClick = { onSortChange(VideoCommentSort.Latest) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CommentSortToggle(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ToggleButton(
        checked = selected,
        onCheckedChange = { checked -> if (checked) onClick() },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .bilumeFocusBorder(MaterialTheme.shapes.medium)
            .semantics {
                role = Role.RadioButton
                contentDescription = "按$label 排序"
            },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLargeEmphasized,
        )
    }
}

@Composable
private fun CommentLoadMoreFooter(
    loadingMore: Boolean,
    loadMoreError: String?,
    end: Boolean,
    itemCount: Int,
    onLoadMore: () -> Unit,
) {
    if (end) return
    if (loadingMore) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "正在加载更多"
                    liveRegion = LiveRegionMode.Polite
                },
            horizontalArrangement = Arrangement.Center,
        ) {
            BilumeCircularWavyProgressIndicator(
                modifier = Modifier.size(32.dp),
            )
        }
    } else if (loadMoreError != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            TextButton(
                onClick = onLoadMore,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .bilumeFocusBorder(MaterialTheme.shapes.medium)
                    .semantics { contentDescription = "加载更多评论失败，点击重试" },
            ) {
                Text(
                    text = "加载失败，点击重试",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        }
    } else {
        LaunchedEffect(itemCount) { onLoadMore() }
    }
}

@Composable
private fun CommentComposer(
    state: CommentSheetUiState,
    isLoggedIn: Boolean,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onReplyTarget: (Comment?) -> Unit,
    onLogin: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val replyTarget = state.replyTarget
        if (replyTarget != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "回复 @${replyTarget.author.name}",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onReplyTarget(null) },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.medium)
                        .semantics { contentDescription = "取消回复" },
                ) {
                    Text(
                        text = "取消回复",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
        }
        OutlinedTextField(
            value = state.draft,
            onValueChange = onDraftChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.sending,
            shape = MaterialTheme.shapes.extraLarge,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            placeholder = {
                Text(
                    text = when {
                        !isLoggedIn -> "登录后发表评论"
                        replyTarget != null -> "回复 @${replyTarget.author.name}"
                        else -> "发一条友善的评论"
                    },
                )
            },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(
                onSend = {
                    if (state.draft.isNotBlank() && !state.sending) {
                        if (isLoggedIn) onSend() else onLogin()
                    }
                },
            ),
        )
        val error = state.sendError
        if (error != null) {
            Text(
                text = error.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            if (!isLoggedIn) {
                BilumeButton(
                    text = "登录后评论",
                    onClick = onLogin,
                    style = BilumeButtonStyle.Primary,
                    icon = BilumeIcons.AccountCircle,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            } else {
                CommentSendButton(
                    sending = state.sending,
                    enabled = state.draft.isNotBlank() && !state.sending,
                    onClick = onSend,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CommentSendButton(
    sending: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .bilumeFocusBorder(ButtonDefaults.shape),
    ) {
        if (sending) {
            BilumeCircularWavyProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = LocalContentColor.current,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "发送中…",
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        } else {
            BilumeIcon(
                icon = BilumeIcons.Send,
                contentDescription = null,
                size = 18.dp,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "发送",
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        }
    }
}


/**
 * 完整回复线程面板：根评论 + 楼中楼分页列表 + 回复输入框。
 *
 * 复用原生 [BilumePaneSheet]；宽屏时由 Panesheet 居中约束宽度，平板不铺满整行。
 */
@Composable
fun VideoReplyThreadSheet(
    state: ReplyThreadUiState,
    isLoggedIn: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onLike: (Reply) -> Unit,
    onDislike: (Reply) -> Unit,
    onReplyTarget: (Reply?) -> Unit,
    onRootLike: (Comment) -> Unit,
    onRootDislike: (Comment) -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    upAuthorMid: Long? = null,
    isWide: Boolean = false,
) {
    BilumePaneSheet(
        isWide = isWide,
        onDismissRequest = onDismiss,
        modifier = modifier,
        requiresFullExpansion = true,
        title = {
            Text(
                text = "回复",
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        headerTrailing = {
            BilumeIconButton(
                icon = BilumeIcons.Close,
                contentDescription = "关闭回复",
                onClick = onDismiss,
            )
        },
        footer = {
            ReplyComposer(
                state = state,
                isLoggedIn = isLoggedIn,
                onDraftChange = onDraftChange,
                onSend = onSend,
                onReplyTarget = onReplyTarget,
                onLogin = onLogin,
            )
        },
    ) {
        ReplyThreadPane(
            state = state,
            upAuthorMid = upAuthorMid,
            onRefresh = onRefresh,
            onLoadMore = onLoadMore,
            onLike = onLike,
            onDislike = onDislike,
            onReplyTarget = onReplyTarget,
            onRootLike = onRootLike,
            onRootDislike = onRootDislike,
        )
    }
}

@Composable
private fun ReplyThreadPane(
    state: ReplyThreadUiState,
    upAuthorMid: Long?,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onLike: (Reply) -> Unit,
    onDislike: (Reply) -> Unit,
    onReplyTarget: (Reply?) -> Unit,
    onRootLike: (Comment) -> Unit,
    onRootDislike: (Comment) -> Unit,
) {
    val nowSec = remember { System.currentTimeMillis() / 1000L }
    val listState = rememberLazyListState()
    Column(modifier = Modifier.fillMaxWidth()) {
        VideoCommentRow(
            comment = state.root,
            onLike = onRootLike,
            onDislike = onRootDislike,
            onReply = null,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            showReplies = false,
            maxContentLines = 10,
            isUpAuthor = upAuthorMid != null && state.root.author.mid == upAuthorMid,
        )
        when {
            state.refreshing && state.replies.isEmpty() -> {
                BilumeStateMessage(
                    state = BilumeState.Loading,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
            state.replies.isEmpty() && state.refreshError != null -> {
                BilumeStateMessage(
                    state = state.refreshError.toBilumeState(canRetry = true),
                    onRetry = onRefresh,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
            state.initialized && state.replies.isEmpty() -> {
                BilumeStateMessage(
                    state = BilumeState.Empty(
                        title = "还没有回复",
                        description = "来抢沙发吧",
                        icon = BilumeIcons.Chat,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (state.refreshError != null) {
                        item(key = "reply-refresh-error", contentType = "error") {
                            BilumeStateMessage(
                                state = state.refreshError.toBilumeState(canRetry = true),
                                onRetry = onRefresh,
                            )
                        }
                    }
                    items(
                        items = state.replies,
                        key = { it.rpid },
                        contentType = { "reply" },
                    ) { reply ->
                        ReplyRow(
                            reply = reply,
                            nowSec = nowSec,
                            onLike = onLike,
                            onDislike = onDislike,
                            onReply = { onReplyTarget(reply) },
                            modifier = bilumeAnimateItem(),
                            maxLines = 6,
                            isUpAuthor = upAuthorMid != null && reply.author.mid == upAuthorMid,
                        )
                    }
                    item(key = "reply-load-more", contentType = "footer") {
                        CommentLoadMoreFooter(
                            loadingMore = state.loadingMore,
                            loadMoreError = state.loadMoreError?.description,
                            end = state.end,
                            itemCount = state.replies.size,
                            onLoadMore = onLoadMore,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplyComposer(
    state: ReplyThreadUiState,
    isLoggedIn: Boolean,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onReplyTarget: (Reply?) -> Unit,
    onLogin: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val target = state.replyTarget
        if (target != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "回复 @${target.author.name}",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onReplyTarget(null) },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.medium)
                        .semantics { contentDescription = "取消回复" },
                ) {
                    Text(
                        text = "取消回复",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
        }
        OutlinedTextField(
            value = state.draft,
            onValueChange = onDraftChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.sending,
            shape = MaterialTheme.shapes.extraLarge,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            placeholder = {
                Text(
                    text = when {
                        !isLoggedIn -> "登录后回复"
                        target != null -> "回复 @${target.author.name}"
                        else -> "回复 @${state.root.author.name}"
                    },
                )
            },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(
                onSend = {
                    if (state.draft.isNotBlank() && !state.sending) {
                        if (isLoggedIn) onSend() else onLogin()
                    }
                },
            ),
        )
        val error = state.sendError
        if (error != null) {
            Text(
                text = error.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            if (!isLoggedIn) {
                BilumeButton(
                    text = "登录后回复",
                    onClick = onLogin,
                    style = BilumeButtonStyle.Primary,
                    icon = BilumeIcons.AccountCircle,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            } else {
                CommentSendButton(
                    sending = state.sending,
                    enabled = state.draft.isNotBlank() && !state.sending,
                    onClick = onSend,
                )
            }
        }
    }
}
