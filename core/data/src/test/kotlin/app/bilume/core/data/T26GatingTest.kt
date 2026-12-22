package app.bilume.core.data

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.data.pgc.PgcRepository
import app.bilume.core.model.MessageState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class T26GatingTest {
    @Test
    fun pgcDefaultEndpoints_returnTypedT26PendingFailure() = runTest {
        val repository = PgcRepository()

        val season = repository.season(seasonId = 123L)
        val sections = repository.sections(123L)
        val play = repository.playUrl(epId = 456L)

        listOf(season, sections, play).forEach { result ->
            val failure = result as AppResult.Failure
            val error = failure.error as AppError.Api
            assertEquals(-1, error.code)
            assertEquals(ApiErrorKind.Unknown, error.kind)
            assertTrue(error.message.contains("T26"))
        }
        assertTrue(repository.season(null, null) is AppResult.Failure)
    }

    @Test
    fun messageDefaultEndpoint_failsTypedAndKeepsFailedPendingAndDraft() = runTest {
        val repository = MessageRepository(clockSec = { 1_700_000_000L })
        repository.saveDraft(sessionId = "s1", text = "你好")

        val result = repository.send(sessionId = "s1", text = "你好")

        val error = (result as AppResult.Failure).error as AppError.Api
        assertEquals(-1, error.code)
        assertEquals(ApiErrorKind.Unknown, error.kind)
        val pending = repository.pendingMessages.value.single()
        assertEquals(MessageState.Failed, pending.state)
        assertEquals("你好", pending.content)
        assertEquals("你好", repository.draftFor("s1")?.text)
    }

    @Test
    fun messageUnreadDefaultEndpoint_failsTyped() = runTest {
        val repository = MessageRepository()

        val result = repository.unread()

        assertTrue(result is AppResult.Failure)
        assertTrue((result as AppResult.Failure).error is AppError.Api)
    }
}
