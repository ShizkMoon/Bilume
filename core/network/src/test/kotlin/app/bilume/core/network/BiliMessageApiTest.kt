package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageSpan
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.Closeable
import java.net.URLDecoder
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class BiliMessageApiTest {

    private val nowSec = 1_702_204_169L
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private class Harness(
        val api: KtorBiliApi,
        val apiClient: ApiClient,
        val requests: MutableList<HttpRequestData>,
        val authErrors: MutableList<AppError>,
    ) : Closeable {
        override fun close() {
            apiClient.close()
        }
    }

    private fun harness(
        cookies: List<StoredCookie> = loggedInCookies(),
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): Harness {
        val store = InMemoryCookieStore(cookies)
        val jar = BiliCookieJar(store, nowMs = { nowSec * 1000L })
        val requests = mutableListOf<HttpRequestData>()
        val authErrors = mutableListOf<AppError>()
        val engine = MockEngine { request ->
            requests.add(request)
            handler(request)
        }
        val httpClient = ApiClientFactory.createHttpClient(cookieJar = jar, engine = engine)
        val apiClient = ApiClient(
            httpClient = httpClient,
            retryPolicy = RetryPolicy(),
            sleeper = {},
            jitter = { 0L },
        )
        val api = KtorBiliApi(
            apiClient = apiClient,
            cookieJar = jar,
            dispatcherProvider = DefaultDispatcherProvider(),
            clockSeconds = { nowSec },
            clockMillis = { nowSec * 1000L },
            onAuthRequired = { error, _ -> authErrors += error },
        )
        return Harness(api, apiClient, requests, authErrors)
    }

    private fun cookie(name: String, value: String) = StoredCookie(
        name = name,
        value = value,
        domain = "bilibili.com",
        path = "/",
        hostOnly = false,
    )

    private fun loggedInCookies(csrf: String = "csrf-token") = listOf(
        cookie("bili_jct", csrf),
        cookie("DedeUserID", "42"),
    )

    private fun MockRequestHandleScope.json(content: String) =
        respond(content = content, status = HttpStatusCode.OK, headers = jsonHeaders)

    private fun formParams(bodyText: String): Map<String, String> =
        bodyText.split("&").filter { it.isNotEmpty() }.associate { pair ->
            val index = pair.indexOf('=')
            val rawKey = if (index >= 0) pair.substring(0, index) else pair
            val rawValue = if (index >= 0) pair.substring(index + 1) else ""
            URLDecoder.decode(rawKey, Charsets.UTF_8) to URLDecoder.decode(rawValue, Charsets.UTF_8)
        }

    private val sessionsJson = """
        {
          "code": 0,
          "message": "0",
          "data": {
            "has_more": 1,
            "session_list": [
              {
                "talker_id": 1001,
                "session_type": 1,
                "session_ts": 1702204169000000,
                "unread_count": 3,
                "ack_seqno": 5,
                "max_seqno": 7,
                "is_top": true,
                "account_info": {
                  "name": "旧昵称",
                  "pic_url": "//i0.hdslb.com/old.jpg"
                },
                "last_msg": {
                  "sender_uid": 1001,
                  "msg_type": 1,
                  "content": "{\"content\":\"在吗\"}",
                  "timestamp": 1702204169,
                  "msg_status": 0
                }
              },
              {
                "talker_id": 2002,
                "session_type": 1,
                "session_ts": 1702204100000000,
                "system_msg_type": 0,
                "account_info": {
                  "name": "卡片用户",
                  "pic_url": "https://i0.hdslb.com/card.jpg"
                },
                "last_msg": {
                  "sender_uid": 2002,
                  "msg_type": 2,
                  "content": "{\"url\":\"//i0.hdslb.com/pic.jpg\",\"width\":800,\"height\":600}",
                  "timestamp": 1702204100,
                  "msg_status": 0
                }
              },
              {
                "talker_id": 3003,
                "session_type": 1,
                "session_ts": 1702204000000000,
                "system_msg_type": 1,
                "account_info": {
                  "name": "系统消息",
                  "pic_url": ""
                },
                "last_msg": {
                  "sender_uid": 3003,
                  "msg_type": 1,
                  "content": "{\"content\":\"通知\"}",
                  "timestamp": 1702204000,
                  "msg_status": 0
                }
              }
            ]
          }
        }
    """.trimIndent()

    private val cardsJson = """
        {
          "code": 0,
          "message": "0",
          "data": [
            {"mid": 1001, "name": "新昵称", "face": "//i0.hdslb.com/new.jpg"},
            {"mid": 2002, "name": "卡片用户", "face": "https://i0.hdslb.com/card.jpg"}
          ]
        }
    """.trimIndent()

    @Test
    fun `sessions fetch cards params merge peer info unread pinned and next cursor`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.IM_SESSIONS -> json(sessionsJson)
                ProtocolConfig.Paths.IM_USER_CARDS -> json(cardsJson)
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        try {
            val page = assertIs<AppResult.Success<*>>(h.api.messageSessions()).value
            val result = page as app.bilume.core.model.ConversationPage
            assertEquals(3, result.conversations.size)
            assertFalse(result.end)
            assertEquals("1702204000000000", result.nextCursor)

            val peer = result.conversations[0]
            assertEquals("1001", peer.sessionId)
            assertEquals(1001L, peer.peerMid)
            assertEquals("新昵称", peer.peerName)
            assertEquals("https://i0.hdslb.com/new.jpg", peer.avatarUrl)
            assertEquals("在吗", peer.lastMessagePreview)
            assertEquals(1702204169L, peer.lastTimeSec)
            assertEquals(3, peer.unreadCount)
            assertEquals(5L, peer.ackSeqno)
            assertEquals(7L, peer.maxSeqno)
            assertTrue(peer.isPinned)
            assertFalse(peer.isSystem)

            val imagePeer = result.conversations[1]
            assertEquals("图片消息", imagePeer.lastMessagePreview)
            assertEquals("卡片用户", imagePeer.peerName)
            assertFalse(imagePeer.isSystem)

            val system = result.conversations[2]
            assertTrue(system.isSystem)
            assertEquals("系统消息", system.peerName)
            assertEquals("3003", system.sessionId)

            val sessionsRequest = h.requests[0]
            assertEquals("GET", sessionsRequest.method.value)
            assertEquals("api.vc.bilibili.com", sessionsRequest.url.host)
            assertEquals("1", sessionsRequest.url.parameters["session_type"])
            assertEquals("1", sessionsRequest.url.parameters["group_fold"])
            assertEquals("0", sessionsRequest.url.parameters["unfollow_fold"])
            assertEquals("2", sessionsRequest.url.parameters["sort_rule"])
            assertEquals("web", sessionsRequest.url.parameters["mobi_app"])
            assertEquals(ProtocolConfig.MESSAGE_REFERER, sessionsRequest.headers["Referer"])
            assertNull(sessionsRequest.url.parameters["end_ts"])

            val cardsRequest = h.requests[1]
            assertEquals(ProtocolConfig.Paths.IM_USER_CARDS, cardsRequest.url.encodedPath)
            assertEquals("1001,2002", cardsRequest.url.parameters["uids"])
            assertEquals(ProtocolConfig.MESSAGE_REFERER, cardsRequest.headers["Referer"])
        } finally {
            h.close()
        }
    }

    @Test
    fun `sessions sends end ts cursor and falls back when cards fail`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.IM_SESSIONS -> json(sessionsJson)
                ProtocolConfig.Paths.IM_USER_CARDS -> json("{\"code\":-500,\"message\":\"卡片服务异常\"}")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        try {
            val pages = h.api.messageSessions(endTsMicros = 1_702_204_000_000L)
            val page = assertIs<AppResult.Success<app.bilume.core.model.ConversationPage>>(pages).value
            assertEquals("1702204000000", h.requests[0].url.parameters["end_ts"])
            assertEquals("旧昵称", page.conversations[0].peerName)
            assertEquals("https://i0.hdslb.com/old.jpg", page.conversations[0].avatarUrl)
            assertFalse(page.conversations[1].isSystem)
            assertTrue(page.conversations[2].isSystem)
        } finally {
            h.close()
        }
    }

    private val historyJson = """
        {
          "code": 0,
          "message": "0",
          "data": {
            "has_more": 1,
            "e_infos": [
              {"text": "[笑]", "webp_url": "//i0.hdslb.com/emoji/webp.webp", "size": 2}
            ],
            "messages": [
              {
                "sender_uid": 7,
                "msg_type": 1,
                "msg_seqno": 12,
                "msg_status": 0,
                "msg_key": "k-12",
                "timestamp": 1702204169,
                "content": "{\"content\":\"你好 @小明 [笑] https://example.com/a\"}"
              },
              {
                "sender_uid": 8,
                "msg_type": 6,
                "msg_seqno": 11,
                "msg_status": 0,
                "msg_key": "k-11",
                "timestamp": 1702204160,
                "content": "{\"url\":\"https://i0.hdslb.com/sticker.webp\",\"width\":\"120\",\"height\":\"120\"}"
              },
              {
                "sender_uid": 8,
                "msg_type": 2,
                "msg_seqno": 10,
                "msg_status": 0,
                "msg_key": "k-10",
                "timestamp": 1702204150,
                "content": "{\"url\":\"https://i0.hdslb.com/photo.jpg\",\"width\":800,\"height\":600}"
              },
              {
                "sender_uid": 7,
                "msg_type": 5,
                "msg_seqno": 9,
                "msg_status": 0,
                "msg_key": "k-9",
                "timestamp": 1702204140,
                "content": "{}"
              },
              {
                "sender_uid": 7,
                "msg_type": 1,
                "msg_seqno": 8,
                "msg_status": 2,
                "msg_key": "k-8",
                "timestamp": 1702204130,
                "content": "{\"content\":\"撤回内容\"}"
              },
              {
                "sender_uid": 7,
                "msg_type": 11,
                "msg_seqno": 7,
                "msg_status": 0,
                "msg_key": "k-7",
                "timestamp": 1702204120,
                "content": "{\"bvid\":\"BV1xx411c7mD\",\"title\":\"视频标题\",\"cover\":\"https://i0.hdslb.com/v.jpg\",\"times\":95,\"attach_msg\":{\"content\":\"UP主赠言：看看这个\"}}"
              },
              {
                "sender_uid": 7,
                "msg_type": 12,
                "msg_seqno": 6,
                "msg_status": 0,
                "msg_key": "k-6",
                "timestamp": 1702204110,
                "content": "{\"rid\":\"123\",\"title\":\"专栏标题\",\"summary\":\"摘要\",\"image_urls\":[\"https://i0.hdslb.com/a.jpg\"]}"
              },
              {
                "sender_uid": 7,
                "msg_type": 7,
                "msg_seqno": 5,
                "msg_status": 0,
                "msg_key": "k-5",
                "timestamp": 1702204100,
                "content": "{\"id\":\"456\",\"source\":11,\"title\":\"动态标题\",\"author\":\"UP\",\"thumb\":\"https://i0.hdslb.com/d.jpg\"}"
              },
              {
                "sender_uid": 7,
                "msg_type": 10,
                "msg_seqno": 4,
                "msg_status": 0,
                "msg_key": "k-4",
                "timestamp": 1702204090,
                "content": "{\"title\":\"系统通知\",\"text\":\"通知正文\",\"jump_uri_config\":{\"text\":\"查看\",\"web_uri\":\"https://example.com/n\"}}"
              },
              {
                "sender_uid": 8,
                "msg_type": 13,
                "msg_seqno": 3,
                "msg_status": 0,
                "msg_key": "k-3",
                "timestamp": 1702204080,
                "content": "{\"title\":\"链接标题\",\"pic_url\":\"https://i0.hdslb.com/l.jpg\",\"jump_url\":\"https://example.com/link\"}"
              },
              {
                "sender_uid": 8,
                "msg_type": 99,
                "msg_seqno": 2,
                "msg_status": 0,
                "msg_key": "k-2",
                "timestamp": 1702204070,
                "content": "{\"content\":\"未知\"}"
              }
            ]
          }
        }
    """.trimIndent()

    @Test
    fun `history reverses newest first filters recall and parses rich content`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.IM_MESSAGES -> json(historyJson)
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        try {
            val page = assertIs<AppResult.Success<app.bilume.core.model.MessageHistoryPage>>(
                h.api.messageHistory(talkerId = 1001L, beforeSeqno = 50L, size = 20),
            ).value

            assertEquals(listOf(2L, 3L, 4L, 5L, 6L, 7L, 8L, 10L, 11L, 12L), page.messages.map { it.seqno })
            assertTrue(page.hasMore)
            assertEquals(2L, page.oldestSeqno)
            assertEquals(12L, page.newestSeqno)

            val text = page.messages.last()
            assertEquals(MessageKind.Text, text.kind)
            assertEquals(7L, text.senderUid)
            assertEquals("k-12", text.msgId)
            assertTrue(text.spans.any { it is MessageSpan.Text && it.text.contains("你好") })
            assertTrue(text.spans.any { it is MessageSpan.Emoji && it.url == "https://i0.hdslb.com/emoji/webp.webp" && it.size == 2f })
            assertTrue(text.spans.any { it is MessageSpan.Mention && it.text == "@小明" })
            assertTrue(text.spans.any { it is MessageSpan.Link && it.url == "https://example.com/a" })

            val sticker = page.messages.first { it.seqno == 11L }
            assertEquals(MessageKind.Sticker, sticker.kind)
            assertEquals("https://i0.hdslb.com/sticker.webp", sticker.imageUrl)
            assertEquals(120, sticker.imageWidth)
            assertEquals(120, sticker.imageHeight)

            val image = page.messages.first { it.seqno == 10L }
            assertEquals(MessageKind.Image, image.kind)
            assertEquals("https://i0.hdslb.com/photo.jpg", image.imageUrl)
            assertEquals(800, image.imageWidth)
            assertEquals(600, image.imageHeight)

            val withdrawn = page.messages.first { it.seqno == 8L }
            assertEquals(MessageKind.Hint, withdrawn.kind)
            assertEquals("消息已撤回", withdrawn.content)
            assertTrue(page.messages.none { it.seqno == 9L })

            val video = page.messages.first { it.seqno == 7L }
            assertEquals(MessageKind.VideoCard, video.kind)
            assertEquals("视频标题", video.title)
            assertEquals("看看这个", video.subtitle)
            assertEquals("https://www.bilibili.com/video/BV1xx411c7mD", video.jumpUrl)
            assertEquals("BV1xx411c7mD", video.bvid)
            assertEquals(95L, video.durationSec)

            val article = page.messages.first { it.seqno == 6L }
            assertEquals(MessageKind.ArticleCard, article.kind)
            assertEquals("https://www.bilibili.com/read/cv123", article.jumpUrl)
            assertEquals("https://i0.hdslb.com/a.jpg", article.coverUrl)

            val dynamic = page.messages.first { it.seqno == 5L }
            assertEquals(MessageKind.DynamicCard, dynamic.kind)
            assertEquals("https://t.bilibili.com/456", dynamic.jumpUrl)

            val notice = page.messages.first { it.seqno == 4L }
            assertEquals(MessageKind.Notice, notice.kind)
            assertEquals("系统通知", notice.title)
            assertEquals("通知正文", notice.content)
            assertEquals("查看", notice.subtitle)
            assertEquals("https://example.com/n", notice.jumpUrl)

            val link = page.messages.first { it.seqno == 3L }
            assertEquals(MessageKind.LinkCard, link.kind)
            assertEquals("https://example.com/link", link.jumpUrl)

            val unknown = page.messages.first { it.seqno == 2L }
            assertEquals(MessageKind.Unknown, unknown.kind)
            assertEquals("不支持的消息类型，请到手机客户端查看", unknown.content)

            val request = h.requests.single()
            assertEquals("1001", request.url.parameters["talker_id"])
            assertEquals("1", request.url.parameters["session_type"])
            assertEquals("20", request.url.parameters["size"])
            assertEquals("1", request.url.parameters["sender_device_id"])
            assertEquals("50", request.url.parameters["end_seqno"])
            assertNull(request.url.parameters["begin_seqno"])
            assertEquals(ProtocolConfig.MESSAGE_REFERER, request.headers["Referer"])
        } finally {
            h.close()
        }
    }

    @Test
    fun `history after seqno sends begin seqno for newer messages`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.IM_MESSAGES -> json(
                    """{"code":0,"message":"0","data":{"has_more":false,"messages":[{"sender_uid":7,"msg_type":1,"msg_seqno":13,"msg_status":0,"msg_key":"k-13","timestamp":1702204180,"content":"{\"content\":\"新消息\"}"}]}}""",
                )
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        try {
            val page = assertIs<AppResult.Success<app.bilume.core.model.MessageHistoryPage>>(
                h.api.messageHistory(talkerId = 1001L, afterSeqno = 12L),
            ).value
            assertEquals(listOf(13L), page.messages.map { it.seqno })
            assertEquals("新消息", page.messages.single().content)
            val request = h.requests.single()
            assertEquals("12", request.url.parameters["begin_seqno"])
            assertNull(request.url.parameters["end_seqno"])
        } finally {
            h.close()
        }
    }

    @Test
    fun `send posts form with csrf cookie json content and parses ack`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.IM_SEND -> json(
                    """{"code":0,"message":"0","data":{"msg_key":"m-77","ts":1702204175}}""",
                )
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        try {
            val result = assertIs<AppResult.Success<app.bilume.core.model.MessageSendResult>>(
                h.api.messageSend(receiverId = 1001L, text = "你好"),
            ).value
            assertEquals("m-77", result.msgId)
            assertEquals(1702204175L, result.serverTimeSec)

            val request = h.requests.single()
            assertEquals("POST", request.method.value)
            assertEquals("api.vc.bilibili.com", request.url.host)
            assertEquals(ProtocolConfig.Paths.IM_SEND, request.url.encodedPath)
            assertEquals(ProtocolConfig.MESSAGE_REFERER, request.headers["Referer"])
            assertEquals(ProtocolConfig.MESSAGE_ORIGIN, request.headers["Origin"])
            val form = formParams(request.body.toByteArray().decodeToString())
            assertEquals("42", form["msg[sender_uid]"])
            assertEquals("1001", form["msg[receiver_id]"])
            assertEquals("1", form["msg[receiver_type]"])
            assertEquals("1", form["msg[msg_type]"])
            assertEquals("0", form["msg[msg_status]"])
            assertEquals(nowSec.toString(), form["msg[timestamp]"])
            assertEquals("{\"content\":\"你好\"}", form["msg[content]"])
            assertEquals("csrf-token", form["csrf"])
            assertEquals("csrf-token", form["csrf_token"])
            assertEquals("0", form["from_firework"])
            assertEquals("web", form["mobi_app"])
            val devId = form["msg[dev_id]"]
            assertNotNull(devId)
            assertEquals(devId, UUID.fromString(devId).toString())

            h.api.messageSend(receiverId = 1002L, text = "第二条")
            val secondForm = formParams(h.requests[1].body.toByteArray().decodeToString())
            assertNotEquals(devId, secondForm["msg[dev_id]"])
        } finally {
            h.close()
        }
    }

    @Test
    fun `send requires login cookies and surfaces auth failure`() = runTest {
        val h = harness(cookies = emptyList()) { request ->
            error("unexpected request path: ${request.url.encodedPath}")
        }
        try {
            val result = h.api.messageSend(receiverId = 1001L, text = "你好")
            val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
            assertEquals(-101, error.code)
            assertEquals(ApiErrorKind.Unauthorized, error.kind)
            assertEquals(1, h.authErrors.size)
            assertTrue(h.requests.isEmpty())
        } finally {
            h.close()
        }
    }

    @Test
    fun `send missing csrf cookie fails before network and ack posts ack seqno`() = runTest {
        val missing = harness(cookies = listOf(cookie("DedeUserID", "42"))) { request ->
            error("unexpected request path: ${request.url.encodedPath}")
        }
        try {
            val result = missing.api.messageSend(receiverId = 1001L, text = "你好")
            val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
            assertEquals(-111, error.code)
            assertEquals(ApiErrorKind.Unauthorized, error.kind)
            assertTrue(missing.requests.isEmpty())
        } finally {
            missing.close()
        }

        val ack = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.IM_ACK -> json("{\"code\":0,\"message\":\"0\",\"data\":{}}")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        try {
            assertEquals(AppResult.Success(Unit), ack.api.messageAck(talkerId = 1001L, ackSeqno = 102L))
            val request = ack.requests.single()
            assertEquals("POST", request.method.value)
            assertEquals("api.vc.bilibili.com", request.url.host)
            assertEquals(ProtocolConfig.MESSAGE_REFERER, request.headers["Referer"])
            val form = formParams(request.body.toByteArray().decodeToString())
            assertEquals("1001", form["talker_id"])
            assertEquals("1", form["session_type"])
            assertEquals("102", form["ack_seqno"])
            assertEquals("csrf-token", form["csrf"])
            assertEquals("csrf-token", form["csrf_token"])
        } finally {
            ack.close()
        }
    }

    @Test
    fun `unread sums single categories and group unread and cards parses`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.IM_SINGLE_UNREAD -> json(
                    """{"code":0,"message":"0","data":{"follow_unread":1,"unfollow_unread":2,"dustbin_unread":0,"biz_msg_follow_unread":2,"biz_msg_unfollow_unread":0,"custom_unread":1}}""",
                )
                ProtocolConfig.Paths.IM_GROUP_UNREAD -> json(
                    """{"code":0,"message":"0","data":{"unread_count":4}}""",
                )
                ProtocolConfig.Paths.IM_USER_CARDS -> json(
                    """{"code":0,"message":"0","data":[{"mid":1001,"name":"新昵称","face":"//i0.hdslb.com/new.jpg"}]}""",
                )
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        try {
            val unread = assertIs<AppResult.Success<Int>>(h.api.messageUnread()).value
            assertEquals(10, unread)
            assertEquals(2, h.requests.size)
            val single = h.requests[0]
            assertEquals(ProtocolConfig.Paths.IM_SINGLE_UNREAD, single.url.encodedPath)
            assertEquals("0", single.url.parameters["unread_type"])
            assertEquals("1", single.url.parameters["show_unfollow_list"])
            assertEquals("1", single.url.parameters["show_dustbin"])
            val group = h.requests[1]
            assertEquals(ProtocolConfig.Paths.IM_GROUP_UNREAD, group.url.encodedPath)
            assertEquals("web", group.url.parameters["mobi_app"])

            val cards = assertIs<AppResult.Success<List<app.bilume.core.model.UserSummary>>>(
                h.api.messageUserCards(listOf(1001L, 1001L, 1002L)),
            ).value
            assertEquals(listOf(1001L), cards.map { it.mid })
            assertEquals("新昵称", cards.single().name)
            assertEquals("https://i0.hdslb.com/new.jpg", cards.single().avatarUrl)
            assertEquals("1001,1002", h.requests[2].url.parameters["uids"])
        } finally {
            h.close()
        }
    }

    @Test
    fun `unread tolerates group failure and maps risk control errors`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.IM_SINGLE_UNREAD -> json(
                    """{"code":0,"message":"0","data":{"follow_unread":3}}""",
                )
                ProtocolConfig.Paths.IM_GROUP_UNREAD -> json(
                    """{"code":-500,"message":"服务异常"}""",
                )
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        try {
            assertEquals(3, assertIs<AppResult.Success<Int>>(h.api.messageUnread()).value)
        } finally {
            h.close()
        }

        val risk = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.IM_SESSIONS -> json("""{"code":21046,"message":"访问过于频繁"}""")
                ProtocolConfig.Paths.IM_MESSAGES -> json("""{"code":21015,"message":"权限不足"}""")
                ProtocolConfig.Paths.IM_SEND -> json("""{"code":-101,"message":"账号未登录"}""")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        try {
            val rate = assertIs<AppError.Api>(
                assertIs<AppResult.Failure>(risk.api.messageSessions()).error,
            )
            assertEquals(21046, rate.code)
            assertEquals(ApiErrorKind.RateLimited, rate.kind)

            val forbidden = assertIs<AppError.Api>(
                assertIs<AppResult.Failure>(risk.api.messageHistory(talkerId = 1001L)).error,
            )
            assertEquals(21015, forbidden.code)
            assertEquals(ApiErrorKind.Forbidden, forbidden.kind)

            val unauthorized = assertIs<AppError.Api>(
                assertIs<AppResult.Failure>(risk.api.messageSend(1001L, "text")).error,
            )
            assertEquals(-101, unauthorized.code)
            assertEquals(ApiErrorKind.Unauthorized, unauthorized.kind)
            assertEquals(1, risk.authErrors.size)
        } finally {
            risk.close()
        }
    }
}
