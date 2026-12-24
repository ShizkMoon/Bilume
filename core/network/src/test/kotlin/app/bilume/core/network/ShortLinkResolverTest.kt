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
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ShortLinkResolverTest {
    private val bv = "BV1xx411c7mD"

    private val trustAllManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private class LocalSocketFactory(private val serverPort: Int) : SocketFactory() {
        private fun localSocket(): Socket = object : Socket() {
            override fun connect(endpoint: SocketAddress?) {
                connect(endpoint, 0)
            }

            override fun connect(endpoint: SocketAddress?, timeout: Int) {
                super.connect(InetSocketAddress("127.0.0.1", serverPort), timeout)
            }
        }

        override fun createSocket(): Socket = localSocket()
        override fun createSocket(host: String?, port: Int): Socket = localSocket()
        override fun createSocket(
            host: String?,
            port: Int,
            localHost: InetAddress?,
            localPort: Int,
        ): Socket = localSocket()

        override fun createSocket(host: InetAddress?, port: Int): Socket = localSocket()
        override fun createSocket(
            address: InetAddress?,
            port: Int,
            localAddress: InetAddress?,
            localPort: Int,
        ): Socket = localSocket()
    }

    private fun serverSslSocketFactory(): SSLSocketFactory {
        val keystore = KeyStore.getInstance("JKS")
        checkNotNull(javaClass.getResourceAsStream("/shortlink-test.jks")) { "缺少测试 keystore" }
            .use { keystore.load(it, "changeit".toCharArray()) }
        val keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keyManagerFactory.init(keystore, "changeit".toCharArray())
        return SSLContext.getInstance("TLS").apply {
            init(keyManagerFactory.keyManagers, null, null)
        }.socketFactory
    }

    private fun testClient(server: MockWebServer, readTimeoutMs: Long = 5_000L): OkHttpClient {
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustAllManager), null)
        }
        return OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(false)
            .dns { listOf(InetAddress.getByName("127.0.0.1")) }
            .socketFactory(LocalSocketFactory(server.port))
            .sslSocketFactory(sslContext.socketFactory, trustAllManager)
            .hostnameVerifier { _, _ -> true }
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(5_000L, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun network(shortLinkClient: OkHttpClient, cookieStore: CookieStore = InMemoryCookieStore()): BiliNetwork {
        val engine = MockEngine {
            respond(
                content = """{"code":0,"data":{}}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        return BiliNetwork.create(
            cookieStore = cookieStore,
            engine = engine,
            shortLinkClient = shortLinkClient,
        )
    }

    private inline fun withServer(block: (MockWebServer) -> Unit) {
        val server = MockWebServer()
        server.useHttps(serverSslSocketFactory(), false)
        server.start()
        try {
            block(server)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `default short link client follows redirects without cookies`() {
        val client = ShortLinkResolver.createOkHttpClient()
        try {
            assertTrue(client.cookieJar === CookieJar.NO_COOKIES)
            assertTrue(client.followRedirects)
            assertTrue(client.followSslRedirects)
            assertNull(client.cache)
            assertEquals(ProtocolConfig.REQUEST_TIMEOUT_MS, client.callTimeoutMillis.toLong())
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    @Test
    fun `short link client built from shared resources keeps cookie and redirect policy`() {
        val resources = NetworkResources()
        try {
            val client = ShortLinkResolver.createOkHttpClient(resources = resources)
            assertSame(resources.dispatcher, client.dispatcher)
            assertSame(resources.connectionPool, client.connectionPool)
            assertSame(resources.dns, client.dns)
            assertTrue(client.cookieJar === CookieJar.NO_COOKIES)
            assertTrue(client.followRedirects)
            assertTrue(client.followSslRedirects)
            assertNull(client.cache)
            assertEquals(ProtocolConfig.REQUEST_TIMEOUT_MS, client.callTimeoutMillis.toLong())
        } finally {
            resources.close()
        }
    }

    @Test
    fun `resolves b23 redirect to whitelisted bilibili url without sending cookies`() = runTest {
        withServer { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", "https://www.bilibili.com/video/$bv?p=2"),
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            val session = StoredCookie(name = "SESSDATA", value = "secret", domain = ".bilibili.com")
            val network = network(testClient(server), InMemoryCookieStore(listOf(session)))
            try {
                val result = network.resolveShortLink("https://b23.tv/abc123")

                assertEquals(AppResult.Success("https://www.bilibili.com/video/$bv?p=2"), result)
                val first = assertNotNull(server.takeRequest())
                assertEquals("/abc123", first.path)
                assertNull(first.getHeader("Cookie"))
                val second = assertNotNull(server.takeRequest())
                assertEquals("/video/$bv?p=2", second.path)
                assertNull(second.getHeader("Cookie"))
            } finally {
                network.close()
            }
        }
    }

    @Test
    fun `resolves www b23 host to m bilibili target`() = runTest {
        withServer { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", "https://m.bilibili.com/video/$bv"),
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            val network = network(testClient(server))
            try {
                assertEquals(
                    AppResult.Success("https://m.bilibili.com/video/$bv"),
                    network.resolveShortLink("https://www.b23.tv/xyz_09"),
                )
                assertEquals("/xyz_09", assertNotNull(server.takeRequest()).path)
            } finally {
                network.close()
            }
        }
    }

    @Test
    fun `rejects redirect to non whitelisted target host`() = runTest {
        withServer { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", "https://evil.example/video/$bv"),
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            val network = network(testClient(server))
            try {
                val result = network.resolveShortLink("https://b23.tv/abc123")

                val error = assertIs<AppError.Parse>(assertIs<AppResult.Failure>(result).error)
                assertTrue(error.path == "shortLink")
                assertTrue(error.cause.contains("evil.example"))
            } finally {
                network.close()
            }
        }
    }

    @Test
    fun `rejects non whitelisted inputs without sending a request`() = runTest {
        withServer { server ->
            val network = network(testClient(server))
            try {
                val inputs = listOf(
                    "",
                    "https://b23.tv/",
                    "http://b23.tv/abc123",
                    "https://evil.example/abc123",
                    "https://b23.tv.evil.example/abc123",
                    "https://user@b23.tv/abc123",
                    "https://b23.tv:8443/abc123",
                    "https://b23.tv/abc123\n",
                    " https://b23.tv/abc123",
                    "https://b23.tv/${"a".repeat(2_049)}",
                    "https://b23.tv/abc\\def",
                    "b23.tv/abc123",
                )
                inputs.forEach { input ->
                    val result = network.resolveShortLink(input)
                    assertIs<AppError.Parse>(assertIs<AppResult.Failure>(result).error)
                }
                assertEquals(0, server.requestCount)
            } finally {
                network.close()
            }
        }
    }

    @Test
    fun `maps read timeout to AppError Timeout`() = runTest {
        withServer { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val network = network(testClient(server, readTimeoutMs = 150L))
            try {
                val result = network.resolveShortLink("https://b23.tv/abc123")

                assertEquals(AppResult.Failure(AppError.Timeout), result)
            } finally {
                network.close()
            }
        }
    }

    @Test
    fun `maps connection failure to AppError NetworkUnavailable`() = runTest {
        withServer { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            val network = network(testClient(server))
            try {
                val result = network.resolveShortLink("https://b23.tv/abc123")

                assertEquals(AppResult.Failure(AppError.NetworkUnavailable), result)
            } finally {
                network.close()
            }
        }
    }

    @Test
    fun `maps non success http response to AppError`() = runTest {
        withServer { server ->
            server.enqueue(MockResponse().setResponseCode(404).setBody("missing"))
            val network = network(testClient(server))
            try {
                val result = network.resolveShortLink("https://b23.tv/abc123")

                val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
                assertEquals(404, error.code)
                assertEquals(ApiErrorKind.NotFound, error.kind)
            } finally {
                network.close()
            }
        }
    }
}
