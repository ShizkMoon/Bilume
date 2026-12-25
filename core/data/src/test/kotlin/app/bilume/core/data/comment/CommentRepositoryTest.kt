package app.bilume.core.data.comment

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.model.Comment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentRepositoryTest {

    private class RecordingCommentWriteApi(
        private val likeHandler: suspend (Long, Long, Boolean) -> AppResult<Unit> =
            { _, _, _ -> AppResult.Success(Unit) },
        private val dislikeHandler: suspend (Long, Long, Boolean) -> AppResult<Unit> =
            { _, _, _ -> AppResult.Failure(AppError.Unknown(UnsupportedOperationException("dislike not used"))) },
    ) : CommentWriteApi {
        val likeCalls = ArrayList<Triple<Long, Long, Boolean>>()
        val dislikeCalls = ArrayList<Triple<Long, Long, Boolean>>()

        override suspend fun send(
            oid: Long,
            rootId: Long,
            parentId: Long,
            content: String,
        ): AppResult<Comment> = AppResult.Failure(
            AppError.Unknown(UnsupportedOperationException("send not used")),
        )

        override suspend fun like(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit> {
            likeCalls += Triple(oid, rpid, liked)
            return likeHandler(oid, rpid, liked)
        }

        override suspend fun dislike(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit> {
            dislikeCalls += Triple(oid, rpid, disliked)
            return dislikeHandler(oid, rpid, disliked)
        }
    }

    private fun TestScope.repository(writeApi: CommentWriteApi): CommentRepository = CommentRepository(
        api = fakeBiliApi(emptyMap()),
        writeApi = writeApi,
        dispatcherProvider = testDispatchers(),
    )

    @Test
    fun toggleLike_failureRollsBackInteraction() = runTest {
        val writeApi = RecordingCommentWriteApi(
            likeHandler = { _, _, _ -> AppResult.Failure(AppError.NetworkUnavailable) },
        )
        val repository = repository(writeApi)
        val comment = Comment(rpid = 10L, oid = 1L, likeCount = 10, liked = false)

        val result = repository.toggleLike(
            oid = 1L,
            rpid = 10L,
            currentLiked = false,
            currentLikeCount = 10,
        )

        assertTrue(result is AppResult.Failure)
        assertEquals(listOf(Triple(1L, 10L, true)), writeApi.likeCalls)
        assertEquals(comment, repository.effectiveComment(comment))
        assertTrue(repository.interactions.value.isEmpty())
    }

    @Test
    fun toggleLike_successKeepsNewState() = runTest {
        val writeApi = RecordingCommentWriteApi()
        val repository = repository(writeApi)
        val comment = Comment(rpid = 10L, oid = 1L, likeCount = 10, liked = false)

        val result = repository.toggleLike(
            oid = 1L,
            rpid = 10L,
            currentLiked = false,
            currentLikeCount = 10,
        )

        val target = (result as AppResult.Success).value
        assertTrue(target.liked)
        assertEquals(11, target.likeCount)
        assertEquals(target, repository.interactions.value[10L])
        val effective = repository.effectiveComment(comment)
        assertTrue(effective.liked)
        assertEquals(11, effective.likeCount)
    }

    @Test
    fun toggleLike_cancellationRollsBackAndRethrows() = runTest {
        val writeApi = RecordingCommentWriteApi(
            likeHandler = { _, _, _ -> throw CancellationException("cancelled") },
        )
        val repository = repository(writeApi)
        val comment = Comment(rpid = 10L, oid = 1L, likeCount = 10, liked = false)

        var cancelled = false
        try {
            repository.toggleLike(1L, 10L, currentLiked = false, currentLikeCount = 10)
        } catch (cancellation: CancellationException) {
            cancelled = true
        }

        assertTrue(cancelled)
        assertEquals(comment, repository.effectiveComment(comment))
        assertTrue(repository.interactions.value.isEmpty())
    }

    @Test
    fun interactions_evictLeastRecentlyUsedBeyondCapacity_andKeepNewState() = runTest {
        val repository = repository(RecordingCommentWriteApi())
        val capacity = CommentRepository.INTERACTION_CACHE_CAPACITY

        for (rpid in 1L..capacity) {
            val result = repository.toggleLike(
                oid = 1L,
                rpid = rpid,
                currentLiked = false,
                currentLikeCount = 0,
            )
            assertTrue(result is AppResult.Success)
        }
        assertEquals(capacity, repository.interactions.value.size)

        // 读取 rpid=1 使其成为最近使用；再新增一条应淘汰最久未用的 rpid=2。
        repository.effectiveComment(Comment(rpid = 1L, oid = 1L))

        val newest = capacity + 1L
        val result = repository.toggleLike(
            oid = 1L,
            rpid = newest,
            currentLiked = false,
            currentLikeCount = 0,
        )
        assertTrue(result is AppResult.Success)

        val snapshot = repository.interactions.value
        assertEquals(capacity, snapshot.size)
        assertTrue(1L in snapshot)
        assertFalse(2L in snapshot)
        assertEquals(true, snapshot[newest]?.liked)
        assertEquals(1, snapshot[newest]?.likeCount)

        val effective = repository.effectiveComment(
            Comment(rpid = newest, oid = 1L, likeCount = 0, liked = false),
        )
        assertTrue(effective.liked)
        assertEquals(1, effective.likeCount)
    }

    @Test
    fun toggleLike_coldCacheWithCurrentDisliked_cancelsDislikeFirst() = runTest {
        val writeApi = RecordingCommentWriteApi(
            likeHandler = { _, _, _ -> AppResult.Success(Unit) },
            dislikeHandler = { _, _, _ -> AppResult.Success(Unit) },
        )
        val repository = repository(writeApi)

        val result = repository.toggleLike(
            oid = 1L,
            rpid = 10L,
            currentLiked = false,
            currentLikeCount = 5,
            currentDisliked = true,
            type = 1,
        )

        val target = (result as AppResult.Success).value
        assertTrue(target.liked)
        assertFalse(target.disliked)
        assertEquals(6, target.likeCount)
        assertEquals(listOf(Triple(1L, 10L, false)), writeApi.dislikeCalls)
        assertEquals(listOf(Triple(1L, 10L, true)), writeApi.likeCalls)
        assertEquals(target, repository.interactions.value[10L])
    }

    @Test
    fun toggleLike_fromDislike_secondStepFailureKeepsCancelledState() = runTest {
        val writeApi = RecordingCommentWriteApi(
            likeHandler = { _, _, _ -> AppResult.Failure(AppError.NetworkUnavailable) },
            dislikeHandler = { _, _, _ -> AppResult.Success(Unit) },
        )
        val repository = repository(writeApi)
        val comment = Comment(rpid = 10L, oid = 1L, likeCount = 5, liked = false, disliked = false)

        assertTrue(
            repository.toggleDislike(
                oid = 1L,
                rpid = 10L,
                currentLiked = false,
                currentLikeCount = 5,
                currentDisliked = false,
            ) is AppResult.Success,
        )
        assertEquals(CommentInteraction(liked = false, likeCount = 5, disliked = true), repository.interactions.value[10L])

        val result = repository.toggleLike(
            oid = 1L,
            rpid = 10L,
            currentLiked = false,
            currentLikeCount = 5,
        )

        assertTrue(result is AppResult.Failure)
        assertEquals(
            listOf(Triple(1L, 10L, true), Triple(1L, 10L, false)),
            writeApi.dislikeCalls,
        )
        assertEquals(listOf(Triple(1L, 10L, true)), writeApi.likeCalls)
        val expected = CommentInteraction(liked = false, likeCount = 5, disliked = false)
        assertEquals(expected, repository.interactions.value[10L])
        assertEquals(
            comment.copy(liked = false, likeCount = 5, disliked = false),
            repository.effectiveComment(comment),
        )
    }

    @Test
    fun lateToggleAfterLogoutDoesNotWriteStaleInteraction() = runTest {
        val gate = CompletableDeferred<AppResult<Unit>>()
        val writeApi = RecordingCommentWriteApi(
            likeHandler = { _, _, _ -> gate.await() },
        )
        val repository = repository(writeApi)
        var result: AppResult<CommentInteraction>? = null
        val job = launch {
            result = repository.toggleLike(1L, 10L, currentLiked = false, currentLikeCount = 5)
        }
        runCurrent()
        assertTrue(writeApi.likeCalls.isNotEmpty())

        repository.clearLocalState()
        gate.complete(AppResult.Failure(AppError.NetworkUnavailable))
        job.join()

        assertTrue(result is AppResult.Failure)
        assertTrue(repository.interactions.value.isEmpty())
    }
}
