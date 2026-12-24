package app.bilume.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.database.entity.AnimeFollowEntity
import app.bilume.core.database.entity.AnimeRuleEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class AnimeDatabaseTest {
    private lateinit var database: BilumeDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BilumeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun databaseVersion_is2() {
        assertEquals(2, database.openHelper.readableDatabase.version)
    }

    @Test
    fun followDao_ordersByUpdatedAt_upsertsDeletesAndUpdatesProgress() = runBlocking {
        val dao = database.animeFollowDao()
        dao.upsert(
            AnimeFollowEntity(
                bgmId = 1L,
                payload = """{"id":1}""",
                followedAtSec = 100L,
                lastEpisodeLabel = "",
                updatedAtSec = 100L,
            ),
        )
        dao.upsert(
            AnimeFollowEntity(
                bgmId = 2L,
                payload = """{"id":2}""",
                followedAtSec = 200L,
                lastEpisodeLabel = "",
                updatedAtSec = 200L,
            ),
        )

        assertEquals(listOf(2L, 1L), dao.observeAll().first().map { it.bgmId })
        assertEquals("""{"id":1}""", dao.find(1L)?.payload)

        assertEquals(1, dao.updateProgress(bgmId = 1L, lastEpisodeLabel = "第3话", updatedAtSec = 300L))
        val updated = dao.find(1L)
        assertNotNull(updated)
        assertEquals("第3话", updated?.lastEpisodeLabel)
        assertEquals(300L, updated?.updatedAtSec)
        assertEquals(listOf(1L, 2L), dao.observeAll().first().map { it.bgmId })

        assertEquals(0, dao.updateProgress(bgmId = 99L, lastEpisodeLabel = "x", updatedAtSec = 1L))
        assertEquals(1, dao.delete(2L))
        assertNull(dao.find(2L))
    }

    @Test
    fun ruleDao_ordersByUpdatedAt_updatesEnabledAndDeletes() = runBlocking {
        val dao = database.animeRuleDao()
        dao.upsert(
            AnimeRuleEntity(
                id = "rule-a",
                name = "规则 A",
                version = "1.0",
                author = "author-a",
                baseUrl = "https://a.example/",
                enabled = true,
                rawJson = """{"name":"规则 A"}""",
                updatedAtSec = 10L,
            ),
        )
        dao.upsert(
            AnimeRuleEntity(
                id = "rule-b",
                name = "规则 B",
                enabled = false,
                rawJson = """{"name":"规则 B"}""",
                updatedAtSec = 20L,
            ),
        )

        assertEquals(listOf("rule-b", "rule-a"), dao.observeAll().first().map { it.id })
        assertEquals("规则 A", dao.find("rule-a")?.name)

        assertEquals(1, dao.updateEnabled("rule-b", true))
        assertTrue(dao.find("rule-b")?.enabled == true)
        assertEquals(0, dao.updateEnabled("missing", false))

        assertEquals(1, dao.delete("rule-a"))
        assertNull(dao.find("rule-a"))
        assertEquals(listOf("rule-b"), dao.observeAll().first().map { it.id })
    }

    @Test
    fun migration1To2_createsAnimeTablesAndPreservesExistingRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "bilume-migration-${System.nanoTime()}.db"
        context.deleteDatabase(name)
        try {
            val file = context.getDatabasePath(name)
            file.parentFile?.mkdirs()
            SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
                V1_SCHEMA.forEach { legacy.execSQL(it) }
                legacy.execSQL(
                    "INSERT INTO history (bvid, cid, page, epId, title, coverUrl, upName, " +
                        "progressMs, durationMs, updatedAtSec) VALUES " +
                        "('BV1', 100, 1, 0, '旧记录', '', '', 0, 0, 123)",
                )
                legacy.version = 1
            }

            val migrated = BilumeDatabaseFactory.create(context, name)
            try {
                assertEquals(2, migrated.openHelper.readableDatabase.version)
                val history = migrated.historyDao().get("BV1")
                assertNotNull(history)
                assertEquals("旧记录", history?.title)

                migrated.animeFollowDao().upsert(
                    AnimeFollowEntity(
                        bgmId = 7L,
                        payload = """{"id":7}""",
                        followedAtSec = 1L,
                        updatedAtSec = 2L,
                    ),
                )
                assertEquals(7L, migrated.animeFollowDao().find(7L)?.bgmId)

                migrated.animeRuleDao().upsert(
                    AnimeRuleEntity(id = "rule-1", name = "迁移后规则", updatedAtSec = 3L),
                )
                assertEquals("迁移后规则", migrated.animeRuleDao().find("rule-1")?.name)
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private companion object {
        val V1_SCHEMA = listOf(
            "CREATE TABLE IF NOT EXISTS `feed_snapshots` (`tab` TEXT NOT NULL, `payload` TEXT NOT NULL, `nextKey` TEXT, `end` INTEGER NOT NULL, `savedAtSec` INTEGER NOT NULL, PRIMARY KEY(`tab`))",
            "CREATE INDEX IF NOT EXISTS `index_feed_snapshots_savedAtSec` ON `feed_snapshots` (`savedAtSec`)",
            "CREATE TABLE IF NOT EXISTS `video_details` (`bvid` TEXT NOT NULL, `payload` TEXT NOT NULL, `updatedAtSec` INTEGER NOT NULL, PRIMARY KEY(`bvid`))",
            "CREATE INDEX IF NOT EXISTS `index_video_details_updatedAtSec` ON `video_details` (`updatedAtSec`)",
            "CREATE TABLE IF NOT EXISTS `history` (`bvid` TEXT NOT NULL, `cid` INTEGER NOT NULL, `page` INTEGER NOT NULL, `epId` INTEGER NOT NULL, `title` TEXT NOT NULL, `coverUrl` TEXT NOT NULL, `upName` TEXT NOT NULL, `progressMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `updatedAtSec` INTEGER NOT NULL, PRIMARY KEY(`bvid`))",
            "CREATE INDEX IF NOT EXISTS `index_history_updatedAtSec` ON `history` (`updatedAtSec`)",
            "CREATE TABLE IF NOT EXISTS `playback_progress` (`bvid` TEXT NOT NULL, `cid` INTEGER NOT NULL, `page` INTEGER NOT NULL, `epId` INTEGER NOT NULL, `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `updatedAtSec` INTEGER NOT NULL, PRIMARY KEY(`bvid`, `cid`))",
            "CREATE INDEX IF NOT EXISTS `index_playback_progress_updatedAtSec` ON `playback_progress` (`updatedAtSec`)",
            "CREATE TABLE IF NOT EXISTS `fav_folders` (`mediaId` TEXT NOT NULL, `title` TEXT NOT NULL, `count` INTEGER NOT NULL, `updatedAtSec` INTEGER NOT NULL, PRIMARY KEY(`mediaId`))",
            "CREATE INDEX IF NOT EXISTS `index_fav_folders_updatedAtSec` ON `fav_folders` (`updatedAtSec`)",
            "CREATE TABLE IF NOT EXISTS `fav_items` (`mediaId` TEXT NOT NULL, `bvid` TEXT NOT NULL, `title` TEXT NOT NULL, `coverUrl` TEXT NOT NULL, `upName` TEXT NOT NULL, `addedAtSec` INTEGER NOT NULL, PRIMARY KEY(`mediaId`, `bvid`))",
            "CREATE INDEX IF NOT EXISTS `index_fav_items_bvid` ON `fav_items` (`bvid`)",
            "CREATE INDEX IF NOT EXISTS `index_fav_items_mediaId_addedAtSec` ON `fav_items` (`mediaId`, `addedAtSec`)",
            "CREATE TABLE IF NOT EXISTS `watch_later` (`bvid` TEXT NOT NULL, `title` TEXT NOT NULL, `coverUrl` TEXT NOT NULL, `upName` TEXT NOT NULL, `progressMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `addedAtSec` INTEGER NOT NULL, PRIMARY KEY(`bvid`))",
            "CREATE INDEX IF NOT EXISTS `index_watch_later_addedAtSec` ON `watch_later` (`addedAtSec`)",
            "CREATE TABLE IF NOT EXISTS `search_history` (`query` TEXT NOT NULL, `updatedAtSec` INTEGER NOT NULL, PRIMARY KEY(`query`))",
            "CREATE INDEX IF NOT EXISTS `index_search_history_updatedAtSec` ON `search_history` (`updatedAtSec`)",
            "CREATE TABLE IF NOT EXISTS `timeline_marks` (`bvid` TEXT NOT NULL, `startMs` INTEGER NOT NULL, `endMs` INTEGER NOT NULL, `kind` TEXT NOT NULL, `label` TEXT NOT NULL, `source` TEXT NOT NULL, `fetchedAtSec` INTEGER NOT NULL, PRIMARY KEY(`bvid`, `startMs`, `endMs`, `kind`, `source`))",
            "CREATE INDEX IF NOT EXISTS `index_timeline_marks_fetchedAtSec` ON `timeline_marks` (`fetchedAtSec`)",
        )
    }
}
