package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.model.Conversation
import app.bilume.core.model.ConversationPage
import app.bilume.core.model.Message
import app.bilume.core.model.MessageHistoryPage
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageSendResult
import app.bilume.core.model.MessageSpan
import app.bilume.core.model.MessageState
import app.bilume.core.model.UserSummary
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * 私信 Web 旧接口的响应解析。
 *
 * 所有解析均按防御性容错处理：字段缺失时退回默认值，单条内容读不懂时归入
 * [MessageKind.Unknown] 或安全占位，不抛异常、不让整页失败。
 */
internal object BiliMessageParser {
    private const val MSG_TYPE_WITHDRAW = 5
    private const val MICROS_PER_SECOND = 1_000_000L
    private const val UNSUPPORTED_TEXT = "不支持的消息类型，请到手机客户端查看"

    internal data class RawImSession(
        val talkerId: Long = 0L,
        val sessionType: Int = 1,
        val sessionTsMicros: Long = 0L,
        val lastMsg: RawImMessage? = null,
        val systemMsgType: Int = 0,
        val accountName: String = "",
        val accountAvatar: String = "",
        val unreadCount: Int = 0,
        val ackSeqno: Long = 0L,
        val maxSeqno: Long = 0L,
        val isPinned: Boolean = false,
    )

    internal data class RawImMessage(
        val senderUid: Long = 0L,
        val msgType: Int = 0,
        val content: String = "",
        val msgSeqno: Long = 0L,
        val msgStatus: Int = 0,
        val timestampSec: Long = 0L,
        val msgKey: String = "",
    )

    internal data class ParsedImSessions(
        val sessions: List<RawImSession> = emptyList(),
        val nextCursor: String? = null,
        val hasMore: Boolean = false,
    )

    internal data class ParsedImContent(
        val kind: MessageKind = MessageKind.Unknown,
        val text: String = "",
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

    private data class EmoteInfo(
        val text: String,
        val url: String,
        val size: Int,
    )

    fun parseSessions(data: JsonObject?): ParsedImSessions {
        val root = data ?: return ParsedImSessions()
        val sessions = root.objects("session_list").mapNotNull(::parseRawSession)
        val hasMore = flag(root, "has_more") && sessions.isNotEmpty()
        val nextCursor = if (hasMore) sessions.last().sessionTsMicros.toString() else null
        return ParsedImSessions(
            sessions = sessions,
            nextCursor = nextCursor,
            hasMore = hasMore && nextCursor != null,
        )
    }

    fun toConversationPage(
        parsed: ParsedImSessions,
        cards: Map<Long, UserSummary>,
        cardsLoaded: Boolean,
    ): ConversationPage {
        val conversations = parsed.sessions.map { session ->
            val card = cards[session.talkerId]
            val isSystem = session.systemMsgType != 0 || (cardsLoaded && card == null)
            val name = card?.name?.takeIf { it.isNotBlank() } ?: session.accountName
            val avatar = safeUrl(card?.avatarUrl?.takeIf { it.isNotBlank() } ?: session.accountAvatar)
            val preview = session.lastMsg?.let(::previewOfRawMessage).orEmpty()
            Conversation(
                sessionId = session.talkerId.toString(),
                peerMid = session.talkerId,
                peerName = name,
                avatarUrl = avatar,
                lastMessagePreview = preview,
                lastTimeSec = session.sessionTsMicros / MICROS_PER_SECOND,
                unreadCount = session.unreadCount.coerceAtLeast(0),
                sessionType = session.sessionType,
                ackSeqno = session.ackSeqno,
                maxSeqno = session.maxSeqno,
                isSystem = isSystem,
                isPinned = session.isPinned,
            )
        }
        return ConversationPage(
            conversations = conversations,
            nextCursor = parsed.nextCursor,
            end = !parsed.hasMore || parsed.nextCursor == null,
        )
    }

    fun parseUserCards(data: JsonElement?): List<UserSummary> {
        val items = when (data) {
            is JsonArray -> data.mapNotNull { it as? JsonObject }
            is JsonObject -> data.objects("items").ifEmpty { data.objects("cards") }
            else -> emptyList()
        }
        return items.mapNotNull { item ->
            val mid = item.longOrNull("mid") ?: item.longOrNull("uid") ?: return@mapNotNull null
            UserSummary(
                mid = mid,
                name = item.stringOrNull("name") ?: item.stringOrNull("uname").orEmpty(),
                avatarUrl = safeUrl(
                    item.stringOrNull("face") ?: item.stringOrNull("avatar") ?: item.stringOrNull("pic_url"),
                ),
            )
        }
    }

    fun parseHistory(data: JsonObject?, talkerId: Long): MessageHistoryPage {
        val root = data ?: return MessageHistoryPage()
        val rawMessages = root.objects("messages").map(::parseRawMessage)
        val emotes = parseEmotes(root.objects("e_infos"))
        val seqnos = rawMessages.map { it.msgSeqno }.filter { it > 0L }
        val oldestSeqno = seqnos.minOrNull()
        val newestSeqno = seqnos.maxOrNull()
        val messages = rawMessages.asReversed()
            .filter { it.msgType != MSG_TYPE_WITHDRAW }
            .map { raw -> mapMessage(raw, talkerId, emotes) }
        return MessageHistoryPage(
            messages = messages,
            hasMore = flag(root, "has_more"),
            oldestSeqno = oldestSeqno,
            newestSeqno = newestSeqno,
        )
    }

    fun parseSendAck(data: JsonObject?): MessageSendResult {
        val root = data ?: return MessageSendResult()
        val msgId = root.stringOrNull("msg_key")?.takeIf { it.isNotBlank() }
            ?: root.stringOrNull("msg_id")?.takeIf { it.isNotBlank() }
        val serverTime = root.longOrNull("ts")
            ?: root.longOrNull("timestamp")
            ?: root.longOrNull("msg_timestamp")
        return MessageSendResult(msgId = msgId, serverTimeSec = serverTime)
    }

    fun parseSingleUnread(data: JsonObject?): Int {
        val root = data ?: return 0
        return listOf(
            "follow_unread",
            "unfollow_unread",
            "dustbin_unread",
            "biz_msg_follow_unread",
            "biz_msg_unfollow_unread",
            "custom_unread",
        ).sumOf { root.int(it).coerceAtLeast(0) }
    }

    fun parseGroupUnread(data: JsonObject?): Int =
        data?.int("unread_count")?.coerceAtLeast(0) ?: 0

    fun mapError(code: Int, message: String): AppError = when (code) {
        21020, 21046 -> AppError.Api(code, message, ApiErrorKind.RateLimited)
        21015, 21047, 25003, 25005 -> AppError.Api(code, message, ApiErrorKind.Forbidden)
        else -> BiliErrorMapper.map(code, message)
            ?: AppError.Api(code, message, ApiErrorKind.Unknown)
    }

    private fun parseRawSession(item: JsonObject): RawImSession? {
        val talkerId = item.longOrNull("talker_id")?.takeIf { it > 0L } ?: return null
        val account = item.obj("account_info")
        val systemMsgType = item.intOrNull("system_msg_type")
            ?: account?.intOrNull("system_msg_type")
            ?: 0
        val topTs = item.longOrNull("top_ts") ?: 0L
        val isTop = item.boolOrNull("is_top") == true || topTs > 0L
        val unread = item.intOrNull("unread_count")
            ?: item.obj("unread_style")?.intOrNull("count")
            ?: 0
        return RawImSession(
            talkerId = talkerId,
            sessionType = item.intOrNull("session_type") ?: 1,
            sessionTsMicros = item.longOrNull("session_ts") ?: 0L,
            lastMsg = item.obj("last_msg")?.let(::parseRawMessage),
            systemMsgType = systemMsgType,
            accountName = account?.stringOrNull("name").orEmpty(),
            accountAvatar = account?.stringOrNull("pic_url")?.takeIf { it.isNotBlank() }
                ?: account?.stringOrNull("face").orEmpty(),
            unreadCount = unread,
            ackSeqno = item.longOrNull("ack_seqno") ?: 0L,
            maxSeqno = item.longOrNull("max_seqno") ?: 0L,
            isPinned = isTop,
        )
    }

    private fun parseRawMessage(item: JsonObject): RawImMessage = RawImMessage(
        senderUid = item.longOrNull("sender_uid") ?: 0L,
        msgType = item.intOrNull("msg_type") ?: 0,
        content = item.stringOrNull("content").orEmpty(),
        msgSeqno = item.longOrNull("msg_seqno") ?: 0L,
        msgStatus = item.intOrNull("msg_status") ?: 0,
        timestampSec = item.longOrNull("timestamp") ?: 0L,
        msgKey = item.stringOrNull("msg_key")?.takeIf { it.isNotBlank() }
            ?: item.stringOrNull("msg_id").orEmpty(),
    )

    private fun parseEmotes(items: List<JsonObject>): Map<String, EmoteInfo> =
        items.mapNotNull { item ->
            val text = item.stringOrNull("text")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val rawUrl = listOf("webp_url", "gif_url", "uri", "url")
                .mapNotNull { key -> item.stringOrNull(key)?.takeIf { it.isNotBlank() } }
                .firstOrNull { safeUrl(it).isNotEmpty() }
                ?: return@mapNotNull null
            EmoteInfo(
                text = text,
                url = safeUrl(rawUrl),
                size = (item.intOrNull("size") ?: 1).coerceIn(1, 2),
            )
        }.associateBy { it.text }

    private fun mapMessage(
        raw: RawImMessage,
        talkerId: Long,
        emotes: Map<String, EmoteInfo>,
    ): Message {
        val sessionId = talkerId.toString()
        val msgId = raw.msgKey.takeIf { it.isNotBlank() }
            ?: if (raw.msgSeqno > 0L) "seq-${raw.msgSeqno}" else ""
        val withdrawn = raw.msgStatus == 1 || raw.msgStatus == 2
        val parsed = if (withdrawn) {
            ParsedImContent(kind = MessageKind.Hint, text = "消息已撤回")
        } else {
            parseContent(raw.msgType, raw.content, emotes)
        }
        return Message(
            msgId = msgId,
            sessionId = sessionId,
            senderUid = raw.senderUid,
            timestampSec = raw.timestampSec,
            kind = parsed.kind,
            content = parsed.text,
            state = MessageState.Sent,
            localId = null,
            rawType = raw.msgType.toString(),
            seqno = raw.msgSeqno,
            spans = parsed.spans,
            imageUrl = parsed.imageUrl,
            imageWidth = parsed.imageWidth,
            imageHeight = parsed.imageHeight,
            title = parsed.title,
            subtitle = parsed.subtitle,
            coverUrl = parsed.coverUrl,
            jumpUrl = parsed.jumpUrl,
            bvid = parsed.bvid,
            durationSec = parsed.durationSec,
        )
    }

    private fun previewOfRawMessage(raw: RawImMessage): String {
        if (raw.msgType == MSG_TYPE_WITHDRAW) return ""
        if (raw.msgStatus == 1 || raw.msgStatus == 2) return "已撤回"
        return previewOf(parseContent(raw.msgType, raw.content, emptyMap()))
    }

    private fun previewOf(content: ParsedImContent): String = when (content.kind) {
        MessageKind.Text -> content.spans
            .joinToString("") { it.text }
            .ifBlank { content.text }
            .trim()
        MessageKind.Image -> "图片消息"
        MessageKind.Sticker -> "表情"
        MessageKind.VideoCard -> content.title.takeIf { it.isNotBlank() }?.let { "[视频] $it" } ?: "视频消息"
        MessageKind.DynamicCard -> content.title.takeIf { it.isNotBlank() }?.let { "[动态] $it" } ?: "动态消息"
        MessageKind.ArticleCard -> content.title.takeIf { it.isNotBlank() }?.let { "[专栏] $it" } ?: "专栏消息"
        MessageKind.LinkCard -> content.title.takeIf { it.isNotBlank() }?.let { "[链接] $it" } ?: "链接消息"
        MessageKind.Notice -> content.title.ifBlank { content.text }.ifBlank { "系统通知" }
        MessageKind.Hint -> content.text
        MessageKind.Card -> "卡片消息"
        MessageKind.Unknown -> "暂不支持的消息类型"
    }

    private fun parseContent(
        msgType: Int,
        raw: String,
        emotes: Map<String, EmoteInfo>,
    ): ParsedImContent {
        val obj = runCatching { BiliJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        if (obj == null) {
            // 系统提示的 content 也是 JSON，但个别通知类型可能直接给纯文本，安全保留。
            if (msgType == 10) return ParsedImContent(kind = MessageKind.Notice, text = raw)
            return unsupported()
        }
        fun field(key: String): String = obj.stringOrNull(key).orEmpty()
        fun nested(key: String, inner: String): String = obj.obj(key)?.stringOrNull(inner).orEmpty()
        return when (msgType) {
            1 -> {
                val text = field("content")
                ParsedImContent(
                    kind = MessageKind.Text,
                    text = text,
                    spans = parseTextSpans(text, emotes),
                )
            }

            2, 6 -> {
                val url = safeUrl(field("url"))
                if (url.isEmpty()) {
                    unsupported()
                } else {
                    ParsedImContent(
                        kind = if (msgType == 6) MessageKind.Sticker else MessageKind.Image,
                        text = if (msgType == 6) "表情" else "图片消息",
                        imageUrl = url,
                        imageWidth = dimension(field("width")),
                        imageHeight = dimension(field("height")),
                    )
                }
            }

            7 -> parseShare(obj, ::field, ::nested)

            10 -> {
                val jumpText = nested("jump_uri_config", "text").ifBlank { field("jump_text") }
                val jumpUrl = safeUrl(
                    nested("jump_uri_config", "web_uri")
                        .ifBlank { nested("jump_uri_config", "all_uri") }
                        .ifBlank { field("jump_uri") },
                )
                ParsedImContent(
                    kind = MessageKind.Notice,
                    text = field("text"),
                    title = field("title"),
                    subtitle = jumpText,
                    coverUrl = safeUrl(field("cover")).ifBlank { safeUrl(field("pic_url")) },
                    jumpUrl = jumpUrl,
                )
            }

            11 -> {
                val bvid = field("bvid")
                if (bvid.isEmpty()) {
                    unsupported()
                } else {
                    val note = nested("attach_msg", "content")
                        .replace(Regex("""^UP主赠言[：:]\s*"""), "")
                        .trim()
                    ParsedImContent(
                        kind = MessageKind.VideoCard,
                        text = field("title").ifBlank { "视频" },
                        title = field("title"),
                        subtitle = note,
                        coverUrl = safeUrl(field("cover")),
                        jumpUrl = "https://www.bilibili.com/video/$bvid",
                        bvid = bvid,
                        durationSec = parseDurationSeconds(obj["times"]),
                    )
                }
            }

            12 -> {
                val rid = field("rid")
                val cover = (obj["image_urls"] as? JsonArray)
                    ?.firstOrNull()
                    ?.asStringOrNull()
                    .orEmpty()
                val explicitUrl = safeUrl(field("jump_url")).ifBlank { safeUrl(field("url")) }
                ParsedImContent(
                    kind = MessageKind.ArticleCard,
                    text = field("title").ifBlank { "专栏" },
                    title = field("title"),
                    subtitle = field("summary"),
                    coverUrl = safeUrl(cover),
                    jumpUrl = if (rid.isNotEmpty()) "https://www.bilibili.com/read/cv$rid" else explicitUrl,
                )
            }

            13 -> {
                val url = safeUrl(field("jump_url"))
                ParsedImContent(
                    kind = MessageKind.LinkCard,
                    text = field("title").ifBlank { "链接" },
                    title = field("title"),
                    coverUrl = safeUrl(field("pic_url")),
                    jumpUrl = url,
                )
            }

            14 -> {
                val url = safeUrl(field("url"))
                ParsedImContent(
                    kind = MessageKind.LinkCard,
                    text = field("title").ifBlank { "链接" },
                    title = field("title"),
                    subtitle = field("author"),
                    coverUrl = safeUrl(field("cover")),
                    jumpUrl = url,
                )
            }

            18 -> {
                val rawSegments = field("content")
                val parsedText = runCatching {
                    val array = BiliJson.parseToJsonElement(rawSegments) as? JsonArray
                        ?: return@runCatching ""
                    array.mapNotNull { (it as? JsonObject)?.stringOrNull("text") }.joinToString("")
                }.getOrDefault("")
                val text = parsedText.ifBlank {
                    if (rawSegments.trimStart().startsWith("[")) "" else rawSegments
                }
                ParsedImContent(kind = MessageKind.Hint, text = text)
            }

            else -> unsupported()
        }
    }

    private fun parseShare(
        obj: JsonObject,
        field: (String) -> String,
        nested: (String, String) -> String,
    ): ParsedImContent {
        val id = field("id")
        val title = field("title").ifBlank { field("headline") }
        val author = field("author")
        val thumb = safeUrl(field("thumb"))
        val source = field("source").toIntOrNull()
        val bvid = field("bvid")
        if (bvid.isNotEmpty()) {
            return ParsedImContent(
                kind = MessageKind.VideoCard,
                text = title.ifBlank { "视频" },
                title = title,
                subtitle = author,
                coverUrl = thumb,
                jumpUrl = "https://www.bilibili.com/video/$bvid",
                bvid = bvid,
            )
        }
        if (source == 6 && id.isNotEmpty()) {
            return ParsedImContent(
                kind = MessageKind.ArticleCard,
                text = title.ifBlank { "专栏" },
                title = title,
                subtitle = author,
                coverUrl = thumb,
                jumpUrl = "https://www.bilibili.com/read/cv$id",
            )
        }
        val url = safeUrl(field("url")).ifBlank {
            if (source == 11 && id.isNotEmpty()) safeUrl("https://t.bilibili.com/$id") else ""
        }
        if (url.isEmpty()) {
            // 动态分享可能没有 url，但仍有 id/标题与封面，展示为不可点击的卡片。
            if (source == 11 && id.isNotEmpty()) {
                return ParsedImContent(
                    kind = MessageKind.DynamicCard,
                    text = title.ifBlank { "动态" },
                    title = title,
                    subtitle = author,
                    coverUrl = thumb,
                )
            }
            return unsupported()
        }
        return if (source == 11) {
            ParsedImContent(
                kind = MessageKind.DynamicCard,
                text = title.ifBlank { "动态" },
                title = title,
                subtitle = author,
                coverUrl = thumb,
                jumpUrl = url,
            )
        } else {
            ParsedImContent(
                kind = MessageKind.LinkCard,
                text = title.ifBlank { "链接" },
                title = title,
                subtitle = author,
                coverUrl = thumb,
                jumpUrl = url,
            )
        }
    }

    private fun parseTextSpans(
        text: String,
        emotes: Map<String, EmoteInfo>,
    ): List<MessageSpan> {
        if (text.isEmpty()) return emptyList()
        val spans = mutableListOf<MessageSpan>()
        fun addText(value: String) {
            if (value.isEmpty()) return
            val last = spans.lastOrNull()
            if (last is MessageSpan.Text) {
                spans[spans.lastIndex] = last.copy(text = last.text + value)
            } else {
                spans.add(MessageSpan.Text(value))
            }
        }
        var last = 0
        for (match in TOKEN_PATTERN.findAll(text)) {
            if (match.range.first > last) addText(text.substring(last, match.range.first))
            val token = match.value
            val emote = emotes[token]
            when {
                token.startsWith("[") && emote != null -> {
                    spans.add(
                        MessageSpan.Emoji(
                            text = emote.text,
                            url = emote.url,
                            size = emote.size.toFloat(),
                        ),
                    )
                }

                token.startsWith("@") -> {
                    spans.add(MessageSpan.Mention(text = token))
                }

                else -> {
                    val trimmed = token.trimEnd(*URL_TRAILING_CHARS)
                    val url = safeUrl(trimmed)
                    if (url.isNotEmpty()) {
                        spans.add(MessageSpan.Link(text = trimmed, url = url))
                        if (trimmed.length < token.length) addText(token.substring(trimmed.length))
                    } else {
                        addText(token)
                    }
                }
            }
            last = match.range.last + 1
        }
        if (last < text.length) addText(text.substring(last))
        return spans
    }

    private fun unsupported(): ParsedImContent = ParsedImContent(
        kind = MessageKind.Unknown,
        text = UNSUPPORTED_TEXT,
    )

    private fun dimension(raw: String): Int =
        raw.toDoubleOrNull()?.toInt()?.coerceAtLeast(0) ?: 0

    private fun flag(obj: JsonObject, key: String): Boolean {
        obj.boolOrNull(key)?.let { return it }
        return (obj.intOrNull(key) ?: 0) != 0
    }

    internal fun safeUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return ""
        val lower = trimmed.lowercase()
        val normalized = when {
            lower.startsWith("//") -> "https:$trimmed"
            lower.startsWith("http://") -> "https://" + trimmed.substring(7)
            lower.startsWith("https://") -> trimmed
            else -> return ""
        }
        return if (normalized.length <= "https://".length) "" else normalized
    }

    private val TOKEN_PATTERN = Regex("""\[[^\[\]]+]|https?://[^\s]+|@[A-Za-z0-9_\u4e00-\u9fa5-]{1,24}""")
    private val URL_TRAILING_CHARS = charArrayOf(
        '.', ',', ';', '!', '?', ':', '，', '。', '；', '！', '？', '、',
        ')', '）', ']', '】', '》', '"', '\'',
    )
}
