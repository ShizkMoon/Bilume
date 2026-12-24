package app.bilume.core.data.video

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.database.dao.VideoDetailDao
import app.bilume.core.database.entity.VideoDetailEntity
import app.bilume.core.model.VideoDetail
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
        onVideoView: suspend (String) -> AppResult<VideoDetail>,
    ): BiliApi {
        val defaults = fakeBiliApi(emptyMap())
        return object : BiliApi by defaults {
            override suspend fun videoView(bvid: String): AppResult<VideoDetail> = onVideoView(bvid)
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
