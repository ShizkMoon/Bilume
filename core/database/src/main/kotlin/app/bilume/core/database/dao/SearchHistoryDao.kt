package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.bilume.core.database.entity.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY updatedAtSec DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history ORDER BY updatedAtSec DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<SearchHistoryEntity>

    @Upsert
    suspend fun upsert(entry: SearchHistoryEntity)

    @Transaction
    suspend fun upsertAndTrim(entry: SearchHistoryEntity, limit: Int) {
        upsert(entry)
        trimToLimit(limit)
    }

    @Query(
        "DELETE FROM search_history WHERE query NOT IN (" +
            "SELECT query FROM search_history ORDER BY updatedAtSec DESC LIMIT :limit)",
    )
    suspend fun trimToLimit(limit: Int): Int

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun delete(query: String): Int

    @Query("DELETE FROM search_history WHERE updatedAtSec < :cutoffSec")
    suspend fun pruneOlderThan(cutoffSec: Long): Int

    @Query("DELETE FROM search_history")
    suspend fun clear()
}
