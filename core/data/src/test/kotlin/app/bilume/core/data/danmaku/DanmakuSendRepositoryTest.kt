package app.bilume.core.data.danmaku

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuSendRepositoryTest {
    @Test
    fun submit_whenLoggedOut_blocksLocallyAndKeepsDraft() = runTest {
        var calls = 0
        val endpoint = DanmakuSendEndpoint { _, _, _, _ ->
            calls++
            AppResult.Success(DanmakuSendAck(dmid = 1L, visible = true))
        }
        val repository = DanmakuSendRepository(
            endpoint = endpoint,
            isLoggedIn = { false },
            dispatcherProvider = testDispatchers(),
        )

        val result = repository.submit(cid = 100L, content = "你好", progressMs = 1_500)

        assertEquals(0, calls)
        assertEquals(AppResult.Failure(AppError.LoginRequired), result)
        val state = repository.state(100L)
        assertEquals(DanmakuSendPhase.Failed, state.phase)
        assertEquals("你好", state.draft?.content)
        assertEquals(1_500, state.draft?.progressMs)
        assertTrue(state.pending.isEmpty())
    }

    @Test
    fun submit_withDefaultT26Endpoint_failsTypedAndRemovesPending() = runTest {
        val repository = DanmakuSendRepository(
            isLoggedIn = { true },
            dispatcherProvider = testDispatchers(),
        )

        val result = repository.submit(cid = 100L, content = "弹幕", progressMs = 200)

        val failure = (result as AppResult.Failure).error
        assertTrue(failure is AppError.Api)
        assertEquals(-1, (failure as AppError.Api).code)
        assertEquals(ApiErrorKind.Unknown, failure.kind)
        val state = repository.state(100L)
        assertEquals(DanmakuSendPhase.Failed, state.phase)
        assertTrue(state.pending.isEmpty())
        assertEquals("弹幕", state.draft?.content)
    }

    @Test
    fun submit_successKeepsConfirmedPendingUntilReconciled() = runTest {
        var now = 1_000_000L
        val endpoint = DanmakuSendEndpoint { _, _, _, _ ->
            AppResult.Success(DanmakuSendAck(dmid = 777L, visible = true))
        }
        val repository = DanmakuSendRepository(
            endpoint = endpoint,
            isLoggedIn = { true },
            clockMs = { now },
            dispatcherProvider = testDispatchers(),
        )

        val result = repository.submit(cid = 100L, content = "来了", progressMs = 5_000, mode = DanmakuMode.Scroll)

        val confirmed = (result as AppResult.Success).value
        assertTrue(confirmed.localId < 0L)
        assertEquals(DanmakuSendPhase.Confirmed, confirmed.phase)
        assertEquals(777L, confirmed.dmid)
        val state = repository.state(100L)
        assertEquals(DanmakuSendPhase.Confirmed, state.phase)
        assertNull(state.draft)
        assertEquals(1, state.pending.size)

        val server = Danmaku(id = 888L, progressMs = 5_800, mode = DanmakuMode.Scroll, content = "来了")
        val merged = repository.reconcileSegment(100L, listOf(server))

        assertEquals(listOf(888L), merged.map { it.id })
        assertTrue(repository.pending(100L).isEmpty())
    }

    @Test
    fun reconcile_keepsUnmatchedPendingAndPurgesAfterTtl() = runTest {
        var now = 1_000_000L
        val endpoint = DanmakuSendEndpoint { _, _, _, _ ->
            AppResult.Success(DanmakuSendAck(dmid = 1L, visible = true))
        }
        val repository = DanmakuSendRepository(
            endpoint = endpoint,
            isLoggedIn = { true },
            clockMs = { now },
            dispatcherProvider = testDispatchers(),
        )
        repository.submit(cid = 100L, content = "本地", progressMs = 5_000, mode = DanmakuMode.Top)

        val server = Danmaku(id = 1L, progressMs = 5_000, mode = DanmakuMode.Top, content = "不同内容")
        val merged = repository.reconcileSegment(100L, listOf(server))
        assertEquals(2, merged.size)
        assertTrue(merged.any { it.id < 0L && it.content == "本地" })

        now += DanmakuSendRepository.PENDING_TTL_MS
        val expired = repository.reconcileSegment(100L, emptyList())
        assertTrue(expired.isEmpty())
        assertTrue(repository.pending(100L).isEmpty())
    }

    @Test
    fun cooldown_blocksSubmitWithoutCallingEndpoint() = runTest {
        var calls = 0
        val endpoint = DanmakuSendEndpoint { _, _, _, _ ->
            calls++
            AppResult.Success(DanmakuSendAck())
        }
        val repository = DanmakuSendRepository(
            endpoint = endpoint,
            isLoggedIn = { true },
            clockMs = { 10_000L },
            dispatcherProvider = testDispatchers(),
        )
        repository.setCooldown(100L, 20_000L)

        val result = repository.submit(100L, "冷却中", 100)

        assertTrue(result is AppResult.Failure)
        assertEquals(0, calls)
        assertEquals(DanmakuSendPhase.Cooldown, repository.state(100L).phase)
        assertEquals("冷却中", repository.state(100L).draft?.content)
    }

    @Test
    fun cancel_removesPendingImmediatelyAndKeepsDraft() = runTest {
        val endpoint = DanmakuSendEndpoint { _, _, _, _ ->
            AppResult.Success(DanmakuSendAck(dmid = 5L))
        }
        val repository = DanmakuSendRepository(
            endpoint = endpoint,
            isLoggedIn = { true },
            clockMs = { 1_000L },
            dispatcherProvider = testDispatchers(),
        )
        repository.submit(100L, "待发送", 300)
        repository.updateDraft(100L, "待发送", 300)

        repository.cancel(100L)

        assertTrue(repository.pending(100L).isEmpty())
        assertEquals(DanmakuSendPhase.Editing, repository.state(100L).phase)
        assertNotNull(repository.state(100L).draft)
        assertEquals("待发送", repository.state(100L).draft?.content)
    }
}
