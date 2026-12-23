package app.bilume.feature.messages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.auth.AuthState
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMediumFlexibleTopAppBar
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.model.MessageState
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import kotlinx.coroutines.flow.StateFlow

/** 会话详情交互回调集合。 */
@Stable
internal class MessageThreadActions(
    val onDraftChange: (String) -> Unit = {},
    val onSend: () -> Unit = {},
    val onRetryLoad: () -> Unit = {},
    val onRetryMessage: (String) -> Unit = {},
    val onDiscardMessage: (String) -> Unit = {},
)

/**
 * 会话详情页公开入口：由调用方提供 [MessageRepository]、会话标识与登录态。
 *
 * @param repository 私信仓库。
 * @param sessionId 会话标识；为 null/空白时展示“未选择会话”。注意导航路由
 *   `MessageThreadRoute.sessionId` 与仓库均使用 String sessionId。
 * @param authState 全局登录态。
 * @param onBack 返回回调。
 * @param onLogin 登录引导回调。
 * @param modifier 页面布局修饰符。
 * @param peerName 可选会话对方昵称，用作标题；缺失时标题显示“私信”。
 */
@Composable
fun MessageThreadScreen(
    repository: MessageRepository,
    sessionId: String?,
    authState: StateFlow<AuthState>,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    peerName: String? = null,
) {
    val viewModel: MessageThreadViewModel = viewModel(
        factory = MessageThreadViewModel.factory(
            repository = repository,
            authState = authState,
            initialSessionId = sessionId,
            initialPeerName = peerName,
        ),
    )
    MessageThreadScreen(
        viewModel = viewModel,
        onBack = onBack,
        onLogin = onLogin,
        modifier = modifier,
    )
}

/** 会话详情页公开入口：由调用方提供 [MessageThreadViewModel]，便于预览与测试。 */
@Composable
fun MessageThreadScreen(
    viewModel: MessageThreadViewModel,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val actions = remember(viewModel) {
        MessageThreadActions(
            onDraftChange = viewModel::onDraftChange,
            onSend = viewModel::onSend,
            onRetryLoad = viewModel::retryLoad,
            onRetryMessage = viewModel::retryMessage,
            onDiscardMessage = viewModel::discardMessage,
        )
    }
    MessageThreadScreenContent(
        state = state,
        actions = actions,
        onBack = onBack,
        onLogin = onLogin,
        modifier = modifier,
    )
}

@Composable
internal fun MessageThreadScreenContent(
    state: MessageThreadUiState,
    modifier: Modifier = Modifier,
    actions: MessageThreadActions = MessageThreadActions(),
    onBack: () -> Unit = {},
    onLogin: () -> Unit = {},
) {
    val widthClass = currentBilumeWidthClass
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            BilumeMediumFlexibleTopAppBar(
                title = state.peerName ?: "私信",
                onNavigationClick = onBack,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            MessageThreadBody(
                state = state,
                actions = actions,
                onLogin = onLogin,
                horizontalPadding = widthClass.horizontalPadding,
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize(),
            )
        }
    }
}

/** 两栏布局右侧的会话面板：顶部对方昵称 + 消息区 + 输入区。 */
@Composable
internal fun MessageThreadPane(
    state: MessageThreadUiState,
    actions: MessageThreadActions,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = state.peerName ?: "私信",
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = BilumeSpacing.ListItemGap, bottom = 4.dp),
        )
        MessageThreadBody(
            state = state,
            actions = actions,
            onLogin = onLogin,
            horizontalPadding = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
    }
}

@Composable
internal fun MessageThreadBody(
    state: MessageThreadUiState,
    actions: MessageThreadActions,
    onLogin: () -> Unit,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    when (val content = state.content) {
        MessageThreadContent.Loading -> StatusPage(
            state = StatusPageState.Loading,
            modifier = modifier.fillMaxSize(),
        )

        MessageThreadContent.NoSession -> StatusPage(
            state = StatusPageState.Empty(
                title = "未选择会话",
                description = "从会话列表选择会话后查看消息",
                icon = BilumeIcons.Chat,
            ),
            modifier = modifier.fillMaxSize(),
        )

        MessageThreadContent.LoggedOut -> LoginRequiredState(
            onLogin = onLogin,
            modifier = modifier.fillMaxSize(),
        )

        MessageThreadContent.GateUnavailable -> ThreadWithComposer(
            state = state,
            actions = actions,
            horizontalPadding = horizontalPadding,
            modifier = modifier,
        ) {
            StatusPage(
                state = StatusPageState.Error(
                    title = MSG_GATE_TITLE,
                    description = MSG_GATE_DESCRIPTION,
                    canRetry = true,
                ),
                onRetry = actions.onRetryLoad,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }

        is MessageThreadContent.Error -> ThreadWithComposer(
            state = state,
            actions = actions,
            horizontalPadding = horizontalPadding,
            modifier = modifier,
        ) {
            StatusPage(
                state = content.message.toThreadStatusState(),
                onRetry = if (content.message.canRetry) actions.onRetryLoad else null,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }

        is MessageThreadContent.Loaded -> ThreadWithComposer(
            state = state,
            actions = actions,
            horizontalPadding = horizontalPadding,
            modifier = modifier,
        ) {
            if (content.bubbles.isEmpty()) {
                BilumeStateMessage(
                    state = BilumeState.Empty(
                        title = "还没有消息",
                        description = "输入第一条消息开始对话",
                        icon = BilumeIcons.Chat,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            } else {
                MessageBubbleList(
                    bubbles = content.bubbles,
                    horizontalPadding = horizontalPadding,
                    onRetry = actions.onRetryMessage,
                    onDiscard = actions.onDiscardMessage,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ThreadWithComposer(
    state: MessageThreadUiState,
    actions: MessageThreadActions,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        content()
        MessageComposer(
            state = state,
            onDraftChange = actions.onDraftChange,
            onSend = actions.onSend,
            horizontalPadding = horizontalPadding,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MessageComposer(
    state: MessageThreadUiState,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        val indicatorStroke = with(LocalDensity.current) { 2.dp.toPx() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 8.dp),
        ) {
            state.sendError?.let { error ->
                MessageNotice(
                    message = error,
                    actionLabel = "重试",
                    onAction = onSend,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = state.draftText,
                    onValueChange = onDraftChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(text = "输入私信内容") },
                    maxLines = 4,
                    shape = MaterialTheme.shapes.extraLarge,
                    textStyle = MaterialTheme.typography.bodyLarge,
                )
                FilledIconButton(
                    onClick = onSend,
                    shapes = IconButtonDefaults.shapes(),
                    enabled = state.draftText.isNotBlank() && !state.isSending,
                    modifier = Modifier
                        .size(BilumeSpacing.TouchTarget)
                        .bilumeFocusBorder(IconButtonDefaults.filledShape)
                        .semantics {
                            contentDescription = if (state.isSending) "正在发送" else "发送"
                        },
                ) {
                    if (state.isSending) {
                        CircularWavyProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            trackColor = Color.Transparent,
                            stroke = Stroke(width = indicatorStroke),
                        )
                    } else {
                        BilumeIcon(
                            icon = BilumeIcons.Send,
                            contentDescription = null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubbleList(
    bubbles: List<MessageBubbleUi>,
    horizontalPadding: Dp,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val lastBubble = bubbles.lastOrNull()
    LaunchedEffect(bubbles.size, lastBubble?.key, lastBubble?.state) {
        if (bubbles.isNotEmpty()) {
            listState.animateScrollToItem(bubbles.lastIndex)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(
            horizontal = horizontalPadding,
            vertical = BilumeSpacing.ListItemGap,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(
            items = bubbles,
            key = { it.key },
            contentType = { bubble -> if (bubble.isOwn) "own" else "peer" },
        ) { bubble ->
            MessageBubbleRow(
                bubble = bubble,
                onRetry = onRetry,
                onDiscard = onDiscard,
            )
        }
    }
}

@Composable
private fun MessageBubbleRow(
    bubble: MessageBubbleUi,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        val indicatorStroke = with(LocalDensity.current) { 2.dp.toPx() }
        bubble.timeLabel?.let { timeLabel ->
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
            )
        }
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = if (bubble.isOwn) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 320.dp),
                horizontalAlignment = if (bubble.isOwn) Alignment.End else Alignment.Start,
            ) {
                Surface(
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                    shape = if (bubble.isOwn) {
                        RoundedCornerShape(
                            topStart = 20.dp,
                            topEnd = 20.dp,
                            bottomStart = 20.dp,
                            bottomEnd = 4.dp,
                        )
                    } else {
                        RoundedCornerShape(
                            topStart = 16.dp,
                            topEnd = 16.dp,
                            bottomStart = 4.dp,
                            bottomEnd = 16.dp,
                        )
                    },
                    color = if (bubble.isOwn) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    contentColor = if (bubble.isOwn) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                ) {
                    Text(
                        text = bubble.text,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                when (bubble.state) {
                    MessageState.Sending -> {
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularWavyProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                trackColor = Color.Transparent,
                                stroke = Stroke(width = indicatorStroke),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "发送中",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    MessageState.Failed -> {
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "发送失败",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            bubble.localId?.let { localId ->
                                Spacer(Modifier.width(4.dp))
                                TextButton(
                                    onClick = { onRetry(localId) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) {
                                    Text(
                                        text = "重试",
                                        style = MaterialTheme.typography.labelLargeEmphasized,
                                    )
                                }
                                TextButton(
                                    onClick = { onDiscard(localId) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) {
                                    Text(
                                        text = "删除",
                                        style = MaterialTheme.typography.labelLargeEmphasized,
                                    )
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

/** 错误提示条：liveRegion 宣布内容，可按条件显示“重试”。 */
@Composable
internal fun MessageNotice(
    message: UiMessage,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BilumeIcon(
                icon = BilumeIcons.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.width(8.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
            ) {
                Text(
                    text = message.title,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = message.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (message.canRetry && actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
        }
    }
}

/** 列表刷新失败提示：保留旧列表，仅在顶部提示并提供重试。 */
@Composable
internal fun RefreshErrorBanner(
    message: UiMessage,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MessageNotice(
        message = message,
        actionLabel = "重试",
        onAction = onRetry,
        modifier = modifier,
    )
}

private fun UiMessage.toThreadStatusState(): StatusPageState =
    if (nextAction == UiNextAction.CheckNetwork) {
        StatusPageState.Offline(title = title, description = description, canRetry = canRetry)
    } else {
        StatusPageState.Error(title = title, description = description, canRetry = canRetry)
    }

private val previewBubbles = listOf(
    MessageBubbleUi(
        key = "preview-1",
        text = "下期视频已经剪好，先发你预览一下。",
        state = MessageState.Sent,
        isOwn = false,
        timeLabel = "14:30",
        localId = null,
    ),
    MessageBubbleUi(
        key = "preview-2",
        text = "收到，我看到第一版了，节奏很好。",
        state = MessageState.Sent,
        isOwn = true,
        timeLabel = null,
        localId = null,
    ),
)

@Composable
private fun MessageThreadPreview(
    widthClass: BilumeWidthClass,
    state: MessageThreadUiState,
) {
    BilumeTheme(dynamicColor = false) {
        CompositionLocalProvider(LocalBilumeWidthClass provides widthClass) {
            MessageThreadScreenContent(
                state = state,
                actions = MessageThreadActions(),
                onBack = {},
                onLogin = {},
            )
        }
    }
}

@Preview(name = "私信详情 Compact", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun MessageThreadLoadedPreview() {
    MessageThreadPreview(
        widthClass = BilumeWidthClass.Compact,
        state = MessageThreadUiState(
            sessionId = "s1",
            peerName = "示例 UP 主",
            content = MessageThreadContent.Loaded(previewBubbles),
            draftText = "",
        ),
    )
}

@Preview(name = "私信详情门禁", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun MessageThreadGatePreview() {
    MessageThreadPreview(
        widthClass = BilumeWidthClass.Compact,
        state = MessageThreadUiState(
            sessionId = "s1",
            peerName = "示例 UP 主",
            content = MessageThreadContent.GateUnavailable,
            draftText = "尚未发送的草稿",
        ),
    )
}

@Preview(name = "私信详情登录引导", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun MessageThreadLoggedOutPreview() {
    MessageThreadPreview(
        widthClass = BilumeWidthClass.Compact,
        state = MessageThreadUiState(
            sessionId = "s1",
            peerName = "示例 UP 主",
            content = MessageThreadContent.LoggedOut,
        ),
    )
}
