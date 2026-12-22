package app.bilume.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.database.dao.FavoriteDao
import app.bilume.core.database.dao.FeedSnapshotDao
import app.bilume.core.database.dao.HistoryDao
import app.bilume.core.database.dao.PlaybackProgressDao
import app.bilume.core.database.dao.SearchHistoryDao
import app.bilume.core.database.dao.TimelineMarkDao
import app.bilume.core.database.dao.VideoDetailDao
import app.bilume.core.database.dao.WatchLaterDao
import app.bilume.core.database.entity.FavoriteFolderEntity
import app.bilume.core.database.entity.FavoriteItemEntity
import app.bilume.core.database.entity.FeedSnapshotEntity
import app.bilume.core.database.entity.HistoryEntity
import app.bilume.core.database.entity.PlaybackProgressEntity
import app.bilume.core.database.entity.SearchHistoryEntity
import app.bilume.core.database.entity.TimelineMarkEntity
import app.bilume.core.database.entity.VideoDetailEntity
import app.bilume.core.database.entity.WatchLaterEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BilumeDatabaseTest {
    private lateinit var database: BilumeDatabase
    private lateinit var feedDao: FeedSnapshotDao
    private lateinit var videoDao: VideoDetailDao
    private lateinit var historyDao: HistoryDao
    private lateinit var progressDao: PlaybackProgressDao
    private lateinit var favoriteDao: FavoriteDao
    private lateinit var watchLaterDao: WatchLaterDao
    private lateinit var searchDao: SearchHistoryDao
    private lateinit var timelineDao: TimelineMarkDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BilumeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        feedDao = database.feedSnapshotDao()
        videoDao = database.videoDetailDao()
        historyDao = database.historyDao()
        progressDao = database.playbackProgressDao()
        favoriteDao = database.favoriteDao()
        watchLaterDao = database.watchLaterDao()
        searchDao = database.searchHistoryDao()
        timelineDao = database.timelineMarkDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun feedSnapshot_upsertsAndPrunesExpired() = runBlocking {
        feedDao.upsert(FeedSnapshotEntity("home", "old", nextKey = "k1", savedAtSec = 100))
        feedDao.upsert(FeedSnapshotEntity("home", "new", nextKey = null, end = true, savedAtSec = 200))
        feedDao.upsert(FeedSnapshotEntity("hot", "hot-payload", savedAtSec = 50))

        val home = feedDao.observe("home").first()
        assertNotNull(home)
        assertEquals("new", home?.payload)
        assertEquals(true, home?.end)
        assertNull(home?.nextKey)

        assertEquals(1, feedDao.pruneOlderThan(100))
        assertNull(feedDao.get("hot"))
        assertNotNull(feedDao.get("home"))

        assertEquals(1, feedDao.delete("home"))
        assertNull(feedDao.get("home"))
    }

    @Test
    fun videoDetail_ordersByUpdatedAtAndPrunes() = runBlocking {
        videoDao.upsert(VideoDetailEntity("BV1", "first", updatedAtSec = 10))
        videoDao.upsert(VideoDetailEntity("BV2", "second", updatedAtSec = 20))
        videoDao.upsert(VideoDetailEntity("BV3", "third", updatedAtSec = 30))

        assertEquals(listOf("BV3", "BV2"), videoDao.recent(2).map { it.bvid })
        assertEquals("first", videoDao.get("BV1")?.payload)

        assertEquals(1, videoDao.pruneOlderThan(20))
        assertNull(videoDao.get("BV1"))
        assertEquals(2, videoDao.recent(10).size)
    }

    @Test
    fun history_ordersPagesAndPrunes() = runBlocking {
        historyDao.upsert(
            HistoryEntity(
                bvid = "BV1",
                cid = 101,
                page = 1,
                epId = 0,
                title = "one",
                updatedAtSec = 10,
            ),
        )
        historyDao.upsert(
            HistoryEntity(
                bvid = "BV2",
                cid = 202,
                page = 2,
                epId = 9001,
                title = "two",
                updatedAtSec = 20,
            ),
        )
        historyDao.upsert(
            HistoryEntity(
                bvid = "BV3",
                cid = 303,
                page = 3,
                title = "three",
                updatedAtSec = 30,
            ),
        )

        assertEquals(
            listOf("BV3", "BV2"),
            historyDao.observeRecent(2).first().map { it.bvid },
        )
        assertEquals(
            listOf("BV2"),
            historyDao.page(limit = 1, offset = 1).map { it.bvid },
        )
        assertEquals(9001L, historyDao.get("BV2")?.epId)
        assertEquals(2, historyDao.get("BV2")?.page)

        assertEquals(1, historyDao.pruneOlderThan(20))
        assertEquals(listOf("BV3", "BV2"), historyDao.observeRecent(10).first().map { it.bvid })
    }

    @Test
    fun playbackProgress_isKeyedByBvidAndCid() = runBlocking {
        progressDao.upsert(
            PlaybackProgressEntity(
                bvid = "BV1",
                cid = 101,
                page = 1,
                positionMs = 1_000,
                durationMs = 10_000,
                updatedAtSec = 10,
            ),
        )
        progressDao.upsert(
            PlaybackProgressEntity(
                bvid = "BV1",
                cid = 102,
                page = 2,
                epId = 9001,
                positionMs = 2_000,
                durationMs = 20_000,
                updatedAtSec = 20,
            ),
        )
        progressDao.upsert(
            PlaybackProgressEntity(
                bvid = "BV1",
                cid = 101,
                page = 1,
                positionMs = 3_000,
                durationMs = 10_000,
                updatedAtSec = 30,
            ),
        )

        assertEquals(3_000L, progressDao.getPositionMs("BV1", 101))
        assertEquals(2_000L, progressDao.getPositionMs("BV1", 102))
        assertEquals(9001L, progressDao.get("BV1", 102)?.epId)
        assertEquals(2, progressDao.recentForVideo("BV1", 10).size)

        assertEquals(1, progressDao.pruneOlderThan(25))
        assertNull(progressDao.get("BV1", 102))
        assertNotNull(progressDao.get("BV1", 101))
        assertEquals(1, progressDao.delete("BV1", 101))
        assertNull(progressDao.get("BV1", 101))
    }

    @Test
    fun favorites_replacesFolderItemsAndTracksMembership() = runBlocking {
        favoriteDao.upsertFolders(
            listOf(
                FavoriteFolderEntity(mediaId = "1", title = "默认", count = 2, updatedAtSec = 10),
                FavoriteFolderEntity(mediaId = "2", title = "学习", count = 1, updatedAtSec = 20),
            ),
        )
        favoriteDao.upsertItems(
            listOf(
                FavoriteItemEntity(mediaId = "1", bvid = "BV1", title = "one", addedAtSec = 10),
                FavoriteItemEntity(mediaId = "1", bvid = "BV2", title = "two", addedAtSec = 20),
                FavoriteItemEntity(mediaId = "2", bvid = "BV3", title = "three", addedAtSec = 30),
            ),
        )

        assertEquals(
            listOf("2", "1"),
            favoriteDao.observeFolders(10).first().map { it.mediaId },
        )
        assertEquals(
            listOf("BV2", "BV1"),
            favoriteDao.observeItems("1", limit = 10, offset = 0).first().map { it.bvid },
        )
        assertEquals(
            listOf("BV1"),
            favoriteDao.pageItems("1", limit = 1, offset = 1).map { it.bvid },
        )
        assertTrue(favoriteDao.isFavorite("BV3"))
        assertTrue(favoriteDao.observeIsFavorite("BV1").first())

        favoriteDao.replaceFolderItems(
            "1",
            listOf(FavoriteItemEntity(mediaId = "1", bvid = "BV4", title = "four", addedAtSec = 40)),
        )
        assertFalse(favoriteDao.isFavorite("BV1"))
        assertFalse(favoriteDao.isFavorite("BV2"))
        assertTrue(favoriteDao.isFavorite("BV4"))
        assertTrue(favoriteDao.isFavorite("BV3"))

        assertEquals(1, favoriteDao.pruneItemsOlderThan(35))
        assertFalse(favoriteDao.isFavorite("BV3"))
        assertEquals(1, favoriteDao.deleteItem("1", "BV4"))
        assertEquals(1, favoriteDao.deleteFolder("1"))
        assertTrue(favoriteDao.getFolders(10).none { it.mediaId == "1" })
    }

    @Test
    fun watchLater_ordersPagesAndDeletes() = runBlocking {
        watchLaterDao.upsertAll(
            listOf(
                WatchLaterEntity(bvid = "BV1", title = "one", addedAtSec = 10),
                WatchLaterEntity(bvid = "BV2", title = "two", addedAtSec = 20),
                WatchLaterEntity(bvid = "BV3", title = "three", addedAtSec = 30),
            ),
        )

        assertEquals(
            listOf("BV3", "BV2"),
            watchLaterDao.observeRecent(2).first().map { it.bvid },
        )
        assertEquals(listOf("BV2"), watchLaterDao.page(1, 1).map { it.bvid })
        assertTrue(watchLaterDao.observeExists("BV1").first())

        assertEquals(1, watchLaterDao.delete("BV2"))
        assertNull(watchLaterDao.get("BV2"))
        assertEquals(1, watchLaterDao.pruneOlderThan(20))
        assertNull(watchLaterDao.get("BV1"))
        assertEquals(1, watchLaterDao.observeRecent(10).first().size)
    }

    @Test
    fun searchHistory_trimsToLimitAndRefreshesDuplicate() = runBlocking {
        searchDao.upsertAndTrim(SearchHistoryEntity("a", 10), limit = 3)
        searchDao.upsertAndTrim(SearchHistoryEntity("b", 20), limit = 3)
        searchDao.upsertAndTrim(SearchHistoryEntity("c", 30), limit = 3)
        searchDao.upsertAndTrim(SearchHistoryEntity("d", 40), limit = 3)

        assertEquals(
            listOf("d", "c", "b"),
            searchDao.observeRecent(10).first().map { it.query },
        )

        searchDao.upsertAndTrim(SearchHistoryEntity("b", 50), limit = 3)
        assertEquals(
            listOf("b", "d", "c"),
            searchDao.recent(10).map { it.query },
        )

        assertEquals(1, searchDao.delete("d"))
        assertEquals(1, searchDao.pruneOlderThan(45))
        assertEquals(listOf("b"), searchDao.recent(10).map { it.query })
        searchDao.clear()
        assertTrue(searchDao.recent(10).isEmpty())
    }

    @Test
    fun timelineMarks_replacesPrunesAndFiltersFreshRows() = runBlocking {
        val ttl = DatabaseCacheTtl.TIMELINE_MARKS_SEC
        val freshAt = 1_000_000L
        val staleAt = freshAt - ttl

        timelineDao.replaceForBvid(
            "BV1",
            listOf(
                TimelineMarkEntity(
                    bvid = "BV1",
                    startMs = 0,
                    endMs = 10_000,
                    kind = "Chapter",
                    label = "intro",
                    source = "ViewPoints",
                    fetchedAtSec = freshAt,
                ),
                TimelineMarkEntity(
                    bvid = "BV1",
                    startMs = 20_000,
                    endMs = 30_000,
                    kind = "Sponsor",
                    label = "ad",
                    source = "SponsorBlock",
                    fetchedAtSec = staleAt,
                ),
            ),
        )
        timelineDao.replaceForBvid(
            "BV2",
            listOf(
                TimelineMarkEntity(
                    bvid = "BV2",
                    startMs = 5_000,
                    endMs = 5_000,
                    kind = "HighEnergy",
                    label = "peak",
                    source = "LocalDanmaku",
                    fetchedAtSec = staleAt,
                ),
            ),
        )

        assertEquals(2, timelineDao.getAll("BV1").size)
        assertEquals(freshAt, timelineDao.latestFetchedAtSec("BV1"))
        assertEquals(
            listOf(0L, 20_000L),
            timelineDao.observeAll("BV1").first().map { it.startMs },
        )
        assertEquals(
            listOf(0L),
            timelineDao.observeFresh("BV1", minFetchedAtSec = freshAt - ttl + 1).first()
                .map { it.startMs },
        )

        timelineDao.replaceForBvid(
            "BV1",
            listOf(
                TimelineMarkEntity(
                    bvid = "BV1",
                    startMs = 40_000,
                    endMs = 50_000,
                    kind = "Outro",
                    label = "outro",
                    source = "Custom",
                    fetchedAtSec = freshAt,
                ),
            ),
        )
        assertEquals(listOf(40_000L), timelineDao.getAll("BV1").map { it.startMs })

        assertEquals(1, timelineDao.pruneExpired(nowSec = freshAt + ttl, ttlSec = ttl))
        assertTrue(timelineDao.getAll("BV2").isEmpty())
        assertEquals(1, timelineDao.getAll("BV1").size)

        assertEquals(1, timelineDao.clear("BV1"))
        assertTrue(timelineDao.getAll("BV1").isEmpty())
        timelineDao.clearAll()
    }
}
