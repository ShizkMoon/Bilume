package app.bilume.core.model

/**
 * 私信会话摘要，列表按 [lastTimeSec] 倒序展示。
 */
data class Conversation(
    val sessionId: String = "",
    val peerMid: Long = 0L,
    val peerName: String = "",
    val avatarUrl: String = "",
    val lastMessagePreview: String = "",
    val lastTimeSec: Long = 0L,
    val unreadCount: Int = 0,
)

/**
 * 消息类型：仅显式识别文本与已知卡片，其余归入 [Unknown] 以渲染占位。
 */
enum class MessageKind {
    Text,
    Card,
    Unknown,
}

/**
 * 消息状态；[Draft] 用于本地草稿，服务端消息只应为 [Sent]。
 */
enum class MessageState {
    Draft,
    Sending,
    Sent,
    Failed,
}

/**
 * 私信消息。
 *
 * 客户端发送时用 [localId] 先行占位，服务端确认后替换为服务端 [msgId]。
 * [kind] 为 [MessageKind.Unknown] 时 [content] 仅保存安全占位文本。
 */
data class Message(
    val msgId: String = "",
    val sessionId: String = "",
    val senderUid: Long = 0L,
    val timestampSec: Long = 0L,
    val kind: MessageKind = MessageKind.Unknown,
    val content: String = "",
    val state: MessageState = MessageState.Sent,
    val localId: String? = null,
    val rawType: String? = null,
)

/**
 * 会话输入框草稿，由 ViewModel/SavedStateHandle 持有。
 */
data class MessageDraft(
    val sessionId: String = "",
    val text: String = "",
    val replyToMsgId: String? = null,
    val updatedAtSec: Long = 0L,
)
