package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.bilume.core.database.entity.AnimeFollowEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AnimeFollowDao {
    @Query("SELECT * FROM anime_follows ORDER BY updatedAtSec DESC")
    fun observeAll(): Flow<List<AnimeFollowEntity>>

    @Query("SELECT * FROM anime_follows WHERE bgmId = :bgmId")
    suspend fun find(bgmId: Long): AnimeFollowEntity?

    @Upsert
    suspend fun upsert(follow: AnimeFollowEntity)

    @Query("DELETE FROM anime_follows WHERE bgmId = :bgmId")
    suspend fun delete(bgmId: Long): Int

    @Query(
        "UPDATE anime_follows SET lastEpisodeLabel = :lastEpisodeLabel, " +
            "updatedAtSec = :updatedAtSec WHERE bgmId = :bgmId",
    )
    suspend fun updateProgress(bgmId: Long, lastEpisodeLabel: String, updatedAtSec: Long): Int
}
