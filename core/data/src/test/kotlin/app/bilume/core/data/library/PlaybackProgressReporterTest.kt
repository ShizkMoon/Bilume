package app.bilume.core.data.library

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.FakeSettingsRepository
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.database.dao.PlaybackProgressDao
import app.bilume.core.database.entity.PlaybackProgressEntity
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.PrivacyPreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackProgressReporterTest {

    private class FakePlaybackProgressDao : PlaybackProgressDao {
        private val state = MutableStateFlow<PlaybackProgressEntity?>(null)
        var clearCount = 0

        override fun observe(bvid: String, cid: Long): Flow<PlaybackProgressEntity?> = state

        override suspend fun get(bvid: String, cid: Long): PlaybackProgressEntity? = state.value

        override suspend fun getPositionMs(bvid: String, cid: Long): Long? = state.value?.positionMs

        override suspend fun recentForVideo(bvid: String, limit: Int): List<PlaybackProgressEntity> =
            listOfNotNull(state.value)

        override suspend fun upsert(progress: PlaybackProgressEntity) {
            state.value = progress
        }

        override suspend fun delete(bvid: String, cid: Long): Int {
            if (state.value == null) return 0
            state.value = null
            return 1
        }

        override suspend fun pruneOlderThan(cutoffSec: Long): Int = 0

        override suspend fun clear() {
            clearCount++
            state.value = null
        }
    }

    @Test
    fun reportProgress_persistsLocalProgress_whenHistoryDisabled_andSkipsHeartbeat() = runTest {
        val dao = FakePlaybackProgressDao()
        var heartbeatCalls = 0
        val api = fakeBiliApi(
            mapOf(
                "heartbeat" to {
                    heartbeatCalls++
                    AppResult.Success(Unit)
                },
            ),
        )
        val settings = FakeSettingsRepository(
            AppPreferences(privacy = PrivacyPreferences(playbackHistoryEnabled = false)),
        )
        val reporter = PlaybackProgressReporter(
            api = api,
            playbackProgressDao = dao,
            settingsRepository = settings,
            scope = backgroundScope,
            dispatcherProvider = testDispatchers(),
            clockSec = { 1_700_000_000L },
        )
        reporter.registerVideo("BV1", aid = 1001L)

        reporter.reportProgress("BV1", 2001L, positionMs = 42_000L, durationMs = 120_000L)
        reporter.awaitPending()

        assertEquals(42_000L, reporter.loadProgress("BV1", 2001L))
        assertEquals(0, heartbeatCalls)
    }

    @Test
    fun heartbeatNow_retriesTwice_thenSucceeds() = runTest {
        val dao = FakePlaybackProgressDao()
        var heartbeatCalls = 0
        val api = fakeBiliApi(
            mapOf(
                "heartbeat" to {
                    heartbeatCalls++
                    if (heartbeatCalls < 3) {
                        AppResult.Failure(AppError.NetworkUnavailable)
                    } else {
                        AppResult.Success(Unit)
                    }
                },
            ),
        )
        val reporter = PlaybackProgressReporter(
            api = api,
            playbackProgressDao = dao,
            scope = backgroundScope,
            dispatcherProvider = testDispatchers(),
            retryDelayMs = 0L,
        )
        reporter.registerVideo("BV1", aid = 1001L)

        val result = reporter.heartbeatNow("BV1", 2001L, positionMs = 12_000L)

        assertTrue(result is AppResult.Success)
        assertEquals(3, heartbeatCalls)
    }

    @Test
    fun reportProgress_withHistoryEnabled_schedulesHeartbeat_usingRegisteredAid() = runTest {
        val dao = FakePlaybackProgressDao()
        var heartbeatCalls = 0
        val api = fakeBiliApi(
            mapOf(
                "heartbeat" to {
                    heartbeatCalls++
                    AppResult.Success(Unit)
                },
            ),
        )
        val reporter = PlaybackProgressReporter(
            api = api,
            playbackProgressDao = dao,
            scope = backgroundScope,
            dispatcherProvider = testDispatchers(),
            clockSec = { 1_700_000_000L },
        )
        reporter.registerVideo("BV1", aid = 1001L)

        reporter.reportProgress("BV1", 2001L, positionMs = 15_000L, durationMs = 120_000L)
        reporter.awaitPending()

        assertEquals(1, heartbeatCalls)
        assertEquals(15_000L, reporter.loadProgress("BV1", 2001L))
    }

    @Test
    fun loadProgress_withoutDaoOrHistory_returnsNull() = runTest {
        val api = fakeBiliApi(emptyMap())
        val reporter = PlaybackProgressReporter(
            api = api,
            scope = backgroundScope,
            dispatcherProvider = testDispatchers(),
        )

        assertNull(reporter.loadProgress("BV1", 2001L))
    }

    @Test
    fun heartbeatNow_doesNotRetryNonRetryableFailures() = runTest {
        val errors = listOf(
            AppError.Http(400),
            AppError.Http(404),
            AppError.Http(429),
            AppError.Api(code = -352, message = "风控", kind = ApiErrorKind.RiskControl),
            AppError.Api(code = -101, message = "未登录", kind = ApiErrorKind.Unauthorized),
            AppError.Api(code = -403, message = "禁止", kind = ApiErrorKind.Forbidden),
            AppError.Api(code = -400, message = "参数错误", kind = ApiErrorKind.Unknown),
            AppError.Parse("heartbeat", "bad json"),
            AppError.LoginRequired,
        )
        for (error in errors) {
            var heartbeatCalls = 0
            val api = fakeBiliApi(
                mapOf(
                    "heartbeat" to {
                        heartbeatCalls++
                        AppResult.Failure(error)
                    },
                ),
            )
            val reporter = PlaybackProgressReporter(
                api = api,
                scope = backgroundScope,
                dispatcherProvider = testDispatchers(),
                retryDelayMs = 10_000L,
            )
            reporter.registerVideo("BV1", aid = 1001L)

            val result = reporter.heartbeatNow("BV1", 2001L, positionMs = 12_000L)

            assertTrue("expected failure for $error", result is AppResult.Failure)
            assertEquals(error, (result as AppResult.Failure).error)
            assertEquals("should not retry $error", 1, heartbeatCalls)
        }
    }

    @Test
    fun heartbeatNow_retriesTransientFailuresUpToMaxRetries() = runTest {
        val errors = listOf(
            AppError.Timeout,
            AppError.Http(503),
            AppError.Api(code = 503, message = "server", kind = ApiErrorKind.Server),
            AppError.Unknown(IllegalStateException("unknown")),
        )
        for (error in errors) {
            var heartbeatCalls = 0
            val api = fakeBiliApi(
                mapOf(
                    "heartbeat" to {
                        heartbeatCalls++
                        AppResult.Failure(error)
                    },
                ),
            )
            val reporter = PlaybackProgressReporter(
                api = api,
                scope = backgroundScope,
                dispatcherProvider = testDispatchers(),
                retryDelayMs = 0L,
            )
            reporter.registerVideo("BV1", aid = 1001L)

            val result = reporter.heartbeatNow("BV1", 2001L, positionMs = 12_000L)

            assertTrue(result is AppResult.Failure)
            assertEquals(error, (result as AppResult.Failure).error)
            assertEquals(1 + PlaybackProgressReporter.MAX_HEARTBEAT_RETRIES, heartbeatCalls)
        }
    }

    @Test
    fun reportProgress_newProgressReplacesOldHeartbeat_andCleansJobMap() = runTest {
        val dao = FakePlaybackProgressDao()
        val playedTimes = ArrayList<Long>()
        val api = fakeBiliApi(
            mapOf(
                "heartbeat" to { args ->
                    val playedTimeSec = (args[3] as Number).toLong()
                    playedTimes += playedTimeSec
                    if (playedTimes.size == 1) {
                        AppResult.Failure(AppError.Timeout)
                    } else {
                        AppResult.Success(Unit)
                    }
                },
            ),
        )
        val reporter = PlaybackProgressReporter(
            api = api,
            playbackProgressDao = dao,
            scope = backgroundScope,
            dispatcherProvider = testDispatchers(),
            clockSec = { 1_700_000_000L },
            retryDelayMs = 10_000L,
        )
        reporter.registerVideo("BV1", aid = 1001L)

        reporter.reportProgress("BV1", 2001L, positionMs = 15_000L, durationMs = 120_000L)
        assertEquals(listOf(15L), playedTimes)
        assertEquals(1, reporter.pendingHeartbeatCount())

        reporter.reportProgress("BV1", 2001L, positionMs = 60_000L, durationMs = 120_000L)
        reporter.awaitPending()

        assertEquals(listOf(15L, 60L), playedTimes)
        assertEquals(0, reporter.pendingHeartbeatCount())
        assertEquals(60_000L, reporter.loadProgress("BV1", 2001L))
    }

    @Test
    fun cancelPending_clearsTrackedHeartbeats() = runTest {
        val api = fakeBiliApi(
            mapOf(
                "heartbeat" to { AppResult.Failure(AppError.Timeout) },
            ),
        )
        val reporter = PlaybackProgressReporter(
            api = api,
            scope = backgroundScope,
            dispatcherProvider = testDispatchers(),
            retryDelayMs = 10_000L,
        )
        reporter.registerVideo("BV1", aid = 1001L)

        reporter.reportProgress("BV1", 2001L, positionMs = 1_000L, durationMs = 10_000L)
        assertEquals(1, reporter.pendingHeartbeatCount())

        reporter.cancelPending()
        assertEquals(0, reporter.pendingHeartbeatCount())
        reporter.awaitPending()
    }

    @Suppress("UNCHECKED_CAST")
    private fun PlaybackProgressReporter.pendingHeartbeatCount(): Int {
        val field = PlaybackProgressReporter::class.java.getDeclaredField("heartbeatJobs")
        field.isAccessible = true
        return (field.get(this) as Map<String, Job>).size
    }
}
