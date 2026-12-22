package app.bilume.core.data.feed

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.feedPage
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.data.support.testVideo
import app.bilume.core.data.support.videoItem
import app.bilume.core.database.dao.FeedSnapshotDao
import app.bilume.core.database.entity.FeedSnapshotEntity
import app.bilume.core.model.FeedItem
import app.bilume.core.model.FeedPage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeFeedSnapshotDao : FeedSnapshotDao {
    val rows = LinkedHashMap<String, FeedSnapshotEntity>()

    override fun observe(tab: String): Flow<FeedSnapshotEntity?> = flowOf(rows[tab])

    override suspend fun get(tab: String): FeedSnapshotEntity? = rows[tab]

    override suspend fun upsert(snapshot: FeedSnapshotEntity) {
        rows[snapshot.tab] = snapshot
    }

    override suspend fun delete(tab: String): Int = if (rows.remove(tab) != null) 1 else 0

    override suspend fun pruneOlderThan(cutoffSec: Long): Int {
        val before = rows.size
        rows.entries.removeAll { it.value.savedAtSec < cutoffSec }
        return before - rows.size
    }

    override suspend fun clear() = rows.clear()
}

class FeedRepositoryTest {
    @Test
    fun filterAndDedupe_keepsVideosOnlyAndDedupesByBvid() {
        val items = listOf(
            videoItem(testVideo("BV1")),
            FeedItem.Unknown(type = "ad", rawId = "x"),
            videoItem(testVideo("BV1", title = "重复")),
            videoItem(testVideo("")),
            videoItem(testVideo("BV2")),
        )

        val result = FeedRepository.filterAndDedupe(items)

        assertEquals(listOf("BV1", "BV2"), result.map { it.bvid })
        assertEquals("视频 BV1", result.first().title)
    }

    @Test
    fun pager_dedupesAcrossPages_andSavesFirstPageSnapshot() = runTest {
        val dispatchers = testDispatchers()
        val dao = FakeFeedSnapshotDao()
        var nowSec = 1_000L
        val requests = ArrayList<String?>()
        val api = fakeBiliApi(
            mapOf(
                "feedRecommend" to { args ->
                    val key = args[0] as String?
                    requests += key
                    when (key) {
                        null -> AppResult.Success(
                            feedPage(
                                items = listOf(
                                    videoItem(testVideo("BV1")),
                                    FeedItem.Unknown("ad", "1"),
                                    videoItem(testVideo("BV1")),
                                    videoItem(testVideo("BV2")),
                                ),
                                nextKey = "next-2",
                            ),
                        )
                        else -> AppResult.Success(
                            feedPage(
                                items = listOf(
                                    videoItem(testVideo("BV2")),
                                    videoItem(testVideo("BV3")),
                                ),
                                end = true,
                            ),
                        )
                    }
                },
            ),
        )
        val repository = FeedRepository(api, dao, dispatchers, clockSec = { nowSec })
        val pager = repository.createPager(backgroundScope, FeedTab.Recommend)

        pager.refresh()
        advanceUntilIdle()

        assertEquals("state=${pager.state.value}, requests=$requests", listOf("BV1", "BV2"), pager.state.value.items.map { it.bvid })
        assertEquals("next-2", pager.state.value.nextKey)
        assertFalse(pager.state.value.end)
        val snapshot = dao.rows[FeedTab.Recommend.key]
        assertNotNull(snapshot)
        assertEquals(1_000L, snapshot!!.savedAtSec)
        assertEquals("next-2", snapshot.nextKey)
        assertEquals(2, FeedSnapshotCodec.decode(snapshot.payload)!!.cards.size)

        pager.loadMore()
        advanceUntilIdle()

        assertEquals(listOf("BV1", "BV2", "BV3"), pager.state.value.items.map { it.bvid })
        assertTrue(pager.state.value.end)
        assertEquals(listOf(null, "next-2"), requests)
    }

    @Test
    fun snapshot_expiredOrCorrupt_isDeletedAndTreatedAsMissing() = runTest {
        val dispatchers = testDispatchers()
        val dao = FakeFeedSnapshotDao()
        var nowSec = 100_000L
        val api = fakeBiliApi(emptyMap())
        val repository = FeedRepository(api, dao, dispatchers, clockSec = { nowSec })

        val payload = FeedSnapshotCodec.encode(listOf(testVideo("BV1")), nextKey = null, end = true)
        dao.upsert(FeedSnapshotEntity(FeedTab.Recommend.key, payload, null, true, nowSec - 86_400L))
        assertNull(repository.getSnapshot(FeedTab.Recommend))
        assertNull(dao.rows[FeedTab.Recommend.key])

        dao.upsert(FeedSnapshotEntity(FeedTab.Popular.key, "{not-json", null, true, nowSec))
        assertNull(repository.getSnapshot(FeedTab.Popular))
        assertNull(dao.rows[FeedTab.Popular.key])

        dao.upsert(FeedSnapshotEntity(FeedTab.Popular.key, payload, null, true, nowSec + 10L))
        assertNull(repository.getSnapshot(FeedTab.Popular))
        assertNull(dao.rows[FeedTab.Popular.key])
    }

    @Test
    fun snapshot_validRoundTrip_andRefreshFailureKeepsExistingSnapshot() = runTest {
        val dispatchers = testDispatchers()
        val dao = FakeFeedSnapshotDao()
        val nowSec = 50_000L
        var fail = false
        val api = fakeBiliApi(
            mapOf(
                "feedRecommend" to {
                    if (fail) {
                        AppResult.Failure(AppError.NetworkUnavailable)
                    } else {
                        AppResult.Success(
                            FeedPage(
                                items = listOf(videoItem(testVideo("BV9"))),
                                nextKey = null,
                                end = true,
                            ),
                        )
                    }
                },
            ),
        )
        val repository = FeedRepository(api, dao, dispatchers, clockSec = { nowSec })
        val refreshed = repository.refresh(FeedTab.Recommend)
        assertTrue(refreshed is AppResult.Success)
        val snapshot = repository.getSnapshot(FeedTab.Recommend)
        assertNotNull(snapshot)
        assertEquals(listOf("BV9"), snapshot!!.cards.map { it.bvid })

        fail = true
        val failed = repository.refresh(FeedTab.Recommend)
        assertTrue(failed is AppResult.Failure)
        assertEquals(listOf("BV9"), repository.getSnapshot(FeedTab.Recommend)!!.cards.map { it.bvid })
    }
}
