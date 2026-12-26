package app.bilume.feature.messages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.auth.AuthState
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.designsystem.BilumeCircularProgressIndicator
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.designsystem.rememberSkeletonVisible
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.model.MessageState
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.UserAvatar
import kotlinx.coroutines.flow.StateFlow

/** 会话列表交互回调集合。 */
@Stable
internal class MessagesActions(
    val onRefresh: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onLogin: () -> Unit = {},
    val onConversationClick: (String) -> Unit = {},
    val onSelectConversation: (String?) -> Unit = {},
    val onLoadMore: () -> Unit = {},
)

/**
 * 私信页公开入口：由调用方提供 [MessageRepository] 与全局登录态。
 *
 * 创建并持有 [MessagesViewModel]。单列时点击会话通过 [onConversationClick] 回传 sessionId；
 * Expanded 及以上宽度使用列表/线程两栏，线程 ViewModel 由本页按选中会话创建。
 * 未登录或访客显示登录引导并通过 [onLogin] 返回登录入口。
 *
 * @param repository 私信仓库。
 * @param authState 全局登录态。
 * @param onLogin 登录引导回调。
 * @param onConversationClick 单列模式点击会话回调，参数为 sessionId。
 * @param modifier 页面布局修饰符。
 */
@Composable
fun MessagesScreen(
    repository: MessageRepository,
    authState: StateFlow<AuthState>,
    onLogin: () -> Unit,
    onConversationClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
) {
    val viewModel: MessagesViewModel = viewModel(
        factory = MessagesViewModel.factory(repository = repository, authState = authState),
    )
    MessagesScreen(
        viewModel = viewModel,
        onLogin = onLogin,
        onConversationClick = onConversationClick,
        modifier = modifier,
        onOpenSearch = onOpenSearch,
    )
}

/** 私信页公开入口：由调用方提供 [MessagesViewModel]，便于预览与测试。 */
@Composable
fun MessagesScreen(
    viewModel: MessagesViewModel,
    onLogin: () -> Unit,
    onConversationClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    val currentOnLogin = rememberUpdatedState(onLogin)
    val currentOnConversationClick = rememberUpdatedState(onConversationClick)
    val listActions = remember(viewModel) {
        MessagesActions(
            onRefresh = viewModel::refresh,
            onRetry = viewModel::retry,
            onLogin = { currentOnLogin.value() },
            onConversationClick = { sessionId -> currentOnConversationClick.value(sessionId) },
            onSelectConversation = { selectedSessionId = it },
            onLoadMore = viewModel::loadMore,
        )
    }
    val contentWidth = currentBilumeContentWidth
    val widthClass = bilumeContentWidthClass(contentWidth)
    if (usesTwoPaneMessages(contentWidth, widthClass.horizontalPadding)) {
        MessagesTwoPaneScreen(
            messagesViewModel = viewModel,
            state = state,
            selectedSessionId = selectedSessionId,
            actions = listActions,
            modifier = modifier,
            onOpenSearch = onOpenSearch,
        )
    } else {
        MessagesScreenContent(
            state = state,
            modifier = modifier,
            actions = listActions,
            selectedSessionId = selectedSessionId,
            onOpenSearch = onOpenSearch,
        )
    }
}

/** 双栏布局下才创建并收集会话线程 ViewModel，单栏不占用该状态。 */
@Composable
private fun MessagesTwoPaneScreen(
    messagesViewModel: MessagesViewModel,
    state: MessagesUiState,
    selectedSessionId: String?,
    actions: MessagesActions,
    modifier: Modifier,
    onOpenSearch: () -> Unit,
) {
    val conversations = (state.content as? MessagesContent.Conversations)?.items
    val selectedPeerName = conversations
        ?.firstOrNull { it.sessionId == selectedSessionId }
        ?.peerName
    val paneThreadViewModel: MessageThreadViewModel = viewModel(
        key = "messages-pane-thread",
        factory = messagesViewModel.threadViewModelFactory(),
    )
    val paneThreadState by paneThreadViewModel.uiState.collectAsStateWithLifecycle()
    val threadActions = remember(paneThreadViewModel) {
        MessageThreadActions(
            onDraftChange = paneThreadViewModel::onDraftChange,
            onSend = paneThreadViewModel::onSend,
            onRetryLoad = paneThreadViewModel::retryLoad,
            onRetryMessage = paneThreadViewModel::retryMessage,
            onDiscardMessage = paneThreadViewModel::discardMessage,
            onLoadOlder = paneThreadViewModel::loadOlder,
        )
    }
    LaunchedEffect(selectedSessionId, selectedPeerName) {
        paneThreadViewModel.openSession(
            sessionId = selectedSessionId,
            peerName = selectedPeerName,
        )
    }
    MessagesScreenContent(
        state = state,
        modifier = modifier,
        actions = actions,
        threadState = paneThreadState.takeIf { selectedSessionId != null && it.sessionId == selectedSessionId },
        selectedSessionId = selectedSessionId,
        threadActions = threadActions,
        onOpenSearch = onOpenSearch,
    )
}

/** 双栏布局左侧会话列表宽度：最多 360dp，且按内容宽度的 34% 收缩。 */
internal fun messagesListPaneWidth(contentWidth: Dp): Dp =
    minOf(
        BilumeWidthTokens.MessagesListPaneMax,
        contentWidth * BilumeWidthTokens.MessagesListPaneFraction,
    )

/** 双栏布局右侧线程可用宽度；已扣除页面水平内边距、左侧列表和栏间距。 */
internal fun messagesThreadPaneWidth(contentWidth: Dp, horizontalPadding: Dp): Dp {
    val available = (contentWidth.coerceAtMost(BilumeWidthTokens.Browse) - horizontalPadding * 2)
        .coerceAtLeast(0.dp)
    return (available - messagesListPaneWidth(contentWidth) - BilumeSpacing.SectionGap)
        .coerceAtLeast(0.dp)
}

/** 私信会话页双栏条件：内容宽度不少于 760dp，且右侧线程至少保留 360dp。 */
internal fun usesTwoPaneMessages(contentWidth: Dp, horizontalPadding: Dp = 0.dp): Boolean =
    contentWidth >= BilumeWidthTokens.MessagesTwoPaneMin &&
        messagesThreadPaneWidth(contentWidth, horizontalPadding) >= BilumeWidthTokens.MessagesThreadPaneMin

@Composable
internal fun MessagesScreenContent(
    state: MessagesUiState,
    modifier: Modifier = Modifier,
    actions: MessagesActions = MessagesActions(),
    threadState: MessageThreadUiState? = null,
    selectedSessionId: String? = null,
    threadActions: MessageThreadActions = MessageThreadActions(),
    onOpenSearch: () -> Unit = {},
) {
    val contentWidth = currentBilumeContentWidth
    val widthClass = bilumeContentWidthClass(contentWidth)
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { BilumeTopAppBar(title = "消息") },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            when (val content = state.content) {
                MessagesContent.Loading -> MessagesLoading(widthClass)

                MessagesContent.LoggedOut -> LoginRequiredState(
                    onLogin = actions.onLogin,
                    modifier = Modifier.fillMaxSize(),
                )

                MessagesContent.Empty -> StatusPage(
                    state = StatusPageState.Empty(
                        title = MSG_EMPTY_TITLE,
                        description = MSG_EMPTY_DESCRIPTION,
                        icon = BilumeIcons.Chat,
                    ),
                    modifier = Modifier.fillMaxSize(),
                )

                is MessagesContent.Error -> StatusPage(
                    state = content.message.toMessagesStatusState(),
                    onRetry = if (content.message.canRetry) actions.onRetry else null,
                    modifier = Modifier.fillMaxSize(),
                )

                is MessagesContent.Conversations -> ConversationsRoute(
                    content = content,
                    state = state,
                    contentWidth = contentWidth,
                    widthClass = widthClass,
                    actions = actions,
                    threadState = threadState,
                    selectedSessionId = selectedSessionId,
                    threadActions = threadActions,
                    onOpenSearch = onOpenSearch,
                )
            }
        }
    }
}

private fun UiMessage.toMessagesStatusState(): StatusPageState =
    if (nextAction == UiNextAction.CheckNetwork) {
        StatusPageState.Offline(title = title, description = description, canRetry = canRetry)
    } else {
        StatusPageState.Error(title = title, description = description, canRetry = canRetry)
    }

@Composable
private fun ConversationsRoute(
    content: MessagesContent.Conversations,
    state: MessagesUiState,
    contentWidth: Dp,
    widthClass: BilumeWidthClass,
    actions: MessagesActions,
    threadState: MessageThreadUiState?,
    selectedSessionId: String?,
    threadActions: MessageThreadActions,
    onOpenSearch: () -> Unit,
) {
    val twoPane = usesTwoPaneMessages(contentWidth, widthClass.horizontalPadding)
    if (!twoPane) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = BilumeWidthTokens.List)
                    .fillMaxSize()
                    .padding(horizontal = widthClass.horizontalPadding),
            ) {
                ConversationPane(
                    content = content,
                    isRefreshing = state.isRefreshing,
                    refreshError = state.refreshError,
                    hasMore = state.hasMore,
                    isLoadingMore = state.isLoadingMore,
                    loadMoreError = state.loadMoreError,
                    selectedSessionId = null,
                    onRefresh = actions.onRefresh,
                    onRetry = actions.onRetry,
                    onLoadMore = actions.onLoadMore,
                    onConversationClick = { sessionId -> actions.onConversationClick(sessionId) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        return
    }
    val paneWidth = messagesListPaneWidth(contentWidth)
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.Browse)
                .fillMaxSize()
                .padding(horizontal = widthClass.horizontalPadding),
        ) {
            ConversationPane(
                content = content,
                isRefreshing = state.isRefreshing,
                refreshError = state.refreshError,
                hasMore = state.hasMore,
                isLoadingMore = state.isLoadingMore,
                loadMoreError = state.loadMoreError,
                selectedSessionId = selectedSessionId,
                onRefresh = actions.onRefresh,
                onRetry = actions.onRetry,
                onLoadMore = actions.onLoadMore,
                onConversationClick = { sessionId -> actions.onSelectConversation(sessionId) },
                modifier = Modifier
                    .width(paneWidth)
                    .fillMaxHeight(),
            )
            Spacer(Modifier.width(BilumeSpacing.SectionGap))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                val selected = content.items.firstOrNull { it.sessionId == selectedSessionId }
                if (selected == null) {
                    SelectionPlaceholder(modifier = Modifier.fillMaxSize())
                } else {
                    val paneState = threadState?.takeIf { it.sessionId == selected.sessionId }
                        ?: MessageThreadUiState(
                            sessionId = selected.sessionId,
                            peerName = selected.peerName,
                            content = MessageThreadContent.Loading,
                        )
                    MessageThreadPane(
                        state = paneState,
                        actions = threadActions,
                        onLogin = actions.onLogin,
                        modifier = Modifier.fillMaxSize(),
                        onOpenSearch = onOpenSearch,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationPane(
    content: MessagesContent.Conversations,
    isRefreshing: Boolean,
    refreshError: UiMessage?,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    loadMoreError: UiMessage?,
    selectedSessionId: String?,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onConversationClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        refreshError?.let { message ->
            RefreshErrorBanner(
                message = message,
                onRetry = onRetry,
                modifier = Modifier.padding(bottom = BilumeSpacing.ListItemGap),
            )
        }
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val firstRowFocus = remember { FocusRequester() }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = BilumeSpacing.CompactGap),
            ) {
                itemsIndexed(
                    items = content.items,
                    key = { _, item -> item.sessionId },
                    contentType = { _, _ -> "conversation" },
                ) { index, item ->
                    ConversationRow(
                        item = item,
                        selected = selectedSessionId != null && item.sessionId == selectedSessionId,
                        onClick = { onConversationClick(item.sessionId) },
                        modifier = if (index == 0) {
                            Modifier.bilumeInitialFocus(firstRowFocus)
                        } else {
                            Modifier
                        },
                    )
                }
                item(key = "conversation-footer", contentType = "footer") {
                    ConversationListFooter(
                        hasMore = hasMore,
                        isLoadingMore = isLoadingMore,
                        loadMoreError = loadMoreError,
                        onLoadMore = onLoadMore,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationListFooter(
    hasMore: Boolean,
    isLoadingMore: Boolean,
    loadMoreError: UiMessage?,
    onLoadMore: () -> Unit,
) {
    when {
        loadMoreError != null -> MessageNotice(
            message = loadMoreError,
            actionLabel = "重试",
            onAction = onLoadMore,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = BilumeSpacing.CompactGap),
        )

        isLoadingMore -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BilumeSpacing.TouchTarget)
                .clearAndSetSemantics { contentDescription = "正在加载更多会话" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            BilumeCircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(BilumeSpacing.CompactGap))
            Text(
                text = "正在加载更多会话",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        hasMore -> TextButton(
            onClick = onLoadMore,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BilumeSpacing.TouchTarget),
        ) {
            Text(
                text = "加载更多会话",
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        }
    }
}

@Composable
private fun ConversationRow(
    item: ConversationUi,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stateText = buildString {
        if (item.isPinned) append("置顶，")
        if (item.unreadCount > 0) append("${item.unreadCount} 条未读") else append("无未读")
    }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        Color.Transparent
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = BilumeSpacing.TouchTarget)
            .clip(MaterialTheme.shapes.large)
            .bilumeFocusBorder(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                stateDescription = stateText
            },
        colors = ListItemDefaults.colors(
            containerColor = containerColor,
            headlineColor = contentColor,
            supportingColor = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        ),
        leadingContent = {
            UserAvatar(
                url = item.avatarUrl,
                name = item.peerName,
                size = 40.dp,
                contentDescription = null,
            )
        },
        headlineContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.FineGap),
            ) {
                Text(
                    text = item.peerName,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (item.isPinned) {
                    Text(
                        text = "置顶",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
            }
        },
        supportingContent = {
            Text(
                text = item.preview,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(BilumeSpacing.FineGap),
            ) {
                item.timeLabel?.let { timeLabel ->
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (item.unreadCount > 0) {
                    Badge(modifier = Modifier.clearAndSetSemantics {}) {
                        Text(
                            text = if (item.unreadCount > 99) "99+" else item.unreadCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun MessagesLoading(widthClass: BilumeWidthClass) {
    val skeletonVisible = rememberSkeletonVisible(loading = true)
    if (!skeletonVisible) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clearAndSetSemantics { contentDescription = "正在加载私信" },
        )
        return
    }
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.List)
                .fillMaxWidth()
                .padding(horizontal = widthClass.horizontalPadding, vertical = BilumeSpacing.ListItemGap)
                .clearAndSetSemantics { contentDescription = "正在加载私信" },
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            repeat(4) {
                ListItem(
                    modifier = Modifier.fillMaxWidth(),
                    leadingContent = {
                        BilumeSkeleton(
                            modifier = Modifier.size(40.dp),
                            shape = CircleShape,
                        )
                    },
                    headlineContent = {
                        BilumeSkeleton(
                            modifier = Modifier
                                .fillMaxWidth(0.4f)
                                .height(16.dp),
                            shape = MaterialTheme.shapes.small,
                        )
                    },
                    supportingContent = {
                        BilumeSkeleton(
                            modifier = Modifier
                                .fillMaxWidth(0.8f)
                                .height(14.dp),
                            shape = MaterialTheme.shapes.small,
                        )
                    },
                )
            }
        }
    }
}

@Composable
internal fun LoginRequiredState(
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StatusPage(
        state = StatusPageState.Empty(
            title = MSG_LOGIN_TITLE,
            description = MSG_LOGIN_DESCRIPTION,
            icon = BilumeIcons.Lock,
            actionLabel = "去登录",
        ),
        onRetry = onLogin,
        modifier = modifier.fillMaxSize(),
    )
}

@Composable
private fun SelectionPlaceholder(modifier: Modifier = Modifier) {
    StatusPage(
        state = StatusPageState.Empty(
            title = "选择一个会话",
            description = "从左侧列表选择会话，查看消息并继续对话",
            icon = BilumeIcons.Chat,
        ),
        modifier = modifier,
    )
}

private val previewConversations = listOf(
    ConversationUi(
        sessionId = "s1",
        peerName = "示例 UP 主",
        avatarUrl = "",
        preview = "下期视频已经剪好，先发你预览一下。",
        timeLabel = "刚刚",
        unreadCount = 3,
    ),
    ConversationUi(
        sessionId = "s2",
        peerName = "未知用户",
        avatarUrl = "",
        preview = "暂无消息",
        timeLabel = "昨天",
        unreadCount = 0,
    ),
    ConversationUi(
        sessionId = "s3",
        peerName = "较长的昵称用于预览单行省略效果",
        avatarUrl = "",
        preview = "这条消息摘要较长，用于验证单行省略不会挤压右侧未读徽标。",
        timeLabel = "09-18",
        unreadCount = 120,
    ),
)

private val previewThread = MessageThreadUiState(
    sessionId = "s1",
    peerName = "示例 UP 主",
    content = MessageThreadContent.Loaded(
        bubbles = listOf(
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
        ),
    ),
    draftText = "草稿示例",
    isSending = false,
    sendError = null,
)

@Composable
private fun MessagesPreview(
    widthClass: BilumeWidthClass,
    state: MessagesUiState,
    selectedSessionId: String? = null,
    threadState: MessageThreadUiState? = null,
) {
    BilumeTheme(dynamicColor = false) {
        CompositionLocalProvider(LocalBilumeWidthClass provides widthClass) {
            MessagesScreenContent(
                state = state,
                actions = MessagesActions(),
                threadState = threadState,
                selectedSessionId = selectedSessionId,
                threadActions = MessageThreadActions(),
            )
        }
    }
}

@Preview(name = "私信 Compact 列表", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun MessagesCompactPreview() {
    MessagesPreview(
        widthClass = BilumeWidthClass.Compact,
        state = MessagesUiState(content = MessagesContent.Conversations(previewConversations)),
    )
}

@Preview(name = "私信 Expanded 两栏", widthDp = 1280, heightDp = 900, showBackground = true)
@Composable
private fun MessagesExpandedPreview() {
    MessagesPreview(
        widthClass = BilumeWidthClass.Expanded,
        state = MessagesUiState(content = MessagesContent.Conversations(previewConversations)),
        selectedSessionId = "s1",
        threadState = previewThread,
    )
}

@Preview(name = "私信登录引导", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun MessagesLoggedOutPreview() {
    MessagesPreview(
        widthClass = BilumeWidthClass.Compact,
        state = MessagesUiState(content = MessagesContent.LoggedOut),
    )
}

@Preview(name = "私信空态", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun MessagesEmptyPreview() {
    MessagesPreview(
        widthClass = BilumeWidthClass.Compact,
        state = MessagesUiState(content = MessagesContent.Empty),
    )
}
