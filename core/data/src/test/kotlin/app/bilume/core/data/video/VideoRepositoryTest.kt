package app.bilume.core.data.video

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.VideoJsonCodec
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.parseJsonObject
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.data.support.testVideo
import app.bilume.core.database.dao.VideoDetailDao
import app.bilume.core.database.entity.VideoDetailEntity
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoPage
import app.bilume.core.model.VideoSummary
import app.bilume.core.network.BiliApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class VideoRepositoryTest {

    private class RecordingVideoDetailDao : VideoDetailDao {
        val upserted = ArrayList<VideoDetailEntity>()
        private val stored = HashMap<String, VideoDetailEntity>()

        override fun observe(bvid: String): Flow<VideoDetailEntity?> = flowOf(stored[bvid])

        override suspend fun get(bvid: String): VideoDetailEntity? = stored[bvid]

        override suspend fun recent(limit: Int): List<VideoDetailEntity> =
            stored.values.sortedByDescending { it.updatedAtSec }.take(limit)

        override suspend fun upsert(detail: VideoDetailEntity) {
            upserted += detail
            stored[detail.bvid] = detail
        }

        override suspend fun delete(bvid: String): Int = if (stored.remove(bvid) != null) 1 else 0

        override suspend fun pruneOlderThan(cutoffSec: Long): Int {
            val stale = stored.values.filter { it.updatedAtSec < cutoffSec }.map { it.bvid }
            stale.forEach { stored.remove(it) }
            return stale.size
        }

        override suspend fun clear() {
            stored.clear()
        }
    }

    private fun fakeVideoApi(
        onVideoRelated: suspend (String) -> AppResult<List<VideoSummary>> = {
            AppResult.Failure(AppError.Unknown(null))
        },
        onVideoView: suspend (String) -> AppResult<VideoDetail>,
    ): BiliApi {
        val defaults = fakeBiliApi(emptyMap())
        return object : BiliApi by defaults {
            override suspend fun videoView(bvid: String): AppResult<VideoDetail> = onVideoView(bvid)

            override suspend fun videoRelated(bvid: String): AppResult<List<VideoSummary>> = onVideoRelated(bvid)
        }
    }

    @Test
    fun detail_cachesSuccessWithinTtl_andRefreshesAfterExpiry() = runTest {
        var nowSec = 1_700_000_000L
        var calls = 0
        val api = fakeVideoApi { bvid ->
            calls++
            AppResult.Success(VideoDetail(bvid = bvid, aid = 1001L, cid = 2001L, title = "title-$calls"))
        }
        val repository = VideoRepository(
            api = api,
            dispatcherProvider = testDispatchers(),
            clockSec = { nowSec },
        )

        val first = repository.detail("BV1")
        assertEquals(1, calls)
        assertEquals("title-1", (first as AppResult.Success).value.title)

        nowSec += VideoRepository.DETAIL_CACHE_TTL_SEC - 1
        val second = repository.detail("BV1")
        assertEquals(1, calls)
        assertEquals("title-1", (second as AppResult.Success).value.title)

        nowSec += 1
        assertNull(repository.cachedDetail("BV1"))
        val third = repository.detail("BV1")
        assertEquals(2, calls)
        assertEquals("title-2", (third as AppResult.Success).value.title)
    }

    @Test
    fun detail_forceRefreshBypassesFreshCache() = runTest {
        var calls = 0
        val api = fakeVideoApi { bvid ->
            calls++
            AppResult.Success(VideoDetail(bvid = bvid, aid = 1001L, title = "title-$calls"))
        }
        val repository = VideoRepository(api = api, dispatcherProvider = testDispatchers())

        repository.detail("BV1")
        assertEquals(1, calls)
        assertEquals("title-1", repository.cachedDetail("BV1")?.title)

        val forced = repository.detail("BV1", forceRefresh = true)
        assertEquals(2, calls)
        assertEquals("title-2", (forced as AppResult.Success).value.title)
        assertEquals("title-2", repository.cachedDetail("BV1")?.title)
    }

    @Test
    fun detail_coalescesFiveConcurrentRequestsIntoOneApiCall() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val api = fakeVideoApi { bvid ->
            calls++
            started.complete(Unit)
            release.await()
            AppResult.Success(VideoDetail(bvid = bvid, aid = 1001L, title = "coalesced"))
        }
        val repository = VideoRepository(api = api, dispatcherProvider = testDispatchers())

        val pending = List(5) { async { repository.detail("BV1") } }
        runCurrent()

        assertTrue(started.isCompleted)
        assertEquals(1, calls)

        release.complete(Unit)
        val results = pending.awaitAll()
        assertEquals(1, calls)
        assertTrue(results.all { it is AppResult.Success && it.value.title == "coalesced" })
    }

    @Test
    fun detail_failureIsNotCached() = runTest {
        var calls = 0
        var fail = true
        val api = fakeVideoApi { bvid ->
            calls++
            if (fail) {
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Success(VideoDetail(bvid = bvid, aid = 1001L, title = "ok"))
            }
        }
        val repository = VideoRepository(api = api, dispatcherProvider = testDispatchers())

        val first = repository.detail("BV1")
        assertTrue(first is AppResult.Failure)
        assertEquals(1, calls)
        assertNull(repository.cachedDetail("BV1"))

        fail = false
        val second = repository.detail("BV1")
        assertEquals(2, calls)
        assertEquals("ok", (second as AppResult.Success).value.title)
        assertNotNull(repository.cachedDetail("BV1"))
    }

    @Test
    fun detail_persistsSuccessToRoom_andSkipsFailure() = runTest {
        val dao = RecordingVideoDetailDao()
        var fail = false
        val api = fakeVideoApi { bvid ->
            if (fail) {
                AppResult.Failure(AppError.Timeout)
            } else {
                AppResult.Success(VideoDetail(bvid = bvid, aid = 1L, title = "room-$bvid"))
            }
        }
        val repository = VideoRepository(
            api = api,
            videoDetailDao = dao,
            dispatcherProvider = testDispatchers(),
            clockSec = { 1_700_000_000L },
        )

        repository.detail("BV1")
        assertEquals(1, dao.upserted.size)
        assertEquals("BV1", dao.upserted.single().bvid)
        assertEquals(1_700_000_000L, dao.upserted.single().updatedAtSec)

        fail = true
        assertTrue(repository.detail("BV1", forceRefresh = true) is AppResult.Failure)
        assertEquals(1, dao.upserted.size)
    }

    @Test
    fun detail_leaderCancellationDoesNotCancelWaiter() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        var calls = 0
        val api = fakeVideoApi { bvid ->
            val callIndex = ++calls
            if (callIndex == 1) {
                firstStarted.complete(Unit)
                CompletableDeferred<Unit>().await()
            } else {
                secondStarted.complete(Unit)
                secondGate.await()
            }
            AppResult.Success(VideoDetail(bvid = bvid, aid = 1001L, title = "call-$callIndex"))
        }
        val repository = VideoRepository(api = api, dispatcherProvider = testDispatchers())

        val leader = async { repository.detail("BV1") }
        runCurrent()
        assertTrue(firstStarted.isCompleted)
        val waiter = async { repository.detail("BV1") }
        runCurrent()
        assertEquals(1, calls)

        leader.cancel()
        runCurrent()
        assertTrue(leader.isCancelled)
        assertTrue(secondStarted.isCompleted)
        assertEquals(2, calls)

        secondGate.complete(Unit)
        val result = waiter.await()
        assertEquals("call-2", (result as AppResult.Success).value.title)
    }

    @Test
    fun detail_doesNotWaitForRelated_andRelatedRefreshesCacheAndQueue() = runTest {
        val dao = RecordingVideoDetailDao()
        var detailCalls = 0
        var relatedCalls = 0
        val relatedStarted = CompletableDeferred<Unit>()
        val relatedGate = CompletableDeferred<Unit>()
        val api = fakeVideoApi(
            onVideoView = { bvid ->
                detailCalls++
                AppResult.Success(
                    VideoDetail(
                        bvid = bvid,
                        aid = 1001L,
                        cid = 2001L,
                        title = "主视频",
                        pages = listOf(VideoPage(cid = 2001L, page = 1, title = "第一P", durationSec = 600L)),
                    ),
                )
            },
            onVideoRelated = {
                relatedCalls++
                relatedStarted.complete(Unit)
                relatedGate.await()
                AppResult.Success(
                    listOf(
                        testVideo("BV1R1", aid = 301L, cid = 3001L, title = "相关1"),
                        testVideo("BV1", aid = 1001L, cid = 2001L, title = "自身"),
                        testVideo("", aid = 302L, cid = 3002L),
                        testVideo("BV1R1", aid = 301L, cid = 3001L, title = "重复"),
                        testVideo("BV1R0", aid = 303L, cid = 0L, title = "无分P"),
                        testVideo("  BV1R2  ", aid = 304L, cid = 3002L, title = "相关2"),
                    ),
                )
            },
        )
        val repository = VideoRepository(
            api = api,
            videoDetailDao = dao,
            dispatcherProvider = testDispatchers(),
            clockSec = { 1_700_000_000L },
        )

        val detail = requireDetailSuccess(repository.detail("BV1"))
        assertEquals(1, detailCalls)
        assertEquals(0, relatedCalls)
        assertTrue(detail.related.isEmpty())
        assertEquals(1, dao.upserted.size)

        val pending = async { repository.related("BV1") }
        runCurrent()
        assertTrue(relatedStarted.isCompleted)
        assertEquals(1, relatedCalls)
        assertEquals(1, detailCalls)

        relatedGate.complete(Unit)
        val related = requireRelatedSuccess(pending.await())
        assertEquals(listOf("BV1R1", "BV1R0", "BV1R2"), related.map { it.bvid })
        assertEquals("相关1", related.first().title)
        assertEquals(listOf("BV1R1", "BV1R0", "BV1R2"), repository.cachedDetail("BV1")?.related?.map { it.bvid })
        assertEquals(2, dao.upserted.size)
        val persisted = VideoJsonCodec.decodeDetail(parseJsonObject(dao.upserted.last().payload)!!)
        assertNotNull(persisted)
        assertEquals(listOf("BV1R1", "BV1R0", "BV1R2"), persisted!!.related.map { it.bvid })

        val queue = repository.loadQueue("BV1", cid = 2001L)
        assertEquals(listOf("BV1/2001", "BV1R1/3001", "BV1R2/3002"), queue.map { "${it.bvid}/${it.cid}" })
        assertEquals(1, detailCalls)
    }

    @Test
    fun related_failureLeavesCachedRelatedAndRoomUntouched() = runTest {
        val dao = RecordingVideoDetailDao()
        var relatedCalls = 0
        var failRelated = true
        val api = fakeVideoApi(
            onVideoView = { bvid ->
                AppResult.Success(
                    VideoDetail(
                        bvid = bvid,
                        aid = 1001L,
                        title = "主视频",
                        related = listOf(testVideo("BV1OLD", aid = 201L, cid = 2001L)),
                    ),
                )
            },
            onVideoRelated = {
                relatedCalls++
                if (failRelated) {
                    AppResult.Failure(AppError.NetworkUnavailable)
                } else {
                    AppResult.Success(listOf(testVideo("BV1NEW", aid = 202L, cid = 2002L)))
                }
            },
        )
        val repository = VideoRepository(
            api = api,
            videoDetailDao = dao,
            dispatcherProvider = testDispatchers(),
            clockSec = { 1_700_000_000L },
        )
        requireDetailSuccess(repository.detail("BV1"))
        assertEquals(1, dao.upserted.size)

        val failed = repository.related("BV1")
        assertTrue(failed is AppResult.Failure)
        assertEquals(AppError.NetworkUnavailable, (failed as AppResult.Failure).error)
        assertEquals(listOf("BV1OLD"), repository.cachedDetail("BV1")?.related?.map { it.bvid })
        assertEquals(1, dao.upserted.size)

        failRelated = false
        val refreshed = requireRelatedSuccess(repository.related("BV1"))
        assertEquals(listOf("BV1NEW"), refreshed.map { it.bvid })
        assertEquals(2, relatedCalls)
        assertEquals(listOf("BV1NEW"), repository.cachedDetail("BV1")?.related?.map { it.bvid })
        assertEquals(2, dao.upserted.size)
    }

    @Test
    fun related_forceRefreshCallsOnlyRelatedAndUpdatesQueue() = runTest {
        var detailCalls = 0
        var relatedCalls = 0
        var related = listOf(testVideo("BV1R1", aid = 301L, cid = 3001L))
        val api = fakeVideoApi(
            onVideoView = { bvid ->
                detailCalls++
                AppResult.Success(VideoDetail(bvid = bvid, aid = 1001L, cid = 2001L, title = "主视频"))
            },
            onVideoRelated = {
                relatedCalls++
                AppResult.Success(related)
            },
        )
        val repository = VideoRepository(api = api, dispatcherProvider = testDispatchers())

        requireDetailSuccess(repository.detail("BV1"))
        assertEquals(1, detailCalls)
        assertEquals(listOf("BV1R1"), requireRelatedSuccess(repository.related("BV1")).map { it.bvid })
        assertEquals(1, relatedCalls)

        related = listOf(testVideo("BV1R2", aid = 302L, cid = 3002L))
        assertEquals(listOf("BV1R1"), requireRelatedSuccess(repository.related("BV1")).map { it.bvid })
        assertEquals(1, relatedCalls)

        val forced = requireRelatedSuccess(repository.related("BV1", forceRefresh = true))
        assertEquals(listOf("BV1R2"), forced.map { it.bvid })
        assertEquals(1, detailCalls)
        assertEquals(2, relatedCalls)
        assertEquals(listOf("BV1", "BV1R2"), repository.loadQueue("BV1", cid = 2001L).map { it.bvid })
    }

    @Test
    fun clearMemory_discardsStaleRelatedWrite() = runTest {
        val dao = RecordingVideoDetailDao()
        val relatedStarted = CompletableDeferred<Unit>()
        val relatedGate = CompletableDeferred<Unit>()
        val api = fakeVideoApi(
            onVideoView = { bvid ->
                AppResult.Success(VideoDetail(bvid = bvid, aid = 1001L, title = "主视频"))
            },
            onVideoRelated = {
                relatedStarted.complete(Unit)
                relatedGate.await()
                AppResult.Success(listOf(testVideo("BV1R1", aid = 301L, cid = 3001L)))
            },
        )
        val repository = VideoRepository(
            api = api,
            videoDetailDao = dao,
            dispatcherProvider = testDispatchers(),
            clockSec = { 1_700_000_000L },
        )
        requireDetailSuccess(repository.detail("BV1"))
        assertEquals(1, dao.upserted.size)

        val pending = async { repository.related("BV1") }
        runCurrent()
        assertTrue(relatedStarted.isCompleted)

        repository.clearMemory()
        relatedGate.complete(Unit)
        assertEquals(listOf("BV1R1"), requireRelatedSuccess(pending.await()).map { it.bvid })
        assertNull(repository.cachedDetail("BV1"))
        assertEquals(1, dao.upserted.size)
    }

    private fun requireDetailSuccess(result: AppResult<VideoDetail>): VideoDetail =
        when (result) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> error("预期成功，实际失败: ${result.error}")
        }

    private fun requireRelatedSuccess(result: AppResult<List<VideoSummary>>): List<VideoSummary> =
        when (result) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> error("预期成功，实际失败: ${result.error}")
        }

    @Test
    fun clearMemory_clearsCachedDetailAndInFlightCoalescing() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val firstRelease = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val secondRelease = CompletableDeferred<Unit>()
        var calls = 0
        val api = fakeVideoApi { bvid ->
            val callIndex = ++calls
            if (callIndex == 1) {
                firstStarted.complete(Unit)
                firstRelease.await()
            } else {
                secondStarted.complete(Unit)
                secondRelease.await()
            }
            AppResult.Success(VideoDetail(bvid = bvid, aid = 1001L, title = "call-$callIndex"))
        }
        val repository = VideoRepository(api = api, dispatcherProvider = testDispatchers())

        val first = async { repository.detail("BV1") }
        runCurrent()
        assertTrue(firstStarted.isCompleted)
        assertEquals(1, calls)

        repository.clearMemory()
        val second = async { repository.detail("BV1") }
        runCurrent()
        assertTrue(secondStarted.isCompleted)
        assertEquals(2, calls)

        firstRelease.complete(Unit)
        secondRelease.complete(Unit)
        val firstResult = first.await()
        val secondResult = second.await()
        assertEquals("call-1", (firstResult as AppResult.Success).value.title)
        assertEquals("call-2", (secondResult as AppResult.Success).value.title)
        assertEquals("call-2", repository.cachedDetail("BV1")?.title)
    }
}
