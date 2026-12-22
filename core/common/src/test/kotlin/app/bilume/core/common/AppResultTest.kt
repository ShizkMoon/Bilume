package app.bilume.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppResultTest {

    @Test
    fun `map transforms success and preserves failure`() {
        val success: AppResult<Int> = AppResult.Success(2)
        assertEquals(AppResult.Success(4), success.map { it * 2 })
        assertTrue(success.isSuccess)
        assertFalse(success.isFailure)
        assertNull(success.errorOrNull)

        val failure: AppResult<Int> = AppResult.Failure(AppError.Timeout)
        assertEquals(failure, failure.map { it * 2 })
        assertFalse(failure.isSuccess)
        assertTrue(failure.isFailure)
        assertEquals(AppError.Timeout, failure.errorOrNull)
    }

    @Test
    fun `flatMap chains success and short-circuits failure`() {
        val success: AppResult<Int> = AppResult.Success(2)
        assertEquals(
            AppResult.Success("24"),
            success.flatMap { AppResult.Success(it.toString() + "4") },
        )

        val failure: AppResult<Int> = AppResult.Failure(AppError.Http(500))
        assertEquals(
            failure,
            failure.flatMap { AppResult.Success(it * 2) },
        )
    }

    @Test
    fun `getOrNull and getOrElse expose value or fallback`() {
        val success: AppResult<String> = AppResult.Success("ok")
        assertEquals("ok", success.getOrNull())
        assertEquals("ok", success.getOrElse("fallback"))
        assertEquals("ok", success.getOrElse { "fallback" })

        val failure: AppResult<String> = AppResult.Failure(AppError.LoginRequired)
        assertNull(failure.getOrNull())
        assertEquals("fallback", failure.getOrElse("fallback"))
        assertEquals("fallback", failure.getOrElse { "fallback" })
    }

    @Test
    fun `runCatchingApp wraps success and exceptions`() = runTest {
        assertEquals(AppResult.Success(42), runCatchingApp { 42 })

        val typed = runCatchingApp<Int> { throw AppError.Api(62002, "hidden", ApiErrorKind.NotFound).asException() }
        assertEquals(
            AppResult.Failure(AppError.Api(62002, "hidden", ApiErrorKind.NotFound)),
            typed,
        )

        val cause = IllegalStateException("boom")
        val unknown = runCatchingApp<Int> { throw cause }
        assertEquals(AppResult.Failure(AppError.Unknown(cause)), unknown)
    }

    @Test
    fun `runCatchingApp rethrows cancellation`() = runTest {
        assertFailsWith<CancellationException> {
            runCatchingApp<Int> { throw CancellationException("cancelled") }
        }
    }

    @Test
    fun `error enums contain expected categories`() {
        assertEquals(
            listOf("Unauthorized", "RiskControl", "Forbidden", "NotFound", "RateLimited", "Server", "Unknown"),
            ApiErrorKind.entries.map { it.name },
        )
        assertTrue(MediaErrorKind.entries.contains(MediaErrorKind.DrmUnsupported))
        assertTrue(MediaErrorKind.entries.contains(MediaErrorKind.Expired))
    }

    @Test
    fun `side effect helpers return original result`() {
        var observed: Int? = null
        val success: AppResult<Int> = AppResult.Success(5)
        assertEquals(success, success.onSuccess { observed = it })
        assertEquals(5, observed)

        var observedError: AppError? = null
        val failure: AppResult<Int> = AppResult.Failure(AppError.Timeout)
        assertEquals(failure, failure.onFailure { observedError = it })
        assertEquals(AppError.Timeout, observedError)
    }
}
