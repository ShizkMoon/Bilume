package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.bilume.core.database.entity.FavoriteFolderEntity
import app.bilume.core.database.entity.FavoriteItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM fav_folders ORDER BY updatedAtSec DESC LIMIT :limit")
    fun observeFolders(limit: Int): Flow<List<FavoriteFolderEntity>>

    @Query("SELECT * FROM fav_folders ORDER BY updatedAtSec DESC LIMIT :limit")
    suspend fun getFolders(limit: Int): List<FavoriteFolderEntity>

    @Upsert
    suspend fun upsertFolder(folder: FavoriteFolderEntity)

    @Upsert
    suspend fun upsertFolders(folders: List<FavoriteFolderEntity>)

    @Query("DELETE FROM fav_folders WHERE mediaId = :mediaId")
    suspend fun deleteFolder(mediaId: String): Int

    @Query("DELETE FROM fav_folders WHERE updatedAtSec < :cutoffSec")
    suspend fun pruneFoldersOlderThan(cutoffSec: Long): Int

    @Query("DELETE FROM fav_folders")
    suspend fun clearFolders()

    @Query(
        "SELECT * FROM fav_items WHERE mediaId = :mediaId " +
            "ORDER BY addedAtSec DESC LIMIT :limit OFFSET :offset",
    )
    fun observeItems(mediaId: String, limit: Int, offset: Int): Flow<List<FavoriteItemEntity>>

    @Query(
        "SELECT * FROM fav_items WHERE mediaId = :mediaId " +
            "ORDER BY addedAtSec DESC LIMIT :limit OFFSET :offset",
    )
    suspend fun pageItems(mediaId: String, limit: Int, offset: Int): List<FavoriteItemEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM fav_items WHERE bvid = :bvid)")
    fun observeIsFavorite(bvid: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM fav_items WHERE bvid = :bvid)")
    suspend fun isFavorite(bvid: String): Boolean

    @Upsert
    suspend fun upsertItem(item: FavoriteItemEntity)

    @Upsert
    suspend fun upsertItems(items: List<FavoriteItemEntity>)

    @Query("DELETE FROM fav_items WHERE mediaId = :mediaId AND bvid = :bvid")
    suspend fun deleteItem(mediaId: String, bvid: String): Int

    @Query("DELETE FROM fav_items WHERE mediaId = :mediaId")
    suspend fun deleteItemsInFolder(mediaId: String): Int

    @Query("DELETE FROM fav_items WHERE addedAtSec < :cutoffSec")
    suspend fun pruneItemsOlderThan(cutoffSec: Long): Int

    @Query("DELETE FROM fav_items")
    suspend fun clearItems()

    @Transaction
    suspend fun replaceFolderItems(mediaId: String, items: List<FavoriteItemEntity>) {
        deleteItemsInFolder(mediaId)
        upsertItems(items)
    }
}
