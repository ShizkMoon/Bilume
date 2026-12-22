package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.MessageKind
import app.bilume.core.model.PgcEpisode
import app.bilume.core.model.PgcRights
import app.bilume.core.model.PgcSeason
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * T26 候选契约仅验证失败占位与 fixture 解析；不连接真实接口。
 */
@OptIn(T26Pending::class)
class T26PendingTest {
    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "缺少 fixture: $name" }
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    @Test
    fun `unfrozen api returns unknown api error without network calls`() = runTest {
        val api: T26PendingApi = UnfrozenT26PendingApi()
        val results = listOf(
            api.pgcSeason(seasonId = 1L),
            api.pgcSeason(epId = 2L),
            api.pgcSection(1L),
            api.pgcPlayUrl(1L),
            api.imSessions(),
            api.imMessages("s-1"),
            api.imSend("s-1", "text"),
            api.imUnread(),
            api.danmakuSend(1L, "text", 1000L),
        )
        for (result in results) {
            val failure = assertIs<AppResult.Failure>(result)
            val error = assertIs<AppError.Api>(failure.error)
            assertEquals(-1, error.code)
            assertEquals(ApiErrorKind.Unknown, error.kind)
            assertTrue(error.message.contains("T26"))
            assertTrue(error.message.contains("未冻结"))
        }
    }

    @Test
    fun `pgc season fixture parses result envelope and rights`() {
        val season = assertIs<AppResult.Success<PgcSeason>>(
            T26CandidateParser.parsePgcSeason(fixture("t26_pgc_season.json")),
        ).value
        assertEquals(40_001L, season.seasonId)
        assertEquals("合成番剧", season.title)
        assertEquals("https://i0.hdslb.com/bfs/bangumi/cover.jpg", season.cover)
        assertEquals(9.6, season.rating)
        assertEquals("合成简介", season.summary)
        assertEquals(2, season.total)
        assertTrue(season.isFinish)
        assertEquals(2, season.episodes.size)
        val first: PgcEpisode = season.episodes[0]
        assertEquals(50_001L, first.epId)
        assertEquals(60_001L, first.cid)
        assertEquals("第1话", first.title)
        assertEquals("序幕", first.longTitle)
        assertEquals(1_700_000_000L, first.pubTime)
        assertEquals(2, first.status)
        assertNull(first.badge)
        assertEquals(0L, first.aid)
        assertEquals(
            PgcRights(
                allowDemand = false,
                allowDm = true,
                allowDownload = false,
                areaLimit = 1,
                isPreview = true,
            ),
            season.rights,
        )
        assertTrue(season.sections.isEmpty())
    }

    @Test
    fun `pgc section fixture parses main episodes and section badge`() {
        val sections = assertIs<AppResult.Success<T26PgcSections>>(
            T26CandidateParser.parsePgcSections(fixture("t26_pgc_sections.json")),
        ).value
        assertEquals(1, sections.mainEpisodes.size)
        val main = sections.mainEpisodes.single()
        assertEquals(50_001L, main.epId)
        assertEquals(60_001L, main.cid)
        assertEquals("会员", main.badge)
        assertEquals(1, main.badgeType)
        assertEquals("仅大会员", main.badgeInfo)
        assertEquals(1, sections.sections.size)
        val section = sections.sections.single()
        assertEquals(1, section.type)
        assertEquals("预告", section.title)
        assertEquals(50_090L, section.episodes.single().epId)
        assertEquals("预告片", section.episodes.single().title)
    }

    @Test
    fun `pgc playurl fixture parses dash and drm flags`() {
        val play = assertIs<AppResult.Success<T26PgcPlayUrl>>(
            T26CandidateParser.parsePgcPlayUrl(fixture("t26_pgc_playurl.json")),
        ).value
        assertEquals(80, play.quality)
        assertEquals(listOf(80, 64), play.acceptQuality)
        assertFalse(play.isPreview)
        assertTrue(play.isDrm)
        val dash = assertNotNull(play.dash)
        assertEquals(1_440_000L, dash.durationMs)
        assertEquals(1, dash.video.size)
        assertEquals("https://upos.example.invalid/v.m4s", dash.video.single().baseUrl)
        assertEquals("avc1.640032", dash.video.single().codecs)
        assertTrue(play.durl.isEmpty())

        val missing = assertIs<AppResult.Failure>(T26CandidateParser.parsePgcPlayUrl("""{"code":0,"result":{}}"""))
        assertIs<AppError.Parse>(missing.error)
    }

    @Test
    fun `im sessions fixture previews text content and unread counts`() {
        val sessions = assertIs<AppResult.Success<List<T26ImSession>>>(
            T26CandidateParser.parseImSessions(fixture("t26_im_sessions.json")),
        ).value
        assertEquals(2, sessions.size)
        val first = sessions[0]
        assertEquals("s-1", first.sessionId)
        assertEquals(900_000_020L, first.peerMid)
        assertEquals("对方用户", first.peerName)
        assertEquals("https://i0.hdslb.com/bfs/face/peer.jpg", first.avatarUrl)
        assertEquals("最后一条消息", first.lastMessagePreview)
        assertEquals(1_700_001_234L, first.lastTimeSec)
        assertEquals(2, first.unreadCount)

        val second = sessions[1]
        assertEquals("s-2", second.sessionId)
        assertEquals("摘要文本", second.lastMessagePreview)
        assertEquals(1, second.unreadCount)
    }

    @Test
    fun `im messages fixture maps text card and unknown kinds`() {
        val page = assertIs<AppResult.Success<T26ImMessagesPage>>(
            T26CandidateParser.parseImMessages(fixture("t26_im_messages.json")),
        ).value
        assertEquals(3, page.messages.size)
        assertEquals("cursor-2", page.nextCursor)
        assertFalse(page.end)

        val text = page.messages[0]
        assertEquals("m-1", text.msgId)
        assertEquals(900_000_020L, text.senderUid)
        assertEquals(MessageKind.Text, text.kind)
        assertEquals("纯文本消息", text.content)
        assertEquals("1", text.rawType)

        val card = page.messages[1]
        assertEquals(MessageKind.Card, card.kind)
        assertEquals("[卡片消息]", card.content)
        assertEquals("6", card.rawType)

        val unknown = page.messages[2]
        assertEquals(MessageKind.Unknown, unknown.kind)
        assertEquals("[暂不支持的消息]", unknown.content)
        assertEquals("99", unknown.rawType)
    }

    @Test
    fun `im send ack unread and danmaku send fixtures parse`() {
        val ack = assertIs<AppResult.Success<T26ImSendAck>>(
            T26CandidateParser.parseImSend(fixture("t26_im_send.json")),
        ).value
        assertEquals("m-10", ack.msgId)
        assertEquals(1_700_002_000L, ack.serverTimeSec)

        val unread = assertIs<AppResult.Success<T26ImUnread>>(
            T26CandidateParser.parseImUnread("""{"code":0,"data":{"unread":3}}"""),
        ).value
        assertEquals(3, unread.unread)

        val danmaku = assertIs<AppResult.Success<T26DanmakuSendAck>>(
            T26CandidateParser.parseDanmakuSend(fixture("t26_danmaku_send.json")),
        ).value
        assertEquals(123_456_789L, danmaku.dmid)
        assertEquals(true, danmaku.visible)
    }

    @Test
    fun `t26 candidate parsers map business errors and tolerate empty payloads`() {
        val loginFailure = assertIs<AppResult.Failure>(
            T26CandidateParser.parseImMessages("""{"code":-101,"message":"账号未登录"}"""),
        )
        val error = assertIs<AppError.Api>(loginFailure.error)
        assertEquals(-101, error.code)
        assertEquals(ApiErrorKind.Unauthorized, error.kind)
        assertTrue(error.loginRequired)

        val emptySessions = assertIs<AppResult.Success<List<T26ImSession>>>(
            T26CandidateParser.parseImSessions("""{"code":0,"data":{}}"""),
        ).value
        assertTrue(emptySessions.isEmpty())

        val broken = assertIs<AppResult.Failure>(T26CandidateParser.parseImSessions("not-json"))
        assertIs<AppError.Parse>(broken.error)

        val emptyAck = assertIs<AppResult.Success<T26ImSendAck>>(
            T26CandidateParser.parseImSend("""{"code":0,"data":{}}"""),
        ).value
        assertNull(emptyAck.msgId)
        assertNull(emptyAck.serverTimeSec)
    }
}
