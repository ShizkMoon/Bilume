package app.bilume.core.data.search

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.FakeSettingsRepository
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.database.dao.SearchHistoryDao
import app.bilume.core.database.entity.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SearchRepositoryTest {

    private class RecordingSearchHistoryDao : SearchHistoryDao {
        val entries = mutableListOf<SearchHistoryEntity>()

        override fun observeRecent(limit: Int): Flow<List<SearchHistoryEntity>> =
            flowOf(entries.sortedByDescending { it.updatedAtSec }.take(limit))

        override suspend fun recent(limit: Int): List<SearchHistoryEntity> =
            entries.sortedByDescending { it.updatedAtSec }.take(limit)

        override suspend fun upsert(entry: SearchHistoryEntity) {
            entries.removeAll { it.query == entry.query }
            entries += entry
        }

        override suspend fun trimToLimit(limit: Int): Int {
            val kept = entries.sortedByDescending { it.updatedAtSec }.take(limit)
            val removed = entries.size - kept.size
            entries.clear()
            entries += kept
            return removed
        }

        override suspend fun delete(query: String): Int {
            val removed = entries.count { it.query == query }
            entries.removeAll { it.query == query }
            return removed
        }

        override suspend fun pruneOlderThan(cutoffSec: Long): Int {
            val removed = entries.count { it.updatedAtSec < cutoffSec }
            entries.removeAll { it.updatedAtSec < cutoffSec }
            return removed
        }

        override suspend fun clear() {
            entries.clear()
        }
    }

    @Test
    fun suggestions_blankShortCircuitsWithoutApiOrHistoryWrite() = runTest {
        val calls = mutableListOf<String>()
        val dao = RecordingSearchHistoryDao()
        val repository = SearchRepository(
            api = fakeBiliApi(
                mapOf(
                    "searchSuggest" to { args ->
                        calls += args[0] as String
                        AppResult.Success(listOf("不应返回"))
                    },
                ),
            ),
            searchHistoryDao = dao,
            settingsRepository = FakeSettingsRepository(),
            dispatcherProvider = testDispatchers(),
        )

        listOf("", "   ", "\t\n").forEach { blank ->
            val result = repository.suggestions(blank)
            assertEquals(AppResult.Success(emptyList<String>()), result)
        }
        assertTrue(calls.isEmpty())
        assertTrue(dao.entries.isEmpty())
    }

    @Test
    fun suggestions_trimsKeywordPassesResultThroughAndDoesNotWriteHistory() = runTest {
        val calls = mutableListOf<String>()
        val dao = RecordingSearchHistoryDao()
        val repository = SearchRepository(
            api = fakeBiliApi(
                mapOf(
                    "searchSuggest" to { args ->
                        calls += args[0] as String
                        AppResult.Success(listOf("洛天依", "洛天依 歌曲"))
                    },
                ),
            ),
            searchHistoryDao = dao,
            settingsRepository = FakeSettingsRepository(),
            dispatcherProvider = testDispatchers(),
            clockSec = { 1_700_000_000L },
        )

        val result = repository.suggestions("  洛天依  ")
        assertEquals(AppResult.Success(listOf("洛天依", "洛天依 歌曲")), result)
        assertEquals(listOf("洛天依"), calls)
        assertTrue(dao.entries.isEmpty())
    }

    @Test
    fun suggestions_preservesFailureWithoutHistoryWrite() = runTest {
        val dao = RecordingSearchHistoryDao()
        val error = AppError.Http(503)
        val repository = SearchRepository(
            api = fakeBiliApi(
                mapOf(
                    "searchSuggest" to { _ -> AppResult.Failure(error) },
                ),
            ),
            searchHistoryDao = dao,
            settingsRepository = FakeSettingsRepository(),
            dispatcherProvider = testDispatchers(),
        )

        val result = repository.suggestions("洛天依")
        assertEquals(AppResult.Failure(error), result)
        assertTrue(dao.entries.isEmpty())
    }
}
