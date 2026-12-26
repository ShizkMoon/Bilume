package app.bilume.core.data.action

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class RecordingActionApi(
    var fail: Boolean = false,
    var gate: CompletableDeferred<Unit>? = null,
    var coinGate: CompletableDeferred<Unit>? = null,
    var likeFail: Boolean = false,
    var coinFail: Boolean = false,
) : ActionApi {
    val calls = ArrayList<String>()

    override suspend fun like(bvid: String, aid: Long, liked: Boolean): AppResult<Unit> {
        calls += "like:$bvid:$liked"
        gate?.await()
        return if (fail || likeFail) AppResult.Failure(AppError.NetworkUnavailable) else AppResult.Success(Unit)
    }

    override suspend fun coin(bvid: String, aid: Long, count: Int): AppResult<Unit> {
        calls += "coin:$bvid:$count"
        coinGate?.await()
        return if (fail || coinFail) AppResult.Failure(AppError.NetworkUnavailable) else AppResult.Success(Unit)
    }

    override suspend fun favorite(bvid: String, aid: Long, favorite: Boolean, folderId: Long?): AppResult<Unit> {
        calls += "favorite:$bvid:$favorite:$folderId"
        return if (fail) AppResult.Failure(AppError.NetworkUnavailable) else AppResult.Success(Unit)
    }

    override suspend fun follow(mid: Long, follow: Boolean): AppResult<Unit> {
        calls += "follow:$mid:$follow"
        return if (fail) AppResult.Failure(AppError.NetworkUnavailable) else AppResult.Success(Unit)
    }

    override suspend fun forward(bvid: String, aid: Long, content: String?): AppResult<Unit> {
        calls += "forward:$bvid:$content"
        return if (fail) AppResult.Failure(AppError.NetworkUnavailable) else AppResult.Success(Unit)
    }
}

class ActionRepositoryTest {
    @Test
    fun toggleLike_failureRollsBackOptimisticState() = runTest {
        val api = RecordingActionApi(fail = true)
        val repository = ActionRepository(api)
        val defaults = ActionState(liked = false, likeCount = 10)

        val result = repository.toggleLike(bvid = "BV1", aid = 1L, currentLiked = false, currentLikeCount = 10)

        assertTrue(result is AppResult.Failure)
        assertEquals(listOf("like:BV1:true"), api.calls)
        val state = repository.videoState("BV1", defaults)
        assertFalse(state.liked)
        assertEquals(10, state.likeCount)
    }

    @Test
    fun toggleLike_successUpdatesStateAndEmitsInvalidation() = runTest {
        val api = RecordingActionApi()
        val repository = ActionRepository(api)
        val invalidations = ArrayList<ActionInvalidation>()
        val collector = backgroundScope.async {
            repository.invalidations.collect { invalidations += it }
        }
        testScheduler.runCurrent()

        val result = repository.toggleLike("BV1", 1L, currentLiked = false, currentLikeCount = 10)

        val state = (result as AppResult.Success).value
        assertTrue(state.liked)
        assertEquals(11, state.likeCount)
        testScheduler.runCurrent()
        assertEquals(listOf(ActionInvalidation.Video("BV1", ActionKind.Like)), invalidations)
        assertEquals(state, repository.videoState("BV1"))
        collector.cancel()
    }

    @Test
    fun duplicateInFlightLike_isIgnored() = runTest {
        val gate = CompletableDeferred<Unit>()
        val api = RecordingActionApi(gate = gate)
        val repository = ActionRepository(api)

        val first = async { repository.toggleLike("BV1", 1L, false, 10) }
        testScheduler.runCurrent()
        val second = repository.toggleLike("BV1", 1L, false, 10)
        gate.complete(Unit)
        testScheduler.runCurrent()

        assertTrue(first.await() is AppResult.Success)
        assertTrue(second is AppResult.Success)
        assertEquals(listOf("like:BV1:true"), api.calls)
    }

    @Test
    fun addCoin_marksCoinedAndKeepsItWhenMergingDefaults() = runTest {
        val repository = ActionRepository(RecordingActionApi())

        val result = repository.addCoin("BV1", 1L, count = 2, currentCoinCount = 5)

        val state = (result as AppResult.Success).value
        assertTrue(state.coined)
        assertEquals(7, state.coinCount)
        val merged = repository.videoState("BV1", ActionState(coinCount = 5))
        assertEquals(7, merged.coinCount)
        assertTrue(merged.coined)
        val untouched = repository.videoState("BV2", ActionState(coinCount = 5))
        assertEquals(5, untouched.coinCount)
        assertFalse(untouched.coined)
    }

    @Test
    fun coinAndFavoriteFailureRollBack() = runTest {
        val api = RecordingActionApi(fail = true)
        val repository = ActionRepository(api)

        assertTrue(repository.addCoin("BV1", 1L, count = 2, currentCoinCount = 5) is AppResult.Failure)
        assertTrue(repository.toggleFavorite("BV1", 1L, currentFavorited = false, currentFavoriteCount = 3) is AppResult.Failure)
        assertTrue(repository.toggleFollow(42L, currentFollowing = false, currentFollowerCount = 7) is AppResult.Failure)
        assertTrue(repository.forward("BV1", 1L, "转发", currentForwardCount = 1) is AppResult.Failure)

        assertEquals(5, repository.videoState("BV1", ActionState(coinCount = 5)).coinCount)
        assertFalse(repository.videoState("BV1", ActionState(coinCount = 5)).coined)
        assertFalse(repository.videoState("BV1", ActionState(favorited = false)).favorited)
        assertFalse(repository.userState(42L, ActionState(followed = false)).followed)
        assertFalse(repository.videoState("BV1", ActionState(forwarded = false)).forwarded)
    }

    @Test
    fun videoActionSequencePreservesFullStateAndCountBaselines() = runTest {
        val repository = ActionRepository(RecordingActionApi())
        val initial = ActionState(
            liked = false,
            likeCount = 10,
            coinCount = 100,
            favorited = false,
            favoriteCount = 3,
            forwarded = false,
            forwardCount = 4,
        )

        val liked = (repository.toggleLike(
            "BV1",
            1L,
            currentLiked = false,
            currentLikeCount = 10,
            currentState = initial,
        ) as AppResult.Success).value
        assertTrue(liked.liked)
        assertEquals(11, liked.likeCount)
        assertEquals(100, liked.coinCount)
        assertEquals(3, liked.favoriteCount)
        assertEquals(4, liked.forwardCount)

        val coined = (repository.addCoin(
            "BV1",
            1L,
            count = 1,
            currentCoinCount = liked.coinCount,
            currentState = liked,
        ) as AppResult.Success).value
        assertTrue(coined.coined)
        assertEquals(101, coined.coinCount)
        assertEquals(11, coined.likeCount)
        assertEquals(3, coined.favoriteCount)
        assertEquals(4, coined.forwardCount)

        val favorited = (repository.toggleFavorite(
            "BV1",
            1L,
            currentFavorited = false,
            currentFavoriteCount = 3,
            currentState = coined,
        ) as AppResult.Success).value
        assertTrue(favorited.favorited)
        assertEquals(4, favorited.favoriteCount)
        assertEquals(11, favorited.likeCount)
        assertEquals(101, favorited.coinCount)
        assertEquals(4, favorited.forwardCount)

        val forwarded = (repository.forward(
            "BV1",
            1L,
            currentForwardCount = 4,
            currentState = favorited,
        ) as AppResult.Success).value
        assertTrue(forwarded.forwarded)
        assertEquals(5, forwarded.forwardCount)
        assertEquals(11, forwarded.likeCount)
        assertEquals(101, forwarded.coinCount)
        assertEquals(4, forwarded.favoriteCount)

        val merged = repository.videoState("BV1", initial)
        assertEquals(forwarded, merged)
    }

    @Test
    fun failedCoinRollbackKeepsEarlierLikeOverride() = runTest {
        val api = RecordingActionApi()
        val repository = ActionRepository(api)
        val initial = ActionState(likeCount = 10, coinCount = 100, favoriteCount = 3)

        val liked = (repository.toggleLike(
            "BV1",
            1L,
            currentLiked = false,
            currentLikeCount = 10,
            currentState = initial,
        ) as AppResult.Success).value
        api.fail = true
        val failed = repository.addCoin(
            "BV1",
            1L,
            count = 1,
            currentCoinCount = liked.coinCount,
            currentState = liked,
        )

        assertTrue(failed is AppResult.Failure)
        val state = repository.videoState("BV1", initial)
        assertTrue(state.liked)
        assertEquals(11, state.likeCount)
        assertEquals(100, state.coinCount)
        assertFalse(state.coined)
        assertEquals(3, state.favoriteCount)
    }

    @Test
    fun lateLikeFailureKeepsConcurrentSuccessfulCoin() = runTest {
        val gate = CompletableDeferred<Unit>()
        val api = RecordingActionApi(gate = gate, likeFail = true)
        val repository = ActionRepository(api)
        val initial = ActionState(likeCount = 10, coinCount = 5, favoriteCount = 3)

        val like = async {
            repository.toggleLike("BV1", 1L, currentLiked = false, currentLikeCount = 10, currentState = initial)
        }
        testScheduler.runCurrent()
        val coin = repository.addCoin(
            "BV1",
            1L,
            count = 1,
            currentCoinCount = 5,
            currentState = initial,
        )
        assertTrue(coin is AppResult.Success)

        gate.complete(Unit)
        testScheduler.runCurrent()

        assertTrue(like.await() is AppResult.Failure)
        val state = repository.videoState("BV1", initial)
        assertFalse(state.liked)
        assertEquals(10, state.likeCount)
        assertEquals(6, state.coinCount)
        assertTrue(state.coined)
        assertEquals(3, state.favoriteCount)
    }

    @Test
    fun lateCoinFailureKeepsConcurrentSuccessfulLike() = runTest {
        val gate = CompletableDeferred<Unit>()
        val api = RecordingActionApi(coinGate = gate, coinFail = true)
        val repository = ActionRepository(api)
        val initial = ActionState(likeCount = 10, coinCount = 5, favoriteCount = 3)

        val coin = async {
            repository.addCoin("BV1", 1L, count = 1, currentCoinCount = 5, currentState = initial)
        }
        testScheduler.runCurrent()
        val like = repository.toggleLike(
            "BV1",
            1L,
            currentLiked = false,
            currentLikeCount = 10,
            currentState = initial,
        )
        assertTrue(like is AppResult.Success)

        gate.complete(Unit)
        testScheduler.runCurrent()

        assertTrue(coin.await() is AppResult.Failure)
        val state = repository.videoState("BV1", initial)
        assertTrue(state.liked)
        assertEquals(11, state.likeCount)
        assertEquals(5, state.coinCount)
        assertFalse(state.coined)
        assertEquals(3, state.favoriteCount)
    }

    @Test
    fun dynamicVideoLikeBaselineDoesNotOverrideDetailFavoriteCount() = runTest {
        val repository = ActionRepository(RecordingActionApi())
        val dynamicBaseline = ActionState(
            liked = false,
            likeCount = 10,
            forwarded = false,
            forwardCount = 4,
            favoriteCount = 0,
        )

        val liked = repository.toggleLike(
            "BV1",
            1L,
            currentLiked = false,
            currentLikeCount = 10,
            currentState = dynamicBaseline,
        )
        assertTrue(liked is AppResult.Success)

        val detailDefaults = ActionState(
            likeCount = 10,
            coinCount = 2,
            favoriteCount = 3,
            forwardCount = 4,
        )
        val detailState = repository.videoState("BV1", detailDefaults)
        assertTrue(detailState.liked)
        assertEquals(11, detailState.likeCount)
        assertEquals(3, detailState.favoriteCount)
        assertFalse(detailState.favorited)
        assertEquals(4, detailState.forwardCount)
        assertFalse(detailState.forwarded)
    }
}
