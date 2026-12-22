package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BiliNetworkTest {
    @Test
    fun `factory wires api cdn cookie jar and wbi key store`() = runTest {
        val engine = MockEngine {
            respond(
                content = """
                    {"code":0,"message":"0","data":{
                      "isLogin":true,"mid":900000001,"uname":"合成用户","face":"https://example.invalid/face.jpg",
                      "level_info":{"current_level":5},"vip_label":{"text":"年度大会员"},
                      "wbi_img":{"img_url":"https://example.invalid/bfs/wbi/7cd084941338484aae1ad9425b84077c.png",
                                 "sub_url":"https://example.invalid/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"}
                    }}
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val cookieStore = InMemoryCookieStore(
            listOf(StoredCookie(name = "buvid3", value = "seed-3", domain = "bilibili.com")),
        )
        val network = BiliNetwork.create(
            cookieStore = cookieStore,
            engine = engine,
            clockMillis = { 1_700_000_000_000L },
            clockSeconds = { 1_700_000_000L },
        )
        try {
            val nav = assertIs<AppResult.Success<NavState>>(network.api.nav()).value
            assertTrue(nav.isLogin)
            assertEquals(900_000_001L, nav.mid)
            assertEquals("7cd084941338484aae1ad9425b84077c", nav.wbiKeys?.imgKey)
            assertEquals("4932caff0ff746eab6f01bf08b70ac45", network.wbiKeyStore.get()?.subKey)
            assertEquals("seed-3", network.cookieJar.cookieValue("buvid3"))
        } finally {
            network.close()
        }
    }

    @Test
    fun `factory forwards auth failures to onAuthRequired`() = runTest {
        val notified = mutableListOf<AppError>()
        val engine = MockEngine {
            respond(
                content = """{"code":-101,"message":"账号未登录"}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val network = BiliNetwork.create(
            engine = engine,
            onAuthRequired = { notified += it },
        )
        try {
            val failure = assertIs<AppResult.Failure>(network.api.popular(1))
            assertEquals(
                AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized),
                failure.error,
            )
            assertEquals(listOf<AppError>(failure.error), notified)
        } finally {
            network.close()
        }
    }
}
