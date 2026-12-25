package app.bilume.feature.messages

import app.bilume.core.model.Message
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageSpan
import app.bilume.core.model.MessageState
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class MessagesFormattingTest {

    private val zone = ZoneOffset.UTC

    private fun epoch(iso: String): Long = Instant.parse(iso).epochSecond

    @Test
    fun `empty and logged out copy do not promise starting conversations`() {
        assertEquals("收到的私信会显示在这里", MSG_EMPTY_DESCRIPTION)
        assertFalse(MSG_EMPTY_DESCRIPTION.contains("发起私信"))
        assertEquals("登录后可查看会话并回复私信", MSG_LOGIN_DESCRIPTION)
    }

    @Test
    fun `conversation time covers recent today yesterday same year and older`() {
        val now = epoch("2026-12-22T16:00:00Z")

        assertEquals("刚刚", formatConversationTime(now - 30L, now, zone))
        assertEquals("5 分钟前", formatConversationTime(now - 300L, now, zone))
        assertEquals("09:05", formatConversationTime(epoch("2026-12-22T09:05:00Z"), now, zone))
        assertEquals("昨天", formatConversationTime(epoch("2026-12-21T20:00:00Z"), now, zone))
        assertEquals("09-18", formatConversationTime(epoch("2026-09-18T10:00:00Z"), now, zone))
        assertEquals("2025-12-31", formatConversationTime(epoch("2025-12-31T10:00:00Z"), now, zone))
        assertNull(formatConversationTime(0L, now, zone))
    }

    @Test
    fun `message time includes date when not today`() {
        val now = epoch("2026-12-22T16:00:00Z")

        assertEquals("09:05", formatMessageTime(epoch("2026-12-22T09:05:00Z"), now, zone))
        assertEquals("12-21 20:00", formatMessageTime(epoch("2026-12-21T20:00:00Z"), now, zone))
        assertEquals("2025-12-31 10:00", formatMessageTime(epoch("2025-12-31T10:00:00Z"), now, zone))
        assertNull(formatMessageTime(0L, now, zone))
    }

    @Test
    fun `bubbles group times by five minute gap and mark pending own`() {
        val now = epoch("2026-12-22T16:00:00Z")
        val base = epoch("2026-12-22T10:00:00Z")
        val server = listOf(
            Message(
                msgId = "m1",
                sessionId = "s1",
                senderUid = 7L,
                timestampSec = base,
                kind = MessageKind.Text,
                content = "hi",
                state = MessageState.Sent,
            ),
            Message(
                msgId = "m2",
                sessionId = "s1",
                senderUid = 8L,
                timestampSec = base + 120L,
                kind = MessageKind.Text,
                content = "yo",
                state = MessageState.Sent,
            ),
            Message(
                msgId = "m3",
                sessionId = "s1",
                senderUid = 7L,
                timestampSec = base + 300L,
                kind = MessageKind.Text,
                content = "five",
                state = MessageState.Sent,
            ),
            Message(
                msgId = "m4",
                sessionId = "s1",
                senderUid = 8L,
                timestampSec = base + 360L,
                kind = MessageKind.Unknown,
                content = "raw",
                state = MessageState.Sent,
            ),
        )
        val pending = listOf(
            Message(
                sessionId = "s1",
                senderUid = 0L,
                timestampSec = base + 660L,
                kind = MessageKind.Text,
                content = "local",
                state = MessageState.Sending,
                localId = "local-1",
            ),
            Message(
                sessionId = "other",
                senderUid = 0L,
                timestampSec = base + 700L,
                kind = MessageKind.Text,
                content = "not mine",
                state = MessageState.Sending,
                localId = "local-2",
            ),
        )

        val bubbles = buildMessageBubbles(
            serverMessages = server,
            pendingMessages = pending,
            sessionId = "s1",
            myMid = 7L,
            nowSec = now,
            zone = zone,
        )

        assertEquals(
            listOf("hi", "yo", "five", "不支持的消息类型，请到手机客户端查看", "local"),
            bubbles.map { it.text },
        )
        assertEquals(
            listOf("10:00", null, "10:05", null, "10:11"),
            bubbles.map { it.timeLabel },
        )
        assertEquals(listOf(true, false, true, false, true), bubbles.map { it.isOwn })
        assertEquals("local-1", bubbles.last().localId)
    }

    @Test
    fun `blank text becomes placeholder and card is not rendered raw`() {
        val now = epoch("2026-12-22T16:00:00Z")
        val bubbles = buildMessageBubbles(
            serverMessages = listOf(
                Message(
                    msgId = "m1",
                    sessionId = "s1",
                    timestampSec = now - 30L,
                    kind = MessageKind.Text,
                    content = "   ",
                ),
                Message(
                    msgId = "m2",
                    sessionId = "s1",
                    timestampSec = now - 20L,
                    kind = MessageKind.Card,
                    content = "卡片内容不应直接展示",
                ),
            ),
            pendingMessages = emptyList(),
            sessionId = "s1",
            myMid = 7L,
            nowSec = now,
            zone = zone,
        )

        assertEquals("（空消息）", bubbles[0].text)
        assertEquals("卡片消息暂不支持查看", bubbles[1].text)
    }

    @Test
    fun `rich message kinds map preview fields spans and fallbacks`() {
        val now = epoch("2026-12-22T16:00:00Z")
        val bubbles = buildMessageBubbles(
            serverMessages = listOf(
                Message(
                    msgId = "i1",
                    sessionId = "s1",
                    timestampSec = now - 60L,
                    kind = MessageKind.Image,
                    content = "图片消息",
                    imageUrl = "https://i0.hdslb.com/a.jpg",
                    imageWidth = 800,
                    imageHeight = 600,
                ),
                Message(
                    msgId = "v1",
                    sessionId = "s1",
                    timestampSec = now - 50L,
                    kind = MessageKind.VideoCard,
                    content = "视频标题",
                    title = "视频标题",
                    subtitle = "UP 主",
                    coverUrl = "https://i0.hdslb.com/v.jpg",
                    jumpUrl = "https://www.bilibili.com/video/BV1xx",
                    bvid = "BV1xx",
                    durationSec = 95L,
                ),
                Message(
                    msgId = "t1",
                    sessionId = "s1",
                    timestampSec = now - 40L,
                    kind = MessageKind.Notice,
                    content = "通知正文",
                    title = "系统通知",
                    subtitle = "查看",
                    jumpUrl = "https://example.com/n",
                ),
                Message(
                    msgId = "x1",
                    sessionId = "s1",
                    timestampSec = now - 30L,
                    kind = MessageKind.Text,
                    content = "你好 [笑]",
                    spans = listOf(
                        MessageSpan.Text("你好 "),
                        MessageSpan.Emoji(text = "[笑]", url = "https://i0.hdslb.com/e.webp", size = 2f),
                        MessageSpan.Mention("@小明", mid = 2L),
                        MessageSpan.Link("链接", "https://example.com/a"),
                    ),
                ),
            ),
            pendingMessages = emptyList(),
            sessionId = "s1",
            myMid = 7L,
            nowSec = now,
            zone = zone,
        )

        assertEquals(4, bubbles.size)
        val image = bubbles[0]
        assertEquals(MessageKind.Image, image.kind)
        assertEquals("图片消息", image.text)
        assertEquals("https://i0.hdslb.com/a.jpg", image.imageUrl)
        assertEquals(800, image.imageWidth)
        assertEquals(600, image.imageHeight)

        val video = bubbles[1]
        assertEquals(MessageKind.VideoCard, video.kind)
        assertEquals("视频标题", video.text)
        assertEquals("视频标题", video.title)
        assertEquals("UP 主", video.subtitle)
        assertEquals("https://i0.hdslb.com/v.jpg", video.coverUrl)
        assertEquals("https://www.bilibili.com/video/BV1xx", video.jumpUrl)
        assertEquals("BV1xx", video.bvid)
        assertEquals(95L, video.durationSec)

        val notice = bubbles[2]
        assertEquals(MessageKind.Notice, notice.kind)
        assertEquals("系统通知", notice.title)
        assertEquals("通知正文", notice.text)
        assertEquals("查看", notice.subtitle)

        val text = bubbles[3]
        assertEquals(MessageKind.Text, text.kind)
        assertEquals(4, text.spans.size)
        assertEquals(MessageSpan.Emoji("[笑]", "https://i0.hdslb.com/e.webp", 2f), text.spans[1])
    }

    @Test
    fun `server messages with different identities are not merged by payload`() {
        val first = Message(
            msgId = "m1",
            sessionId = "s1",
            senderUid = 7L,
            timestampSec = 100L,
            kind = MessageKind.Text,
            content = "同一秒",
            seqno = 1L,
        )
        val second = first.copy(msgId = "m2", seqno = 2L)

        val merged = mergeThreadMessages(listOf(first), listOf(second), myMid = 7L)

        assertEquals(listOf("m1", "m2"), merged.map { it.msgId })
    }

    @Test
    fun `optimistic message is not consumed by peer message with same payload`() {
        val local = Message(
            sessionId = "s1",
            senderUid = 7L,
            timestampSec = 100L,
            kind = MessageKind.Text,
            content = "在吗",
            state = MessageState.Sending,
            localId = "local-1",
        )
        val peer = Message(
            msgId = "m1",
            sessionId = "s1",
            senderUid = 8L,
            timestampSec = 100L,
            kind = MessageKind.Text,
            content = "在吗",
            seqno = 1L,
        )

        val merged = mergeThreadMessages(emptyList(), listOf(local, peer), myMid = 7L)

        assertEquals(2, merged.size)
        assertEquals(1, merged.count { it.localId == "local-1" })
        assertEquals(1, merged.count { it.msgId == "m1" })
    }

    @Test
    fun `optimistic message merges with own server echo`() {
        val local = Message(
            sessionId = "s1",
            senderUid = 7L,
            timestampSec = 100L,
            kind = MessageKind.Text,
            content = "在吗",
            state = MessageState.Sending,
            localId = "local-1",
        )
        val echo = Message(
            msgId = "m2",
            sessionId = "s1",
            senderUid = 7L,
            timestampSec = 101L,
            kind = MessageKind.Text,
            content = "在吗",
            seqno = 2L,
        )

        val merged = mergeThreadMessages(emptyList(), listOf(local, echo), myMid = 7L)

        assertEquals(listOf("m2"), merged.map { it.msgId })
    }

    @Test
    fun `one server echo consumes only one duplicate optimistic message`() {
        val first = optimisticMessage(localId = "local-1", content = "重复")
        val second = optimisticMessage(localId = "local-2", content = "重复")
        val echo = serverEcho(msgId = "m1", content = "重复", timestampSec = 101L)

        val merged = mergeThreadMessages(emptyList(), listOf(first, second, echo), myMid = 7L)

        assertEquals(2, merged.size)
        assertEquals(listOf("local-2"), merged.mapNotNull { it.localId })
        assertEquals(listOf("m1"), merged.map { it.msgId }.filter { it.isNotBlank() })
    }

    @Test
    fun `optimistic message with different server id is not consumed by payload`() {
        val local = optimisticMessage(
            localId = "local-2",
            content = "重复",
            msgId = "m2",
            state = MessageState.Sent,
            timestampSec = 102L,
        )
        val echo = serverEcho(msgId = "m1", content = "重复", timestampSec = 101L)

        val merged = mergeThreadMessages(emptyList(), listOf(local, echo), myMid = 7L)

        assertEquals(2, merged.size)
        assertEquals(listOf("m1"), merged.filter { it.localId == null }.map { it.msgId })
        assertEquals(listOf("local-2"), merged.mapNotNull { it.localId })
    }

    @Test
    fun `failed optimistic message stays visible next to same payload echo`() {
        val failed = optimisticMessage(
            localId = "local-2",
            content = "重复",
            state = MessageState.Failed,
            timestampSec = 101L,
        )
        val echo = serverEcho(msgId = "m1", content = "重复", timestampSec = 101L)

        val merged = mergeThreadMessages(emptyList(), listOf(failed, echo), myMid = 7L)

        assertEquals(2, merged.size)
        assertEquals(listOf("local-2"), merged.mapNotNull { it.localId })
    }

    @Test
    fun `optimistic message is not consumed by echo before send window`() {
        val local = optimisticMessage(localId = "local-1", content = "重复", timestampSec = 100L)
        val echo = serverEcho(msgId = "m1", content = "重复", timestampSec = 96L)

        val merged = mergeThreadMessages(emptyList(), listOf(local, echo), myMid = 7L)

        assertEquals(2, merged.size)
        assertEquals(listOf("local-1"), merged.mapNotNull { it.localId })
    }

    @Test
    fun `nearest echo pairing leaves later echo for next duplicate local message`() {
        val first = optimisticMessage(localId = "local-1", content = "重复", timestampSec = 100L)
        val second = optimisticMessage(localId = "local-2", content = "重复", timestampSec = 104L)
        val nearFirst = serverEcho(msgId = "m1", content = "重复", timestampSec = 101L)
        val nearSecond = serverEcho(msgId = "m2", content = "重复", timestampSec = 103L)

        val merged = mergeThreadMessages(
            emptyList(),
            listOf(first, second, nearFirst, nearSecond),
            myMid = 7L,
        )

        assertEquals(listOf("m1", "m2"), merged.map { it.msgId })
        assertEquals(emptyList(), merged.mapNotNull { it.localId })
    }

    private fun optimisticMessage(
        localId: String,
        content: String,
        timestampSec: Long = 100L,
        msgId: String = "",
        state: MessageState = MessageState.Sending,
    ): Message = Message(
        msgId = msgId,
        sessionId = "s1",
        senderUid = 7L,
        timestampSec = timestampSec,
        kind = MessageKind.Text,
        content = content,
        state = state,
        localId = localId,
    )

    private fun serverEcho(
        msgId: String,
        content: String,
        timestampSec: Long,
    ): Message = Message(
        msgId = msgId,
        sessionId = "s1",
        senderUid = 7L,
        timestampSec = timestampSec,
        kind = MessageKind.Text,
        content = content,
        state = MessageState.Sent,
        seqno = 1L,
    )
}
