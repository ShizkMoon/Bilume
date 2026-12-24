package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.MediaErrorKind
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ErrorMappingTest {
    @Test
    fun `account -101 and -111 map to unauthorized with loginRequired mark`() {
        for (code in listOf(-101, -111)) {
            val info = BiliErrorMapper.classify(code, "账号未登录")
            assertTrue(info != null)
            assertEquals(ApiErrorKind.Unauthorized, info.kind)
            assertTrue(info.loginRequired)
            assertFalse(info.playUrlPermissionDenied)

            val error = BiliErrorMapper.map(code, "账号未登录")
            assertEquals(AppError.Api(code, "账号未登录", ApiErrorKind.Unauthorized), error)
            assertTrue((error as AppError.Api).loginRequired)
        }
    }

    @Test
    fun `playurl -101 and -111 are media login required not global logout`() {
        for (code in listOf(-101, -111)) {
            val info = BiliErrorMapper.classify(code, "账号未登录", BiliCallScope.PlayUrl)
            assertEquals(ApiErrorKind.Unauthorized, info?.kind)
            assertFalse(info?.loginRequired == true)
            assertTrue(info?.playUrlPermissionDenied == true)

            val error = BiliErrorMapper.map(code, "账号未登录", BiliCallScope.PlayUrl)
            assertEquals(AppError.Media(code, MediaErrorKind.LoginRequired), error)
            assertFalse(error is AppError.Api)
        }
    }

    @Test
    fun `loginRequired extension requires unauthorized kind`() {
        assertTrue(AppError.Api(-101, "", ApiErrorKind.Unauthorized).loginRequired)
        assertTrue(AppError.Api(-111, "", ApiErrorKind.Unauthorized).loginRequired)
        assertFalse(AppError.Api(-101, "", ApiErrorKind.Forbidden).loginRequired)
        assertFalse(AppError.Api(-400, "", ApiErrorKind.Unauthorized).loginRequired)
        assertFalse(AppError.Api(-352, "", ApiErrorKind.RiskControl).loginRequired)
    }

    @Test
    fun `business codes map to documented kinds`() {
        val cases = mapOf(
            -352 to ApiErrorKind.RiskControl,
            -412 to ApiErrorKind.RiskControl,
            -799 to ApiErrorKind.RiskControl,
            -403 to ApiErrorKind.Forbidden,
            -404 to ApiErrorKind.NotFound,
            62_002 to ApiErrorKind.NotFound,
            62_004 to ApiErrorKind.NotFound,
            429 to ApiErrorKind.RateLimited,
            500 to ApiErrorKind.Server,
            502 to ApiErrorKind.Server,
            503 to ApiErrorKind.Server,
            599 to ApiErrorKind.Server,
            -400 to ApiErrorKind.Unknown,
            -500 to ApiErrorKind.Unknown,
            1 to ApiErrorKind.Unknown,
        )
        for ((code, kind) in cases) {
            val error = BiliErrorMapper.map(code, "msg-$code")
            assertEquals(AppError.Api(code, "msg-$code", kind), error, "code=$code")
        }
        assertNull(BiliErrorMapper.map(0, "ok"))
        assertNull(BiliErrorMapper.classify(0, "ok"))
        assertEquals(429, BiliErrorMapper.map(429, "")?.let { (it as AppError.Api).code })
    }

    @Test
    fun `http status mapping`() {
        assertEquals(
            AppError.Api(401, "HTTP 401", ApiErrorKind.Unauthorized),
            BiliErrorMapper.mapHttpStatus(401),
        )
        assertEquals(
            AppError.Api(403, "HTTP 403", ApiErrorKind.Forbidden),
            BiliErrorMapper.mapHttpStatus(403),
        )
        assertEquals(
            AppError.Api(404, "HTTP 404", ApiErrorKind.NotFound),
            BiliErrorMapper.mapHttpStatus(404),
        )
        assertEquals(
            AppError.Api(412, "HTTP 412", ApiErrorKind.RiskControl),
            BiliErrorMapper.mapHttpStatus(412),
        )
        assertEquals(
            AppError.Api(429, "HTTP 429", ApiErrorKind.RateLimited),
            BiliErrorMapper.mapHttpStatus(429),
        )
        assertEquals(
            AppError.Api(500, "HTTP 500", ApiErrorKind.Server),
            BiliErrorMapper.mapHttpStatus(500),
        )
        assertEquals(
            AppError.Api(503, "HTTP 503: busy", ApiErrorKind.Server),
            BiliErrorMapper.mapHttpStatus(503, "  busy  "),
        )
        assertEquals(AppError.Http(418), BiliErrorMapper.mapHttpStatus(418, "teapot"))
        val longSnippet = "x".repeat(400)
        val mapped = BiliErrorMapper.mapHttpStatus(500, longSnippet)
        assertTrue((mapped as AppError.Api).message.length <= 207)
    }

    @Test
    fun `throwable mapping covers timeout io and unknown`() {
        assertEquals(AppError.Timeout, BiliErrorMapper.mapThrowable(SocketTimeoutException("read timed out")))
        assertEquals(AppError.Timeout, BiliErrorMapper.mapThrowable(InterruptedIOException("connect timeout")))
        assertEquals(
            AppError.NetworkUnavailable,
            BiliErrorMapper.mapThrowable(InterruptedIOException("interrupted")),
        )
        assertEquals(AppError.NetworkUnavailable, BiliErrorMapper.mapThrowable(IOException("reset")))
        val media = AppError.Media(-101, MediaErrorKind.LoginRequired)
        assertEquals(media, BiliErrorMapper.mapThrowable(AppException(media)))
        val cause = IllegalStateException("boom")
        assertEquals(AppError.Unknown(cause), BiliErrorMapper.mapThrowable(cause))
    }

    @Test
    fun `retryable transport failures only include network timeout and 5xx api`() {
        assertTrue(AppError.Timeout.isRetryableTransportFailure())
        assertTrue(AppError.NetworkUnavailable.isRetryableTransportFailure())
        assertTrue(AppError.Api(500, "", ApiErrorKind.Server).isRetryableTransportFailure())
        assertTrue(AppError.Api(503, "", ApiErrorKind.Server).isRetryableTransportFailure())
        assertFalse(AppError.Api(503, "", ApiErrorKind.Unknown).isRetryableTransportFailure())
        assertFalse(AppError.Api(429, "", ApiErrorKind.RateLimited).isRetryableTransportFailure())
        assertFalse(AppError.Api(412, "", ApiErrorKind.RiskControl).isRetryableTransportFailure())
        assertFalse(AppError.Api(-352, "", ApiErrorKind.RiskControl).isRetryableTransportFailure())
        assertFalse(AppError.Http(500).isRetryableTransportFailure())
        assertFalse(AppError.Parse("p", "c").isRetryableTransportFailure())
        assertFalse(AppError.Media(-101, MediaErrorKind.LoginRequired).isRetryableTransportFailure())
    }
}
