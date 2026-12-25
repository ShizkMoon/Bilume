package app.bilume.feature.messages

import androidx.compose.runtime.Immutable
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.model.Conversation
import app.bilume.core.model.Message
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageSpan
import app.bilume.core.model.MessageState
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.toUiMessage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

internal const val MSG_EMPTY_TITLE: String = "还没有私信"
internal const val MSG_EMPTY_DESCRIPTION: String = "收到的私信会显示在这里"
internal const val MSG_LOGIN_TITLE: String = "登录后查看私信"
internal const val MSG_LOGIN_DESCRIPTION: String = "登录后可查看会话并回复私信"
internal const val MSG_UNKNOWN_PEER: String = "未知用户"
internal const val MSG_EMPTY_PREVIEW: String = "暂无消息"
internal const val MESSAGE_TIME_GROUP_GAP_SEC: Long = 5L * 60L
private const val OPTIMISTIC_MATCH_WINDOW_SEC: Long = 5L
private const val OPTIMISTIC_ECHO_CLOCK_SKEW_SEC: Long = 1L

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
    val isPinned: Boolean = false,
) {
    val hasUnread: Boolean get() = unreadCount > 0
}

/** 会话列表内容状态。 */
@Immutable
sealed interface MessagesContent {
    data object Loading : MessagesContent

    data object LoggedOut : MessagesContent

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
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    val loadMoreError: UiMessage? = null,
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
    val kind: MessageKind = MessageKind.Text,
    val spans: List<MessageSpan> = emptyList(),
    val imageUrl: String = "",
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val title: String = "",
    val subtitle: String = "",
    val coverUrl: String = "",
    val jumpUrl: String = "",
    val bvid: String = "",
    val durationSec: Long = 0L,
)

/** 会话详情内容状态；[Loaded] 内消息为空表示“无消息但可输入”。 */
@Immutable
sealed interface MessageThreadContent {
    data object Loading : MessageThreadContent

    data object NoSession : MessageThreadContent

    data object LoggedOut : MessageThreadContent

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
    val isLoadingOlder: Boolean = false,
    val hasOlder: Boolean = false,
    val olderError: UiMessage? = null,
)

/** 判断错误是否要求重新登录，需要展示登录引导而不是普通错误。 */
internal fun AppError.requiresMessageLogin(): Boolean = when (this) {
    AppError.LoginRequired -> true
    is AppError.Api -> kind == ApiErrorKind.Unauthorized
    else -> false
}

/** 把私信错误映射为用户文案，统一交给 core:ui 的错误映射。 */
internal fun AppError.toMessagesUiMessage(): UiMessage = toUiMessage()

/** 发送失败文案；与普通错误一致，保留草稿并提供重试。 */
internal fun AppError.toMessageSendUiMessage(): UiMessage = toUiMessage()

/** 会话列表映射：过滤空 sessionId、按 sessionId 去重、置顶在前并按最近活跃排序。 */
internal fun List<Conversation>.toConversationUiList(
    nowSec: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<ConversationUi> = filter { it.sessionId.isNotBlank() }
    .distinctBy { it.sessionId }
    .sortedWith(
        compareByDescending<Conversation> { it.isPinned }
            .thenByDescending { it.lastTimeSec }
            .thenBy { it.sessionId },
    )
    .map { conversation ->
        ConversationUi(
            sessionId = conversation.sessionId,
            peerName = conversation.peerName.trim().ifBlank { MSG_UNKNOWN_PEER },
            avatarUrl = conversation.avatarUrl.trim(),
            preview = conversation.lastMessagePreview.trim().ifBlank { MSG_EMPTY_PREVIEW },
            timeLabel = formatConversationTime(conversation.lastTimeSec, nowSec, zone),
            unreadCount = conversation.unreadCount.coerceAtLeast(0),
            isPinned = conversation.isPinned,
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
        time.year == now.year -> "${dateFormatter.format(time)} ${clock}"
        else -> "${fullDateFormatter.format(time)} ${clock}"
    }
}

/**
 * 合并两段消息：服务端消息按 seqno / msgId 去重；本地乐观消息与服务端回声一对一匹配，
 * 每条本地消息只消费发送时间之后（允许少量时钟偏差）最近的一条可用回声，失败的本地消息
 * 不被消费。最后按 seqno 与时间排序。
 */
internal fun mergeThreadMessages(
    current: List<Message>,
    incoming: List<Message>,
    myMid: Long = 0L,
): List<Message> {
    val server = mutableListOf<Message>()
    for (message in current + incoming) {
        if (message.localId != null) continue
        val existingIndex = server.indexOfFirst { sameServerMessage(it, message) }
        if (existingIndex >= 0) {
            server[existingIndex] = message
        } else {
            server.add(message)
        }
    }
    val optimistic = (current + incoming)
        .filter { it.localId != null }
        .distinctBy { it.localId }
    val unmatched = matchOptimisticMessages(server, optimistic, myMid)
    return (server + unmatched).sortedWith(::compareMessages)
}

/**
 * 将乐观消息与服务端回声一对一配对。按发送时间顺序处理本地消息，每条消息只选择一条
 * 尚未被消费、时间差最小的合格回声；同一时间差时优先选择发送时间之后的回声。
 */
private fun matchOptimisticMessages(
    server: List<Message>,
    optimistic: List<Message>,
    myMid: Long,
): List<Message> {
    val consumed = BooleanArray(server.size)
    val unmatched = ArrayList<Message>()
    val ordered = optimistic.sortedWith(compareBy({ it.timestampSec }, { it.localId ?: "" }))
    for (local in ordered) {
        var bestIndex = -1
        var bestDistance = Long.MAX_VALUE
        var bestAfter = false
        for (index in server.indices) {
            if (consumed[index]) continue
            val candidate = server[index]
            if (!matchesOptimistic(local, candidate, myMid)) continue
            val distance = abs(candidate.timestampSec - local.timestampSec)
            val after = candidate.timestampSec >= local.timestampSec
            val better = when {
                bestIndex == -1 -> true
                distance < bestDistance -> true
                distance > bestDistance -> false
                after != bestAfter -> after
                else -> {
                    val best = server[bestIndex]
                    candidate.timestampSec < best.timestampSec ||
                        (candidate.timestampSec == best.timestampSec && candidate.msgId < best.msgId)
                }
            }
            if (better) {
                bestIndex = index
                bestDistance = distance
                bestAfter = after
            }
        }
        if (bestIndex >= 0) {
            consumed[bestIndex] = true
        } else {
            unmatched.add(local)
        }
    }
    return unmatched
}

private fun sameServerMessage(a: Message, b: Message): Boolean {
    val aSeq = a.seqno > 0L
    val bSeq = b.seqno > 0L
    if (aSeq && bSeq && a.seqno != b.seqno) return false
    val aId = a.msgId.isNotBlank()
    val bId = b.msgId.isNotBlank()
    if (aId && bId && a.msgId != b.msgId) return false
    if (aSeq && bSeq) return true
    if (aId && bId) return true
    return a.senderUid == b.senderUid &&
        a.timestampSec == b.timestampSec &&
        a.kind == b.kind &&
        a.content == b.content
}

/**
 * 乐观消息与服务端消息的匹配：服务端消息必须来自当前用户；本地消息如果是当前用户或尚未
 * 填充发送者（0）才允许匹配。双方都有标识时必须一致，标识缺失时才用相同内容与发送时间
 * 方向匹配；失败消息保留给用户查看或重试。
 */
private fun matchesOptimistic(local: Message, candidate: Message, myMid: Long): Boolean {
    if (candidate.localId != null) return false
    if (local.state == MessageState.Failed) return false
    val currentUserSender = myMid > 0L && candidate.senderUid == myMid &&
        (local.senderUid == 0L || local.senderUid == myMid)
    if (!currentUserSender) return false
    val localHasId = local.msgId.isNotBlank()
    val candidateHasId = candidate.msgId.isNotBlank()
    val localHasSeqno = local.seqno > 0L
    val candidateHasSeqno = candidate.seqno > 0L
    if (localHasId && candidateHasId) {
        if (local.msgId != candidate.msgId) return false
        if (localHasSeqno && candidateHasSeqno && local.seqno != candidate.seqno) return false
        return true
    }
    if (localHasSeqno && candidateHasSeqno) {
        return local.seqno == candidate.seqno
    }
    val samePayload = local.kind == candidate.kind &&
        local.content == candidate.content
    if (!samePayload) return false
    val delta = candidate.timestampSec - local.timestampSec
    return delta >= -OPTIMISTIC_ECHO_CLOCK_SKEW_SEC &&
        delta <= OPTIMISTIC_MATCH_WINDOW_SEC
}

private fun compareMessages(a: Message, b: Message): Int {
    if (a.seqno > 0L && b.seqno > 0L) return a.seqno.compareTo(b.seqno)
    val timeCompare = a.timestampSec.compareTo(b.timestampSec)
    if (timeCompare != 0) return timeCompare
    return when {
        a.seqno > 0L && b.seqno <= 0L -> -1
        a.seqno <= 0L && b.seqno > 0L -> 1
        else -> (a.localId ?: a.msgId).compareTo(b.localId ?: b.msgId)
    }
}

/**
 * 合并服务端消息与本地 pending 消息为气泡列表。
 *
 * 按消息身份去重并按时间升序；首条或与上一组间隔达到 5 分钟时生成时间标签。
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
    val combined = mergeThreadMessages(
        serverMessages,
        pendingMessages.filter { it.sessionId == sessionId },
        myMid = myMid,
    )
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
            kind = message.kind,
            spans = message.spans,
            imageUrl = message.imageUrl,
            imageWidth = message.imageWidth,
            imageHeight = message.imageHeight,
            title = message.title,
            subtitle = message.subtitle,
            coverUrl = message.coverUrl,
            jumpUrl = message.jumpUrl,
            bvid = message.bvid,
            durationSec = message.durationSec,
        )
    }
}

private fun bubbleText(message: Message): String = when (message.kind) {
    MessageKind.Text -> message.content.trim().ifEmpty { "（空消息）" }
    MessageKind.Image -> "图片消息"
    MessageKind.Sticker -> "表情"
    MessageKind.VideoCard -> message.title.trim().ifBlank { "视频" }
    MessageKind.DynamicCard -> message.title.trim().ifBlank { "动态" }
    MessageKind.ArticleCard -> message.title.trim().ifBlank { "专栏" }
    MessageKind.LinkCard -> message.title.trim().ifBlank { "链接" }
    MessageKind.Notice -> message.content.trim()
    MessageKind.Hint -> message.content.trim()
    MessageKind.Card -> "卡片消息暂不支持查看"
    MessageKind.Unknown -> "不支持的消息类型，请到手机客户端查看"
}
