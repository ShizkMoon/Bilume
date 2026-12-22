package app.bilume.core.data

import app.bilume.core.common.AppException
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.datastore.CacheClearTarget
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import kotlin.test.assertIs
import org.junit.Test

class DataRepositoriesClearTest {
    private fun TestScope.repositories(onClearImageCache: suspend () -> Unit): DataRepositories =
        DataRepositoryFactory.create(
            api = fakeBiliApi(emptyMap()),
            database = null,
            cookieStore = null,
            settingsRepository = null,
            scope = this,
            dispatcherProvider = testDispatchers(),
            onClearImageCache = onClearImageCache,
        )

    @Test
    fun imageCache_clearInvokesImageCacheCallback() = runTest {
        var calls = 0
        val repositories = repositories { calls += 1 }

        val result = repositories.clear(CacheClearTarget.ImageCache)

        assertEquals(AppResult.Success(Unit), result)
        assertEquals(1, calls)
    }

    @Test
    fun localData_clearAlsoInvokesImageCacheCallback() = runTest {
        var calls = 0
        val repositories = repositories { calls += 1 }

        val result = repositories.clear(CacheClearTarget.LocalData)

        assertEquals(AppResult.Success(Unit), result)
        assertEquals(1, calls)
    }

    @Test
    fun imageCache_failureIsReturnedAsAppError() = runTest {
        val repositories = repositories {
            throw AppException(AppError.NetworkUnavailable)
        }

        val result = repositories.clear(CacheClearTarget.ImageCache)

        val failure = assertIs<AppResult.Failure>(result)
        assertEquals(AppError.NetworkUnavailable, failure.error)
    }
}
