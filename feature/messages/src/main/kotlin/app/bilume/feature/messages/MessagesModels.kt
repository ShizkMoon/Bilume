package app.bilume.feature.messages

import androidx.compose.runtime.Immutable
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.model.Conversation
import app.bilume.core.model.Message
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageState
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 私信功能门禁文案。
 *
 * [MSG_GATE_ERROR] 是识别门禁错误的内部匹配串，不对用户展示；用户可见文案不出现
 * 内部错误码、接口或契约类工程词。门禁错误只显示固定文案，不透出内部异常、接口路径
 * 或服务端原始 message。
 */
internal const val MSG_GATE_ERROR: String = "T26 契约未冻结，端点未启用"
internal const val MSG_GATE_TITLE: String = "私信功能暂未开放"
internal const val MSG_GATE_DESCRIPTION: String = "可以先到搜索页找找想看的视频"
internal const val MSG_GATE_ACTION: String = "去搜索"
internal const val MSG_SEND_GATE_DESCRIPTION: String = "私信功能暂未开放，消息未发送，草稿已保留"
internal const val MSG_EMPTY_TITLE: String = "还没有私信"
internal const val MSG_EMPTY_DESCRIPTION: String = "去搜索页找到 UP 主，发起私信后会显示在这里"
internal const val MSG_LOGIN_TITLE: String = "登录后查看私信"
internal const val MSG_LOGIN_DESCRIPTION: String = "登录后可查看会话历史并发送私信"
internal const val MSG_UNKNOWN_PEER: String = "未知用户"
internal const val MSG_EMPTY_PREVIEW: String = "暂无消息"
internal const val MESSAGE_TIME_GROUP_GAP_SEC: Long = 5L * 60L

private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd", Locale.ROOT)
private val fullDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

/** 会话列表行展示数据；不直接持有 core:model 对象。 */
@Immutable
data class ConversationUi(
    val sessionId: String,
    val peerName: String,
    val avatarUrl: String,
    val preview: String,
    val timeLabel: String?,
    val unreadCount: Int,
) {
    val hasUnread: Boolean get() = unreadCount > 0
}

/** 会话列表内容状态。 */
@Immutable
sealed interface MessagesContent {
    data object Loading : MessagesContent

    data object LoggedOut : MessagesContent

    data object GateUnavailable : MessagesContent

    data object Empty : MessagesContent

    data class Error(val message: UiMessage) : MessagesContent

    data class Conversations(val items: List<ConversationUi>) : MessagesContent
}

/** 会话列表 UI 状态；刷新失败时保留旧会话并通过 [refreshError] 提示。 */
@Immutable
data class MessagesUiState(
    val content: MessagesContent = MessagesContent.Loading,
    val isRefreshing: Boolean = false,
    val refreshError: UiMessage? = null,
)

/** 单条消息气泡展示数据。 */
@Immutable
data class MessageBubbleUi(
    val key: String,
    val text: String,
    val state: MessageState,
    val isOwn: Boolean,
    val timeLabel: String?,
    val localId: String?,
)

/** 会话详情内容状态；[Loaded] 内消息为空表示“无消息但可输入”。 */
@Immutable
sealed interface MessageThreadContent {
    data object Loading : MessageThreadContent

    data object NoSession : MessageThreadContent

    data object LoggedOut : MessageThreadContent

    data object GateUnavailable : MessageThreadContent

    data class Error(val message: UiMessage) : MessageThreadContent

    data class Loaded(val bubbles: List<MessageBubbleUi> = emptyList()) : MessageThreadContent
}

/** 会话详情 UI 状态；草稿只保存在内存仓库与这里，不写入磁盘。 */
@Immutable
data class MessageThreadUiState(
    val sessionId: String? = null,
    val peerName: String? = null,
    val content: MessageThreadContent = MessageThreadContent.Loading,
    val draftText: String = "",
    val isSending: Boolean = false,
    val sendError: UiMessage? = null,
)

/** 判断错误是否为 T26 私信门禁。 */
internal fun AppError.isMessageGate(): Boolean =
    this is AppError.Api && code == -1 && kind == ApiErrorKind.Unknown && message == MSG_GATE_ERROR

/** 判断错误是否要求重新登录，需要展示登录引导而不是普通错误。 */
internal fun AppError.requiresMessageLogin(): Boolean = when (this) {
    AppError.LoginRequired -> true
    is AppError.Api -> kind == ApiErrorKind.Unauthorized
    else -> false
}

private fun gateUiMessage(): UiMessage = UiMessage(
    title = MSG_GATE_TITLE,
    description = MSG_GATE_DESCRIPTION,
    canRetry = false,
    nextAction = UiNextAction.None,
)

/** 把私信错误映射为用户文案：门禁固定文案，其他错误交由 core:ui。 */
internal fun AppError.toMessagesUiMessage(): UiMessage =
    if (isMessageGate()) gateUiMessage() else toUiMessage()

/** 发送失败文案：门禁时明确说明消息未发送且草稿已保留；门禁下重试必败，不提供重试。 */
internal fun AppError.toMessageSendUiMessage(): UiMessage = if (isMessageGate()) {
    UiMessage(
        title = MSG_GATE_TITLE,
        description = MSG_SEND_GATE_DESCRIPTION,
        canRetry = false,
        nextAction = UiNextAction.None,
    )
} else {
    toUiMessage()
}

/** 会话列表映射：过滤空 sessionId、按 sessionId 去重、按最近活跃排序并补齐缺失字段占位。 */
internal fun List<Conversation>.toConversationUiList(
    nowSec: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<ConversationUi> = filter { it.sessionId.isNotBlank() }
    .distinctBy { it.sessionId }
    .sortedWith(compareByDescending<Conversation> { it.lastTimeSec }.thenBy { it.sessionId })
    .map { conversation ->
        ConversationUi(
            sessionId = conversation.sessionId,
            peerName = conversation.peerName.trim().ifBlank { MSG_UNKNOWN_PEER },
            avatarUrl = conversation.avatarUrl.trim(),
            preview = conversation.lastMessagePreview.trim().ifBlank { MSG_EMPTY_PREVIEW },
            timeLabel = formatConversationTime(conversation.lastTimeSec, nowSec, zone),
            unreadCount = conversation.unreadCount.coerceAtLeast(0),
        )
    }

/** 会话列表时间：刚刚/分钟前/今天 HH:mm/昨天/同年 MM-dd/跨年 yyyy-MM-dd。 */
internal fun formatConversationTime(
    epochSec: Long,
    nowSec: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String? {
    if (epochSec <= 0L) return null
    val time = Instant.ofEpochSecond(epochSec).atZone(zone)
    val now = Instant.ofEpochSecond(nowSec).atZone(zone)
    val diff = nowSec - epochSec
    return when {
        diff in 0L..59L -> "刚刚"
        diff in 60L..3599L -> "${diff / 60L} 分钟前"
        time.toLocalDate() == now.toLocalDate() -> timeFormatter.format(time)
        time.toLocalDate() == now.toLocalDate().minusDays(1) -> "昨天"
        time.year == now.year -> dateFormatter.format(time)
        else -> fullDateFormatter.format(time)
    }
}

/** 消息时间分组标签：当天只显示 HH:mm，同年显示 MM-dd HH:mm，跨年显示完整日期。 */
internal fun formatMessageTime(
    epochSec: Long,
    nowSec: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String? {
    if (epochSec <= 0L) return null
    val time = Instant.ofEpochSecond(epochSec).atZone(zone)
    val now = Instant.ofEpochSecond(nowSec).atZone(zone)
    val clock = timeFormatter.format(time)
    return when {
        time.toLocalDate() == now.toLocalDate() -> clock
        time.year == now.year -> "${dateFormatter.format(time)} $clock"
        else -> "${fullDateFormatter.format(time)} $clock"
    }
}

/**
 * 合并服务端消息与本地 pending 消息为气泡列表。
 *
 * 按 messageKey 去重并按时间升序；首条或与上一组间隔达到 5 分钟时生成时间标签。
 * 本地 pending（localId 非空）与发送者等于当前账号的消息渲染为己方气泡。
 */
internal fun buildMessageBubbles(
    serverMessages: List<Message>,
    pendingMessages: List<Message>,
    sessionId: String,
    myMid: Long,
    nowSec: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<MessageBubbleUi> {
    val combined = (serverMessages + pendingMessages.filter { it.sessionId == sessionId })
        .distinctBy { MessageRepository.messageKey(it) }
        .sortedBy { it.timestampSec }
    var previousShownAt: Long? = null
    return combined.map { message ->
        val lastShown = previousShownAt
        val shouldShowTime = lastShown == null ||
            message.timestampSec - lastShown >= MESSAGE_TIME_GROUP_GAP_SEC
        val timeLabel = if (shouldShowTime) {
            formatMessageTime(message.timestampSec, nowSec, zone)?.also {
                previousShownAt = message.timestampSec
            }
        } else {
            null
        }
        MessageBubbleUi(
            key = MessageRepository.messageKey(message),
            text = bubbleText(message),
            state = message.state,
            isOwn = message.localId != null || (myMid > 0L && message.senderUid == myMid),
            timeLabel = timeLabel,
            localId = message.localId?.takeIf { message.state != MessageState.Sent },
        )
    }
}

private fun bubbleText(message: Message): String = when (message.kind) {
    MessageKind.Text -> message.content.trim().ifEmpty { "（空消息）" }
    MessageKind.Card -> "卡片消息暂不支持查看"
    MessageKind.Unknown -> "不支持的消息类型，请到手机客户端查看"
}
