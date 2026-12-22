package app.bilume.core.data.library

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.FakeSettingsRepository
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.database.dao.PlaybackProgressDao
import app.bilume.core.database.entity.PlaybackProgressEntity
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.PrivacyPreferences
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
}
