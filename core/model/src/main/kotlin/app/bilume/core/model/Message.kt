package app.bilume.core.model

/**
 * 私信会话摘要，列表按置顶、最近活跃时间排序展示。
 */
data class Conversation(
    val sessionId: String = "",
    val peerMid: Long = 0L,
    val peerName: String = "",
    val avatarUrl: String = "",
    val lastMessagePreview: String = "",
    val lastTimeSec: Long = 0L,
    val unreadCount: Int = 0,
    val sessionType: Int = 1,
    val ackSeqno: Long = 0L,
    val maxSeqno: Long = 0L,
    val isSystem: Boolean = false,
    val isPinned: Boolean = false,
)

/**
 * 会话列表一页。[nextCursor] 为上一页最后一个会话的 `session_ts`（微秒），
 * [end] 为 true 表示没有更早的会话。
 */
data class ConversationPage(
    val conversations: List<Conversation> = emptyList(),
    val nextCursor: String? = null,
    val end: Boolean = true,
)

/**
 * 消息类型：按服务端 `msg_type` 与内容解析出的可渲染类别；不认识的类型归入 [Unknown]。
 */
enum class MessageKind {
    Text,
    Image,
    Sticker,
    VideoCard,
    DynamicCard,
    ArticleCard,
    LinkCard,
    Notice,
    Hint,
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
 * 文本消息中的富片段：普通文字、表情图、链接与 @ 提及。
 */
sealed interface MessageSpan {
    val text: String

    data class Text(override val text: String) : MessageSpan

    data class Emoji(
        override val text: String,
        val url: String,
        val size: Float = 1f,
    ) : MessageSpan

    data class Link(
        override val text: String,
        val url: String,
    ) : MessageSpan

    data class Mention(
        override val text: String,
        val mid: Long = 0L,
    ) : MessageSpan
}

/**
 * 私信消息。
 *
 * 客户端发送时用 [localId] 先行占位，服务端确认后替换为服务端 [msgId]。
 * [kind] 为 [MessageKind.Unknown] 时 [content] 仅保存安全占位文本。
 * [seqno] 为服务端 `msg_seqno`，用于分页与去重；[spans] 为文本消息的富片段。
 * 卡片类消息使用 [title]、[subtitle]、[coverUrl]、[jumpUrl]、[bvid]、[durationSec]，
 * 图片与表情使用 [imageUrl]、[imageWidth]、[imageHeight]。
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
    val seqno: Long = 0L,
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

/**
 * 一段会话历史。[messages] 已按时间从旧到新排列；[hasMore] 表示还有更早的消息；
 * [oldestSeqno] 与 [newestSeqno] 取自过滤撤回指令之前的原始条目，用于继续分页与补取。
 */
data class MessageHistoryPage(
    val messages: List<Message> = emptyList(),
    val hasMore: Boolean = false,
    val oldestSeqno: Long? = null,
    val newestSeqno: Long? = null,
)

/** 发送消息后服务端返回的确认信息。 */
data class MessageSendResult(
    val msgId: String? = null,
    val serverTimeSec: Long? = null,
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
