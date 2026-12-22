package app.bilume.feature.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.model.Comment

/**
 * 评论 BottomSheet：热门/最新排序、分页加载、点赞、发送评论与回复。
 *
 * 草稿与发送错误由 ViewModel 保留；关闭后重新打开仍在。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    onReplyTarget: (Comment?) -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge.copy(
            bottomStart = CornerSize(0.dp),
            bottomEnd = CornerSize(0.dp),
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f),
        ) {
            CommentSheetHeader(
                sort = state.sort,
                onSortChange = onSortChange,
                onDismiss = onDismiss,
            )
            if (state.refreshing && state.items.isEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BilumeLoading()
                }
            } else if (state.items.isEmpty() && state.refreshError != null) {
                CommentErrorBlock(
                    message = state.refreshError.title,
                    description = state.refreshError.description,
                    onRetry = onRefresh,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            } else if (state.initialized && state.items.isEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "还没有评论",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "来说两句吧",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.refreshError != null) {
                        item(key = "refresh-error", contentType = "error") {
                            CommentErrorBlock(
                                message = state.refreshError.title,
                                description = state.refreshError.description,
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
                            onReply = { onReplyTarget(comment) },
                            showReplies = true,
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
private fun CommentSheetHeader(
    sort: VideoCommentSort,
    onSortChange: (VideoCommentSort) -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
    ) {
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
            BilumeIconButton(
                icon = BilumeIcons.Close,
                contentDescription = "关闭评论",
                onClick = onDismiss,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            .semantics { contentDescription = "按$label 排序" },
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
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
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
private fun CommentErrorBlock(
    message: String,
    description: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BilumeButton(
            text = "重试",
            onClick = onRetry,
            style = app.bilume.core.designsystem.BilumeButtonStyle.Secondary,
            modifier = Modifier.heightIn(min = 48.dp),
        )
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
                    text = if (replyTarget != null) {
                        "回复 @${replyTarget.author.name}"
                    } else {
                        "发一条友善的评论"
                    },
                )
            },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(
                onSend = {
                    if (state.draft.isNotBlank() && !state.sending && isLoggedIn) onSend()
                },
            ),
        )
        val error = state.sendError
        if (error != null) {
            Text(
                text = error.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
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
                    style = app.bilume.core.designsystem.BilumeButtonStyle.Primary,
                    icon = BilumeIcons.AccountCircle,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            } else {
                BilumeButton(
                    text = if (state.sending) "发送中…" else "发送",
                    onClick = onSend,
                    enabled = state.draft.isNotBlank() && !state.sending,
                    style = app.bilume.core.designsystem.BilumeButtonStyle.Primary,
                    icon = BilumeIcons.Send,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
}
