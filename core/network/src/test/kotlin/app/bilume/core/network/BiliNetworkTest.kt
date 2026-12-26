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
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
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
    fun `close flushes cookie store`() {
        val store = object : CookieStore {
            private val delegate = InMemoryCookieStore()
            var flushes = 0

            override fun readAll(): List<StoredCookie> = delegate.readAll()

            override fun writeAll(cookies: List<StoredCookie>) = delegate.writeAll(cookies)

            override fun flush() {
                flushes++
            }
        }
        val network = BiliNetwork.create(
            cookieStore = store,
            engine = MockEngine { respond("ok", HttpStatusCode.OK) },
        )
        network.cookieJar.saveFromResponse(
            "https://api.bilibili.com/".toHttpUrl(),
            listOf(
                Cookie.Builder()
                    .name("SESSDATA")
                    .value("v")
                    .domain("bilibili.com")
                    .path("/")
                    .build(),
            ),
        )

        network.close()

        assertEquals(1, store.flushes)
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
            onAuthRequired = { error, _ -> notified += error },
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

    @Test
    fun `network owns one shared resource set for api cdn and short link`() {
        val engine = MockEngine { respond("ok", HttpStatusCode.OK) }
        val network = BiliNetwork.create(engine = engine)
        val resources = network.networkResources
        try {
            assertSame(resources.dispatcher, network.cdnClient.okHttpClient.dispatcher)
            assertSame(resources.connectionPool, network.cdnClient.okHttpClient.connectionPool)
            assertSame(resources.dns, network.cdnClient.okHttpClient.dns)
            assertTrue(network.cdnClient.okHttpClient.cookieJar === CookieJar.NO_COOKIES)
            assertSame(resources.dispatcher, network.shortLinkClient.dispatcher)
            assertSame(resources.connectionPool, network.shortLinkClient.connectionPool)
            assertSame(resources.dns, network.shortLinkClient.dns)
            assertTrue(network.shortLinkClient.cookieJar === CookieJar.NO_COOKIES)
            assertFalse(resources.dispatcher.executorService.isShutdown)
        } finally {
            network.close()
        }
        assertTrue(resources.dispatcher.executorService.isShutdown)
        network.close()
    }

    @Test
    fun `injected network resources are borrowed and survive network close`() {
        val resources = NetworkResources()
        val engine = MockEngine { respond("ok", HttpStatusCode.OK) }
        val network = BiliNetwork.create(engine = engine, networkResources = resources)
        try {
            assertSame(resources, network.networkResources)
        } finally {
            network.close()
        }
        assertFalse(resources.dispatcher.executorService.isShutdown)
        resources.close()
        assertTrue(resources.dispatcher.executorService.isShutdown)
    }

    @Test
    fun `create accepts custom dns for owned resources`() {
        val customDns = CachingDns(clockMs = { 0L })
        val engine = MockEngine { respond("ok", HttpStatusCode.OK) }
        val network = BiliNetwork.create(engine = engine, dns = customDns)
        try {
            assertSame(customDns, network.networkResources.dns)
        } finally {
            network.close()
        }
    }

    @Test
    fun `legacy explicit cdn and short link clients are still closed with the network`() {
        val engine = MockEngine { respond("ok", HttpStatusCode.OK) }
        val cdn = CdnClient()
        val shortLink = ShortLinkResolver.createOkHttpClient()
        val network = BiliNetwork.create(
            engine = engine,
            cdnClient = cdn,
            shortLinkClient = shortLink,
        )
        network.close()
        assertTrue(cdn.okHttpClient.dispatcher.executorService.isShutdown)
        assertTrue(shortLink.dispatcher.executorService.isShutdown)
    }

    @Test
    fun `short link client sharing borrowed resources does not shut the shared dispatcher`() {
        val resources = NetworkResources()
        val shortLink = ShortLinkResolver.createOkHttpClient(resources = resources)
        val engine = MockEngine { respond("ok", HttpStatusCode.OK) }
        val network = BiliNetwork.create(
            engine = engine,
            networkResources = resources,
            shortLinkClient = shortLink,
        )
        network.close()
        assertFalse(resources.dispatcher.executorService.isShutdown)
        resources.close()
        assertTrue(resources.dispatcher.executorService.isShutdown)
    }
}
