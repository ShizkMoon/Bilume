package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApiClientTest {
    private val url = "${ProtocolConfig.API_BASE}/x/test"

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json")

    private fun client(
        calls: MutableList<String>,
        delays: MutableList<Long>,
        clockMs: () -> Long = { 0L },
        sleeper: (suspend (Long) -> Unit)? = null,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): ApiClient {
        val engine = MockEngine { request ->
            calls.add("${request.method.value} ${request.url}")
            handler(request)
        }
        val httpClient = ApiClientFactory.createHttpClient(
            cookieJar = BiliCookieJar(InMemoryCookieStore()),
            engine = engine,
        )
        return ApiClient(
            httpClient = httpClient,
            retryPolicy = RetryPolicy(),
            sleeper = sleeper ?: { waitMs ->
                delays.add(waitMs)
                Unit
            },
            jitter = { 0L },
            clockMs = clockMs,
            ownsHttpClient = true,
        )
    }

    private fun retryAfterHeaders(retryAfter: String) = headersOf(
        HttpHeaders.ContentType to listOf("application/json"),
        HttpHeaders.RetryAfter to listOf(retryAfter),
    )

    @Test
    fun `retry policy adds jitter bounded by max`() {
        val policy = RetryPolicy(maxRetries = 2, backoffMs = listOf(300L, 900L), jitterMaxMs = 100L)
        assertEquals(300L, policy.delayForRetry(0, 0L))
        assertEquals(350L, policy.delayForRetry(0, 50L))
        assertEquals(1000L, policy.delayForRetry(1, 100L))
        assertEquals(1000L, policy.delayForRetry(1, 500L))
        assertEquals(900L, policy.delayForRetry(1, -5L))
        assertEquals(ProtocolConfig.MAX_GET_RETRIES, RetryPolicy().maxRetries)
        assertEquals(listOf(300L, 900L), RetryPolicy().backoffMs)
        assertEquals(ProtocolConfig.GET_RETRY_JITTER_MAX_MS, RetryPolicy().jitterMaxMs)
    }

    @Test
    fun `get retries 5xx twice with 300 and 900 backoff then succeeds`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val api = client(calls, delays) { request ->
            when (calls.size) {
                1 -> respond("err1", HttpStatusCode.InternalServerError, jsonHeaders())
                2 -> respond("err2", HttpStatusCode.ServiceUnavailable, jsonHeaders())
                else -> respond("""{"code":0}""", HttpStatusCode.OK, jsonHeaders())
            }
        }
        val result = api.get(url)
        assertIs<AppResult.Success<RawResponse>>(result)
        assertEquals(200, result.value.status)
        assertEquals("""{"code":0}""", result.value.bodyText())
        assertEquals(3, calls.size)
        assertEquals(listOf(300L, 900L), delays)
        assertTrue(calls.all { it.startsWith("GET ") })
        api.close()
    }

    @Test
    fun `get retries network and timeout failures`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val api = client(calls, delays) {
            when (calls.size) {
                1 -> throw IOException("connection reset")
                2 -> throw SocketTimeoutException("read timed out")
                else -> respond("ok", HttpStatusCode.OK)
            }
        }
        val result = api.get(url)
        assertIs<AppResult.Success<RawResponse>>(result)
        assertEquals("ok", result.value.bodyText())
        assertEquals(3, calls.size)
        assertEquals(listOf(300L, 900L), delays)
        api.close()
    }

    @Test
    fun `get gives up after two retries and maps 5xx to api server`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val api = client(calls, delays) { respond("boom", HttpStatusCode.InternalServerError, jsonHeaders()) }
        val result = api.get(url)
        val failure = assertIs<AppResult.Failure>(result)
        val error = assertIs<AppError.Api>(failure.error)
        assertEquals(500, error.code)
        assertEquals(ApiErrorKind.Server, error.kind)
        assertTrue(error.message.contains("HTTP 500"))
        assertEquals(3, calls.size)
        assertEquals(listOf(300L, 900L), delays)
        api.close()
    }

    @Test
    fun `get does not retry 4xx responses`() = runTest {
        for ((status, expectedKind) in listOf(
            HttpStatusCode.Unauthorized to ApiErrorKind.Unauthorized,
            HttpStatusCode.Forbidden to ApiErrorKind.Forbidden,
            HttpStatusCode.NotFound to ApiErrorKind.NotFound,
            HttpStatusCode(412, "Precondition Failed") to ApiErrorKind.RiskControl,
            HttpStatusCode.TooManyRequests to ApiErrorKind.RateLimited,
        )) {
            val calls = mutableListOf<String>()
            val delays = mutableListOf<Long>()
            val api = client(calls, delays) { respond("client error", status, jsonHeaders()) }
            val result = api.get(url)
            val failure = assertIs<AppResult.Failure>(result)
            val error = assertIs<AppError.Api>(failure.error)
            assertEquals(status.value, error.code)
            assertEquals(expectedKind, error.kind)
            assertEquals(1, calls.size, "status=${status.value}")
            assertTrue(delays.isEmpty(), "status=${status.value}")
            api.close()
        }
    }

    @Test
    fun `get maps unlisted http status to AppError Http`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val api = client(calls, delays) { respond("teapot", HttpStatusCode(418, "I'm a teapot")) }
        val result = api.get(url)
        assertEquals(AppResult.Failure(AppError.Http(418)), result)
        assertEquals(1, calls.size)
        api.close()
    }

    @Test
    fun `get maps remaining timeout and io failures after retries`() = runTest {
        val timeoutCalls = mutableListOf<String>()
        val timeoutDelays = mutableListOf<Long>()
        val timeoutApi = client(timeoutCalls, timeoutDelays) { throw SocketTimeoutException("slow") }
        assertEquals(AppResult.Failure(AppError.Timeout), timeoutApi.get(url))
        assertEquals(3, timeoutCalls.size)
        assertEquals(listOf(300L, 900L), timeoutDelays)
        timeoutApi.close()

        val ioCalls = mutableListOf<String>()
        val ioDelays = mutableListOf<Long>()
        val ioApi = client(ioCalls, ioDelays) { throw IOException("dns failure") }
        assertEquals(AppResult.Failure(AppError.NetworkUnavailable), ioApi.get(url))
        assertEquals(3, ioCalls.size)
        ioApi.close()
    }

    @Test
    fun `postForm never retries and sends origin plus form encoding`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        var captured: HttpRequestData? = null
        val api = client(calls, delays) { request ->
            captured = request
            respond("server error", HttpStatusCode.InternalServerError, jsonHeaders())
        }
        val result = api.postForm(
            url = "${ProtocolConfig.API_BASE}/x/click-interface/web/heartbeat",
            form = listOf("aid" to "1", "csrf" to "token"),
        )
        val failure = assertIs<AppResult.Failure>(result)
        assertEquals(ApiErrorKind.Server, (failure.error as AppError.Api).kind)
        assertEquals(1, calls.size)
        assertTrue(delays.isEmpty())

        val request = checkNotNull(captured)
        assertEquals("POST", request.method.value)
        assertEquals(ProtocolConfig.DEFAULT_USER_AGENT, request.headers[HttpHeaders.UserAgent])
        assertEquals(ProtocolConfig.DEFAULT_REFERER, request.headers["Referer"])
        assertEquals(ProtocolConfig.DEFAULT_ORIGIN, request.headers["Origin"])
        assertTrue(
            request.headers[HttpHeaders.ContentType] == null &&
                request.body.contentType?.toString()?.startsWith("application/x-www-form-urlencoded") == true,
            "unexpected content type: ${request.headers[HttpHeaders.ContentType] ?: request.body.contentType}",
        )
        val bodyText = request.body.toByteArray().decodeToString()
        assertEquals("aid=1&csrf=token", bodyText)
        api.close()
    }

    @Test
    fun `postForm success maps business body and does not include origin on get`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        var getHeaders: io.ktor.http.Headers? = null
        val api = client(calls, delays) { request ->
            getHeaders = request.headers
            respond("""{"code":0,"data":{}}""", HttpStatusCode.OK, jsonHeaders())
        }
        val result = api.get(url, params = listOf("a" to "b"), headers = mapOf("X-Test" to "1", "Referer" to "https://custom.invalid/"))
        assertIs<AppResult.Success<RawResponse>>(result)
        val headers = checkNotNull(getHeaders)
        assertEquals(ProtocolConfig.DEFAULT_USER_AGENT, headers[HttpHeaders.UserAgent])
        assertEquals("https://custom.invalid/", headers["Referer"])
        assertEquals("1", headers["X-Test"])
        assertNull(headers["Origin"])
        assertTrue(calls.single().contains("a=b"))
        api.close()
    }

    @Test
    fun `cancellation is propagated without retry or delay`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val api = client(calls, delays) { throw CancellationException("user cancelled") }
        assertFailsWith<CancellationException> { api.get(url) }
        assertEquals(1, calls.size)
        assertTrue(delays.isEmpty())
        api.close()
    }

    @Test
    fun `real cancellation during retry backoff is not swallowed`() = runTest {
        val calls = mutableListOf<String>()
        var sleepStarted: Boolean = false
        val engine = MockEngine {
            calls.add("call-${calls.size + 1}")
            if (calls.size == 1) {
                respond("err", HttpStatusCode.InternalServerError)
            } else {
                respond("ok", HttpStatusCode.OK)
            }
        }
        val httpClient = ApiClientFactory.createHttpClient(BiliCookieJar(InMemoryCookieStore()), engine)
        val api = ApiClient(
            httpClient = httpClient,
            retryPolicy = RetryPolicy(),
            sleeper = {
                sleepStarted = true
                throw CancellationException("cancelled during backoff")
            },
            jitter = { 0L },
        )
        assertFailsWith<CancellationException> { api.get(url) }
        assertTrue(sleepStarted)
        assertEquals(1, calls.size)
        api.close()
    }

    @Test
    fun `429 shared cooldown honors retry-after and delays next request across methods`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        var now = 1_000L
        val api = client(
            calls = calls,
            delays = delays,
            clockMs = { now },
            sleeper = { waitMs ->
                delays.add(waitMs)
                now += waitMs
            },
        ) { request ->
            if (calls.size == 1) {
                respond("slow down", HttpStatusCode.TooManyRequests, retryAfterHeaders("2"))
            } else {
                respond("ok", HttpStatusCode.OK, jsonHeaders())
            }
        }
        val first = assertIs<AppResult.Failure>(api.get(url))
        assertEquals(
            AppError.Api(429, "HTTP 429: slow down", ApiErrorKind.RateLimited),
            first.error,
        )
        assertEquals(1, calls.size)
        assertTrue(delays.isEmpty(), "429 must not auto-retry")

        val second = assertIs<AppResult.Success<RawResponse>>(
            api.postForm(url, form = listOf("a" to "b")),
        )
        assertEquals("ok", second.value.bodyText())
        assertEquals(2, calls.size)
        assertEquals(listOf(2_000L), delays)
        api.close()
    }

    @Test
    fun `412 maps to risk control caps retry-after at ten seconds and does not retry`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        var now = 1_000L
        val api = client(
            calls = calls,
            delays = delays,
            clockMs = { now },
            sleeper = { waitMs ->
                delays.add(waitMs)
                now += waitMs
            },
        ) { request ->
            if (calls.size == 1) {
                respond("blocked", HttpStatusCode(412, "Precondition Failed"), retryAfterHeaders("120"))
            } else {
                respond("ok", HttpStatusCode.OK, jsonHeaders())
            }
        }
        val first = assertIs<AppResult.Failure>(api.get(url))
        val error = assertIs<AppError.Api>(first.error)
        assertEquals(412, error.code)
        assertEquals(ApiErrorKind.RiskControl, error.kind)
        assertEquals(1, calls.size)
        assertTrue(delays.isEmpty(), "412 must not auto-retry")

        val second = assertIs<AppResult.Success<RawResponse>>(api.get(url))
        assertEquals("ok", second.value.bodyText())
        assertEquals(listOf(10_000L), delays)
        assertEquals(2, calls.size)
        api.close()
    }

    @Test
    fun `repeated 429 without retry-after backs off exponentially from one second`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        var now = 5_000L
        val api = client(
            calls = calls,
            delays = delays,
            clockMs = { now },
            sleeper = { waitMs ->
                delays.add(waitMs)
                now += waitMs
            },
        ) { request ->
            if (calls.size <= 2) {
                respond("slow down", HttpStatusCode.TooManyRequests, jsonHeaders())
            } else {
                respond("ok", HttpStatusCode.OK, jsonHeaders())
            }
        }
        assertIs<AppResult.Failure>(api.get(url))
        assertIs<AppResult.Failure>(api.get(url))
        assertIs<AppResult.Success<RawResponse>>(api.get(url))
        assertEquals(3, calls.size)
        assertEquals(listOf(1_000L, 2_000L), delays)
        api.close()
    }

    @Test
    fun `retry-after http date is converted to remaining cooldown`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val now = 1_700_000_000_000L
        var clock = now
        val retryAt = DateTimeFormatter.RFC_1123_DATE_TIME.format(
            Instant.ofEpochMilli(now + 4_000L).atZone(ZoneOffset.UTC),
        )
        val api = client(
            calls = calls,
            delays = delays,
            clockMs = { clock },
            sleeper = { waitMs ->
                delays.add(waitMs)
                clock += waitMs
            },
        ) { request ->
            if (calls.size == 1) {
                respond("slow down", HttpStatusCode.TooManyRequests, retryAfterHeaders(retryAt))
            } else {
                respond("ok", HttpStatusCode.OK, jsonHeaders())
            }
        }
        assertIs<AppResult.Failure>(api.get(url))
        assertIs<AppResult.Success<RawResponse>>(api.get(url))
        assertEquals(listOf(4_000L), delays)
        api.close()
    }

    @Test
    fun `cancellation while waiting in cooldown propagates without firing request`() = runTest {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        var now = 0L
        var throwOnWait = false
        val api = client(
            calls = calls,
            delays = delays,
            clockMs = { now },
            sleeper = { waitMs ->
                if (throwOnWait) throw CancellationException("cancelled in cooldown")
                delays.add(waitMs)
                now += waitMs
            },
        ) { request ->
            respond("slow down", HttpStatusCode.TooManyRequests, retryAfterHeaders("5"))
        }
        assertIs<AppResult.Failure>(api.get(url))
        assertEquals(1, calls.size)

        throwOnWait = true
        assertFailsWith<CancellationException> { api.get(url) }
        assertEquals(1, calls.size)
        api.close()
    }

    @Test
    fun `raw response body snippet decodes bounded prefix only`() {
        val body = ("风控" + "x".repeat(500)).toByteArray()
        val snippet = RawResponse(status = 500, body = body).bodySnippet(maxChars = 10)
        assertEquals(10, snippet.length)
        assertTrue(snippet.startsWith("风控"))
        assertEquals("", RawResponse(status = 500, body = ByteArray(0)).bodySnippet())
    }
}
