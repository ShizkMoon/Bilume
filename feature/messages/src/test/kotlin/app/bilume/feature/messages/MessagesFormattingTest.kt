package app.bilume.feature.messages

import app.bilume.core.model.Message
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageState
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MessagesFormattingTest {

    private val zone = ZoneOffset.UTC

    private fun epoch(iso: String): Long = Instant.parse(iso).epochSecond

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
}
