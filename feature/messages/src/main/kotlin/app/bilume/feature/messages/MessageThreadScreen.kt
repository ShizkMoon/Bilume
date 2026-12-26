package app.bilume.feature.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.auth.AuthState
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.designsystem.BilumeCircularProgressIndicator
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageSpan
import app.bilume.core.model.MessageState
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import kotlinx.coroutines.flow.StateFlow

/** 列表不在底部时（用户正在看历史消息）不自动跟随新消息。 */
internal fun shouldFollowLatestBubble(canScrollForward: Boolean): Boolean = !canScrollForward

/** 会话详情交互回调集合。 */
@Stable
internal class MessageThreadActions(
    val onDraftChange: (String) -> Unit = {},
    val onSend: () -> Unit = {},
    val onRetryLoad: () -> Unit = {},
    val onRetryMessage: (String) -> Unit = {},
    val onDiscardMessage: (String) -> Unit = {},
    val onLoadOlder: () -> Unit = {},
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
    onOpenSearch: () -> Unit = {},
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
        onOpenSearch = onOpenSearch,
    )
}

/** 会话详情页公开入口：由调用方提供 [MessageThreadViewModel]，便于预览与测试。 */
@Composable
fun MessageThreadScreen(
    viewModel: MessageThreadViewModel,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val actions = remember(viewModel) {
        MessageThreadActions(
            onDraftChange = viewModel::onDraftChange,
            onSend = viewModel::onSend,
            onRetryLoad = viewModel::retryLoad,
            onRetryMessage = viewModel::retryMessage,
            onDiscardMessage = viewModel::discardMessage,
            onLoadOlder = viewModel::loadOlder,
        )
    }
    MessageThreadScreenContent(
        state = state,
        actions = actions,
        onBack = onBack,
        onLogin = onLogin,
        modifier = modifier,
        onOpenSearch = onOpenSearch,
    )
}

@Composable
internal fun MessageThreadScreenContent(
    state: MessageThreadUiState,
    modifier: Modifier = Modifier,
    actions: MessageThreadActions = MessageThreadActions(),
    onBack: () -> Unit = {},
    onLogin: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
) {
    val widthClass = bilumeContentWidthClass(currentBilumeContentWidth)
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            BilumeTopAppBar(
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
                    .widthIn(max = BilumeWidthTokens.List)
                    .fillMaxSize(),
                onOpenSearch = onOpenSearch,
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
    onOpenSearch: () -> Unit = {},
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
                .padding(top = BilumeSpacing.ListItemGap, bottom = BilumeSpacing.FineGap),
        )
        MessageThreadBody(
            state = state,
            actions = actions,
            onLogin = onLogin,
            horizontalPadding = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            onOpenSearch = onOpenSearch,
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
    onOpenSearch: () -> Unit = {},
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

        is MessageThreadContent.Error -> ThreadWithComposer(
            state = state,
            actions = actions,
            horizontalPadding = horizontalPadding,
            composerEnabled = false,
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
                    hasOlder = state.hasOlder,
                    isLoadingOlder = state.isLoadingOlder,
                    olderError = state.olderError,
                    onLoadOlder = actions.onLoadOlder,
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
    composerEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        content()
        MessageComposer(
            state = state,
            onDraftChange = actions.onDraftChange,
            onSend = actions.onSend,
            horizontalPadding = horizontalPadding,
            enabled = composerEnabled,
        )
    }
}

@Composable
private fun MessageComposer(
    state: MessageThreadUiState,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        val inputFocusRequester = remember { FocusRequester() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = BilumeSpacing.CompactGap),
        ) {
            state.sendError?.let { error ->
                MessageNotice(
                    message = error,
                    actionLabel = "重试",
                    onAction = onSend,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = BilumeSpacing.CompactGap),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
            ) {
                OutlinedTextField(
                    value = state.draftText,
                    onValueChange = onDraftChange,
                    modifier = Modifier
                        .weight(1f)
                        .bilumeInitialFocus(inputFocusRequester, enabled = enabled),
                    placeholder = { Text(text = "输入私信内容") },
                    maxLines = 4,
                    enabled = enabled,
                    shape = MaterialTheme.shapes.largeIncreased,
                    textStyle = MaterialTheme.typography.bodyLarge,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (enabled && state.draftText.isNotBlank() && !state.isSending) {
                                onSend()
                            }
                        },
                    ),
                )
                FilledIconButton(
                    onClick = onSend,
                    shapes = IconButtonDefaults.shapes(),
                    enabled = enabled && state.draftText.isNotBlank() && !state.isSending,
                    modifier = Modifier
                        .size(BilumeSpacing.TouchTarget)
                        .bilumeFocusBorder(IconButtonDefaults.filledShape)
                        .semantics {
                            contentDescription = if (state.isSending) "正在发送" else "发送"
                        },
                ) {
                    if (state.isSending) {
                        BilumeCircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            strokeWidth = 2.dp,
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
    hasOlder: Boolean,
    isLoadingOlder: Boolean,
    olderError: UiMessage?,
    onLoadOlder: () -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val reduceMotion = rememberReduceMotion()
    val lastBubble = bubbles.lastOrNull()
    val showOlderHeader = hasOlder || isLoadingOlder || olderError != null
    val headerCount = if (showOlderHeader) 1 else 0
    LaunchedEffect(lastBubble?.key, lastBubble?.state) {
        if (bubbles.isNotEmpty() && shouldFollowLatestBubble(listState.canScrollForward)) {
            val targetIndex = bubbles.lastIndex + headerCount
            if (reduceMotion) {
                listState.scrollToItem(targetIndex)
            } else {
                listState.animateScrollToItem(targetIndex)
            }
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(
            horizontal = horizontalPadding,
            vertical = BilumeSpacing.ListItemGap,
        ),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
    ) {
        if (showOlderHeader) {
            item(key = "older-header", contentType = "older") {
                OlderMessagesHeader(
                    hasOlder = hasOlder,
                    isLoadingOlder = isLoadingOlder,
                    olderError = olderError,
                    onLoadOlder = onLoadOlder,
                )
            }
        }
        items(
            items = bubbles,
            key = { it.key },
            contentType = { bubble ->
                bubble.kind.name + if (bubble.isOwn) "-own" else "-peer"
            },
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
private fun OlderMessagesHeader(
    hasOlder: Boolean,
    isLoadingOlder: Boolean,
    olderError: UiMessage?,
    onLoadOlder: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        when {
            olderError != null -> {
                MessageNotice(
                    message = olderError,
                    actionLabel = "重试",
                    onAction = onLoadOlder,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            isLoadingOlder -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                ) {
                    BilumeCircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "正在加载更早消息",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            hasOlder -> {
                TextButton(
                    onClick = onLoadOlder,
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                ) {
                    Text(
                        text = "加载更早消息",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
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
        bubble.timeLabel?.let { timeLabel ->
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = BilumeSpacing.FineGap),
            )
        }
        when (bubble.kind) {
            MessageKind.Hint -> {
                Text(
                    text = bubble.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = BilumeSpacing.FineGap),
                )
            }

            MessageKind.Notice -> NoticeBubble(bubble = bubble)

            else -> {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (bubble.isOwn) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = BubbleMaxWidth),
                        horizontalAlignment = if (bubble.isOwn) Alignment.End else Alignment.Start,
                    ) {
                        when (bubble.kind) {
                            MessageKind.Image, MessageKind.Sticker -> MediaBubble(bubble = bubble)
                            MessageKind.VideoCard,
                            MessageKind.DynamicCard,
                            MessageKind.ArticleCard,
                            MessageKind.LinkCard -> RichCardBubble(bubble = bubble)

                            else -> TextBubble(bubble = bubble)
                        }
                        SendStateFooter(
                            bubble = bubble,
                            onRetry = onRetry,
                            onDiscard = onDiscard,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TextBubble(bubble: MessageBubbleUi) {
    Surface(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        shape = if (bubble.isOwn) {
            MaterialTheme.shapes.largeIncreased
        } else {
            MaterialTheme.shapes.large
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
        if (bubble.spans.isNotEmpty()) {
            RichMessageText(
                text = bubble.text,
                spans = bubble.spans,
                color = if (bubble.isOwn) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.padding(
                    horizontal = BilumeSpacing.ListItemGap,
                    vertical = BilumeSpacing.CompactGap,
                ),
            )
        } else {
            Text(
                text = bubble.text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(
                    horizontal = BilumeSpacing.ListItemGap,
                    vertical = BilumeSpacing.CompactGap,
                ),
            )
        }
    }
}

@Composable
private fun MediaBubble(bubble: MessageBubbleUi) {
    val isSticker = bubble.kind == MessageKind.Sticker
    val targetWidth = if (isSticker) 120.dp else 220.dp
    val ratio = if (bubble.imageWidth > 0 && bubble.imageHeight > 0) {
        bubble.imageWidth.toFloat() / bubble.imageHeight.toFloat()
    } else {
        1f
    }
    val maxHeight = if (isSticker) 180.dp else 320.dp
    val targetHeight = if (ratio > 0f) {
        (targetWidth / ratio).coerceIn(64.dp, maxHeight)
    } else {
        targetWidth
    }
    val shape = if (isSticker) MaterialTheme.shapes.large else MaterialTheme.shapes.largeIncreased
    val description = if (isSticker) "表情 ${bubble.text}" else "图片消息"
    if (bubble.imageUrl.isBlank()) {
        Text(
            text = bubble.text,
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }
    Box(
        modifier = Modifier
            .width(targetWidth)
            .height(targetHeight)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = bubble.imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun RichCardBubble(bubble: MessageBubbleUi) {
    val uriHandler = LocalUriHandler.current
    val canOpen = bubble.jumpUrl.isNotBlank()
    val kindLabel = when (bubble.kind) {
        MessageKind.VideoCard -> "视频"
        MessageKind.DynamicCard -> "动态"
        MessageKind.ArticleCard -> "专栏"
        else -> "链接"
    }
    val title = bubble.title.trim().ifBlank { bubble.text }
    val description = buildString {
        append(kindLabel)
        append("：")
        append(title)
        if (bubble.subtitle.isNotBlank()) {
            append("，")
            append(bubble.subtitle)
        }
    }
    Surface(
        modifier = Modifier
            .widthIn(min = 240.dp, max = BubbleMaxWidth)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .then(
                if (canOpen) {
                    Modifier
                        .bilumeFocusBorder(MaterialTheme.shapes.largeIncreased)
                        .clickable(role = Role.Button) {
                            openExternalLink(uriHandler, bubble.jumpUrl)
                        }
                } else {
                    Modifier
                },
            ),
        shape = MaterialTheme.shapes.largeIncreased,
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
        Row(
            modifier = Modifier.padding(BilumeSpacing.CompactGap),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 88.dp, height = 60.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (bubble.coverUrl.isBlank()) {
                    BilumeIcon(
                        icon = BilumeIcons.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    AsyncImage(
                        model = bubble.coverUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    bubble.subtitle.trim().takeIf { it.isNotEmpty() },
                    bubble.durationSec.takeIf { it > 0L }?.let { "时长 ${formatDurationLabel(it)}" },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canOpen) {
                BilumeIcon(
                    icon = BilumeIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NoticeBubble(bubble: MessageBubbleUi) {
    val uriHandler = LocalUriHandler.current
    val canOpen = bubble.jumpUrl.isNotBlank()
    val description = listOf(bubble.title.trim(), bubble.text.trim(), bubble.subtitle.trim())
        .filter { it.isNotEmpty() }
        .joinToString("，")
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier
                .widthIn(max = BubbleMaxWidth)
                .then(
                    if (canOpen) Modifier.heightIn(min = BilumeSpacing.TouchTarget) else Modifier,
                )
                .semantics(mergeDescendants = true) {
                    if (description.isNotEmpty()) contentDescription = description
                }
                .then(
                    if (canOpen) {
                        Modifier
                            .bilumeFocusBorder(MaterialTheme.shapes.large)
                            .clickable(role = Role.Button) {
                                openExternalLink(uriHandler, bubble.jumpUrl)
                            }
                    } else {
                        Modifier
                    },
                ),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier.padding(
                    horizontal = BilumeSpacing.ListItemGap,
                    vertical = BilumeSpacing.CompactGap,
                ),
            ) {
                if (bubble.title.isNotBlank()) {
                    Text(
                        text = bubble.title,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                    )
                }
                if (bubble.text.isNotBlank()) {
                    Text(
                        text = bubble.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            top = if (bubble.title.isNotBlank()) BilumeSpacing.FineGap else 0.dp,
                        ),
                    )
                }
                if (canOpen) {
                    Row(
                        modifier = Modifier.padding(top = BilumeSpacing.CompactGap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = bubble.subtitle.trim().ifBlank { "查看详情" },
                            style = MaterialTheme.typography.labelLargeEmphasized,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        BilumeIcon(
                            icon = BilumeIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RichMessageText(
    text: String,
    spans: List<MessageSpan>,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    if (spans.isEmpty()) {
        Text(text = text, style = style, color = color, modifier = modifier)
        return
    }
    val inlineContent = mutableMapOf<String, InlineTextContent>()
    val annotated = buildAnnotatedString {
        spans.forEachIndexed { index, span ->
            when (span) {
                is MessageSpan.Text -> append(span.text)

                is MessageSpan.Emoji -> {
                    val id = "emoji-$index"
                    appendInlineContent(id, span.text)
                    val factor = if (span.size >= 2f) 2.0f else 1.25f
                    inlineContent[id] = InlineTextContent(
                        placeholder = Placeholder(
                            width = factor.em,
                            height = factor.em,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                        ),
                    ) {
                        EmojiContent(text = span.text, url = span.url, color = color)
                    }
                }

                is MessageSpan.Link -> {
                    val linkStyles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                        ),
                    )
                    withLink(
                        LinkAnnotation.Url(url = span.url, styles = linkStyles),
                    ) {
                        append(span.text)
                    }
                }

                is MessageSpan.Mention -> {
                    withStyle(
                        SpanStyle(
                            color = linkColor,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        ),
                    ) {
                        append(span.text)
                    }
                }
            }
        }
    }
    Text(
        text = annotated,
        style = style,
        color = color,
        inlineContent = inlineContent,
        modifier = modifier,
    )
}

@Composable
private fun EmojiContent(
    text: String,
    url: String,
    color: Color,
) {
    var failed by remember(url) { mutableStateOf(false) }
    if (failed) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
        )
    } else {
        AsyncImage(
            model = url,
            contentDescription = text,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            onState = { state ->
                if (state is AsyncImagePainter.State.Error) failed = true
            },
        )
    }
}

@Composable
private fun SendStateFooter(
    bubble: MessageBubbleUi,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
) {
    when (bubble.state) {
        MessageState.Sending -> {
            Spacer(Modifier.height(BilumeSpacing.FineGap))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BilumeCircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(BilumeSpacing.FineGap))
                Text(
                    text = "发送中",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        MessageState.Failed -> {
            Spacer(Modifier.height(BilumeSpacing.FineGap))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
            ) {
                Text(
                    text = "发送失败",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                bubble.localId?.let { localId ->
                    TextButton(
                        onClick = { onRetry(localId) },
                        modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                    ) {
                        Text(
                            text = "重试",
                            style = MaterialTheme.typography.labelLargeEmphasized,
                        )
                    }
                    BilumeButton(
                        text = "删除",
                        onClick = { onDiscard(localId) },
                        style = BilumeButtonStyle.Destructive,
                        modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                    )
                }
            }
        }

        else -> Unit
    }
}

private fun formatDurationLabel(seconds: Long): String {
    val total = seconds.coerceAtLeast(0L)
    val hours = total / 3600L
    val minutes = (total % 3600L) / 60L
    val secs = total % 60L
    return if (hours > 0L) {
        "$hours:${minutes.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
    } else {
        "$minutes:${secs.toString().padStart(2, '0')}"
    }
}

/** 气泡最大宽：共享 token，宽屏与大字号下气泡列宽一致。 */
private val BubbleMaxWidth = 320.dp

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
                .padding(start = BilumeSpacing.ListItemGap, top = BilumeSpacing.FineGap, bottom = BilumeSpacing.FineGap, end = BilumeSpacing.FineGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BilumeIcon(
                icon = BilumeIcons.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.width(BilumeSpacing.CompactGap))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = BilumeSpacing.CompactGap),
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
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                ) {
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

/** 在系统浏览器打开外部链接；无法处理时忽略点击，不让链接卡片崩溃。 */
private fun openExternalLink(
    uriHandler: androidx.compose.ui.platform.UriHandler,
    url: String,
) {
    try {
        uriHandler.openUri(url)
    } catch (_: Exception) {
        // 无可用浏览器或链接无效时保持页面。
    }
}
