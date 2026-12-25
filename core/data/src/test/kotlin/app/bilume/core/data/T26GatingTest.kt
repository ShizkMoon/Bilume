package app.bilume.core.data

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.pgc.PgcRepository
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
}
