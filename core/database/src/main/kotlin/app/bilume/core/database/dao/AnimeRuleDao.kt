package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.bilume.core.database.entity.AnimeRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AnimeRuleDao {
    @Query("SELECT * FROM anime_rules ORDER BY updatedAtSec DESC")
    fun observeAll(): Flow<List<AnimeRuleEntity>>

    @Query("SELECT * FROM anime_rules WHERE id = :id")
    suspend fun find(id: String): AnimeRuleEntity?

    @Upsert
    suspend fun upsert(rule: AnimeRuleEntity)

    @Query("DELETE FROM anime_rules WHERE id = :id")
    suspend fun delete(id: String): Int

    @Query("UPDATE anime_rules SET enabled = :enabled WHERE id = :id")
    suspend fun updateEnabled(id: String, enabled: Boolean): Int
}
