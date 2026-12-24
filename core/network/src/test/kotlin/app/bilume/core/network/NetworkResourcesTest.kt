package app.bilume.core.network

import app.bilume.core.common.AppResult
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.test.runTest
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NetworkResourcesTest {
    private val alwaysCookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit

        override fun loadForRequest(url: HttpUrl): List<Cookie> = listOf(
            Cookie.Builder()
                .name("SESSDATA")
                .value("secret")
                .domain(url.host)
                .build(),
        )
    }

    @Test
    fun `resources expose one dispatcher pool and dns and close is idempotent`() {
        val resources = NetworkResources()
        val client = resources.okHttpClientBuilder().build()
        assertSame(resources.dispatcher, client.dispatcher)
        assertSame(resources.connectionPool, client.connectionPool)
        assertSame(resources.dns, client.dns)

        resources.close()
        resources.close()
        assertTrue(resources.dispatcher.executorService.isShutdown)
    }

    @Test
    fun `api okhttp client shares resources and keeps cookie jar and api timeouts`() {
        val resources = NetworkResources()
        val jar = BiliCookieJar(InMemoryCookieStore())
        val timeouts = HttpTimeouts(
            connectTimeoutMs = 1_234L,
            requestTimeoutMs = 5_678L,
            socketTimeoutMs = 4_321L,
        )
        val client = ApiClientFactory.createOkHttpClient(
            cookieJar = jar,
            timeouts = timeouts,
            resources = resources,
        )
        try {
            assertSame(jar, client.cookieJar)
            assertSame(resources.dispatcher, client.dispatcher)
            assertSame(resources.connectionPool, client.connectionPool)
            assertSame(resources.dns, client.dns)
            assertNull(client.cache)
            assertEquals(1_234L, client.connectTimeoutMillis.toLong())
            assertEquals(4_321L, client.readTimeoutMillis.toLong())
            assertEquals(4_321L, client.writeTimeoutMillis.toLong())
            assertTrue(client.retryOnConnectionFailure.not())
        } finally {
            resources.close()
        }
    }

    @Test
    fun `explicit dns dispatcher and connection pool override shared resources`() {
        val resources = NetworkResources()
        val customDispatcher = Dispatcher()
        val customPool = ConnectionPool()
        val customDns = CachingDns(delegate = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        })
        try {
            val client = ApiClientFactory.createOkHttpClient(
                cookieJar = BiliCookieJar(InMemoryCookieStore()),
                resources = resources,
                dns = customDns,
                dispatcher = customDispatcher,
                connectionPool = customPool,
            )
            assertSame(customDns, client.dns)
            assertSame(customDispatcher, client.dispatcher)
            assertSame(customPool, client.connectionPool)
        } finally {
            customDispatcher.executorService.shutdown()
            customPool.evictAll()
            resources.close()
        }
    }

    @Test
    fun `preconfigured okhttp client is used by ktor engine with its cookie jar`() = runTest {
        val server = MockWebServer()
        server.start()
        val preconfigured = OkHttpClient.Builder()
            .cookieJar(alwaysCookieJar)
            .connectTimeout(2_345L, TimeUnit.MILLISECONDS)
            .build()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"code":0}"""),
            )
            val httpClient = ApiClientFactory.createHttpClient(
                cookieJar = alwaysCookieJar,
                preconfigured = preconfigured,
            )
            val api = ApiClient(httpClient = httpClient)
            try {
                val result = api.get(server.url("/x/test").toString())
                assertIs<AppResult.Success<RawResponse>>(result)
                assertEquals(200, result.value.status)
                val recorded = checkNotNull(server.takeRequest())
                assertEquals("SESSDATA=secret", recorded.getHeader("Cookie"))
            } finally {
                api.close()
            }
        } finally {
            preconfigured.dispatcher.executorService.shutdown()
            preconfigured.connectionPool.evictAll()
            server.shutdown()
        }
    }

    @Test
    fun `api and cdn requests share one dns cache through network resources`() = runTest {
        val server = MockWebServer()
        server.start()
        val lookedUpHosts = mutableListOf<String>()
        val countingDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                synchronized(lookedUpHosts) { lookedUpHosts.add(hostname) }
                return listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
            }
        }
        val resources = NetworkResources(
            dns = CachingDns(delegate = countingDns, clockMs = { 0L }),
        )
        val network = BiliNetwork.create(networkResources = resources)
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"code":0}"""),
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("cdn-ok"))
            val baseUrl = "http://shared.test:${server.port}"

            val apiResult = network.apiClient.get("$baseUrl/api")
            assertIs<AppResult.Success<RawResponse>>(apiResult)
            assertEquals(200, apiResult.value.status)

            val cdn = CdnClient.shared(resources)
            cdn.get("$baseUrl/cdn").use { response ->
                assertEquals("cdn-ok", response.body.string())
            }
            assertEquals(listOf("shared.test"), lookedUpHosts)
        } finally {
            network.close()
            resources.close()
            server.shutdown()
        }
    }

    @Test
    fun `shared resources keep api cookies out of cdn requests`() = runTest {
        val server = MockWebServer()
        server.start()
        val resources = NetworkResources()
        val jar = alwaysCookieJar
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("api-ok"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("cdn-ok"))
            val api = ApiClient(
                httpClient = ApiClientFactory.createHttpClient(
                    cookieJar = jar,
                    resources = resources,
                ),
            )
            try {
                val apiResult = api.get(server.url("/api").toString())
                assertIs<AppResult.Success<RawResponse>>(apiResult)
                assertEquals("api-ok", apiResult.value.bodyText())
                val apiRequest = checkNotNull(server.takeRequest())
                assertEquals("SESSDATA=secret", apiRequest.getHeader("Cookie"))
            } finally {
                api.close()
            }

            val cdn = CdnClient.shared(resources)
            try {
                assertSame(resources.dispatcher, cdn.okHttpClient.dispatcher)
                assertSame(resources.connectionPool, cdn.okHttpClient.connectionPool)
                assertSame(resources.dns, cdn.okHttpClient.dns)
                assertTrue(cdn.okHttpClient.cookieJar === CookieJar.NO_COOKIES)
                cdn.get(server.url("/cdn").toString()).use { response ->
                    assertEquals(200, response.code)
                    assertEquals("cdn-ok", response.body.string())
                }
                val cdnRequest = checkNotNull(server.takeRequest())
                assertNull(cdnRequest.getHeader("Cookie"))
            } finally {
                cdn.close()
            }
        } finally {
            resources.close()
            server.shutdown()
        }
    }
}
