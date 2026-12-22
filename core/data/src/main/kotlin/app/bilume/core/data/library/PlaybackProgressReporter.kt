package app.bilume.core.data.library

import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.data.support.currentOrDefault
import app.bilume.core.database.dao.HistoryDao
import app.bilume.core.database.dao.PlaybackProgressDao
import app.bilume.core.database.entity.HistoryEntity
import app.bilume.core.database.entity.PlaybackProgressEntity
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.network.BiliApi
import app.bilume.core.player.PlaybackHistoryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 观看进度存储与心跳上报（docs/technical-design.md §5.8、docs/player-engine.md §2）。
 *
 * - 本地 Room `playback_progress` 为单一数据源；`reportProgress` 先落库，再异步上报心跳；
 * - 心跳不阻塞播放：同一视频的新进度覆盖旧上报任务；失败最多重试 [MAX_HEARTBEAT_RETRIES] 次；
 * - 播放中 15s 心跳与暂停/退出/切视频的即时补报由 `PlaybackController` 驱动；
 * - 隐私设置 `playbackHistoryEnabled=false` 时不写历史、不上报心跳，仅保留本地续播进度。
 */
class PlaybackProgressReporter(
    private val api: BiliApi,
    private val playbackProgressDao: PlaybackProgressDao? = null,
    private val historyDao: HistoryDao? = null,
    private val settingsRepository: SettingsRepository? = null,
    scope: CoroutineScope? = null,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
    private val aidLookup: suspend (String) -> Long? = { null },
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
) : PlaybackHistoryStore {

    private data class VideoMeta(
        val aid: Long,
        val title: String,
        val coverUrl: String,
        val upName: String,
    )

    private val ownsScope = scope == null
    private val reporterScope: CoroutineScope =
        scope ?: CoroutineScope(SupervisorJob() + dispatcherProvider.io)
    private val metaLock = Any()
    private val videoMeta = HashMap<String, VideoMeta>()
    private val jobLock = Any()
    private val heartbeatJobs = HashMap<String, Job>()

    fun observeProgress(bvid: String, cid: Long): Flow<PlaybackProgressEntity?> {
        val dao = playbackProgressDao ?: return flowOf(null)
        return dao.observe(bvid, cid)
    }

    /** 记录视频元信息（aid 与历史标题等），供心跳与历史条目使用。 */
    fun registerVideo(
        bvid: String,
        aid: Long,
        title: String = "",
        coverUrl: String = "",
        upName: String = "",
    ) {
        if (bvid.isBlank() || aid <= 0L) return
        synchronized(metaLock) {
            val existing = videoMeta[bvid]
            videoMeta[bvid] = VideoMeta(
                aid = aid,
                title = title.ifBlank { existing?.title.orEmpty() },
                coverUrl = coverUrl.ifBlank { existing?.coverUrl.orEmpty() },
                upName = upName.ifBlank { existing?.upName.orEmpty() },
            )
        }
    }

    override suspend fun loadProgress(bvid: String, cid: Long): Long? {
        val dao = playbackProgressDao ?: return null
        return try {
            withContext(dispatcherProvider.io) {
                dao.getPositionMs(bvid, cid)
                    ?: historyDao?.get(bvid)?.takeIf { it.cid == cid || it.cid == 0L }?.progressMs
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun reportProgress(bvid: String, cid: Long, positionMs: Long, durationMs: Long) {
        if (bvid.isBlank() || cid <= 0L) return
        val safePosition = positionMs.coerceAtLeast(0L)
        val safeDuration = durationMs.coerceAtLeast(0L)
        val nowSec = clockSec()
        val prefs = settingsRepository.currentOrDefault()
        val recordHistory = prefs.privacy.playbackHistoryEnabled

        try {
            withContext(dispatcherProvider.io) {
                persistLocal(bvid, cid, safePosition, safeDuration, nowSec, recordHistory)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 本地写失败不阻断播放；仍尝试心跳上报。
        }

        if (!recordHistory) return
        scheduleHeartbeat(bvid, cid, safePosition)
    }

    /** 立即执行一次带重试的心跳（测试与手动补报使用）；不抛出网络异常。 */
    suspend fun heartbeatNow(
        bvid: String,
        cid: Long,
        positionMs: Long,
    ): AppResult<Unit> {
        val aid = resolveAid(bvid) ?: return AppResult.Success(Unit)
        val playedTimeSec = (positionMs.coerceAtLeast(0L) / 1000L)
        var lastError: app.bilume.core.common.AppError? = null
        for (attempt in 0..MAX_HEARTBEAT_RETRIES) {
            try {
                when (val result = api.heartbeat(aid = aid, bvid = bvid, cid = cid, playedTimeSec = playedTimeSec)) {
                    is AppResult.Success -> return result
                    is AppResult.Failure -> lastError = result.error
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                lastError = app.bilume.core.common.AppError.Unknown(throwable)
            }
            if (attempt < MAX_HEARTBEAT_RETRIES) {
                try {
                    delay(retryDelayMs)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                }
            }
        }
        return AppResult.Failure(lastError ?: app.bilume.core.common.AppError.Unknown(null))
    }

    /** 等待所有在途心跳任务完成（测试/退出时使用）。 */
    suspend fun awaitPending() {
        val jobs = synchronized(jobLock) { heartbeatJobs.values.toList() }
        jobs.forEach { job ->
            try {
                job.join()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // 任务自身已处理错误。
            }
        }
    }

    fun cancelPending() {
        val jobs = synchronized(jobLock) {
            val copy = heartbeatJobs.values.toList()
            heartbeatJobs.clear()
            copy
        }
        jobs.forEach { it.cancel() }
    }

    /** 清空本地进度与内存元信息（退出登录/切换账号/清理播放历史）。 */
    suspend fun clearLocal() {
        cancelPending()
        synchronized(metaLock) { videoMeta.clear() }
        try {
            withContext(dispatcherProvider.io) {
                playbackProgressDao?.clear()
                historyDao?.clear()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 清理失败不抛出。
        }
    }

    fun close() {
        cancelPending()
        if (ownsScope) reporterScope.cancel()
    }

    private suspend fun persistLocal(
        bvid: String,
        cid: Long,
        positionMs: Long,
        durationMs: Long,
        nowSec: Long,
        recordHistory: Boolean,
    ) {
        val meta = synchronized(metaLock) { videoMeta[bvid] }
        playbackProgressDao?.upsert(
            PlaybackProgressEntity(
                bvid = bvid,
                cid = cid,
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAtSec = nowSec,
            ),
        )
        if (!recordHistory) return
        val historyDao = historyDao ?: return
        val existing = historyDao.get(bvid)
        historyDao.upsert(
            HistoryEntity(
                bvid = bvid,
                cid = cid,
                page = existing?.page ?: 1,
                epId = existing?.epId ?: 0L,
                title = meta?.title?.ifBlank { existing?.title.orEmpty() } ?: existing?.title.orEmpty(),
                coverUrl = meta?.coverUrl?.ifBlank { existing?.coverUrl.orEmpty() } ?: existing?.coverUrl.orEmpty(),
                upName = meta?.upName?.ifBlank { existing?.upName.orEmpty() } ?: existing?.upName.orEmpty(),
                progressMs = positionMs,
                durationMs = durationMs.takeIf { it > 0L } ?: existing?.durationMs ?: 0L,
                updatedAtSec = nowSec,
            ),
        )
    }

    private fun scheduleHeartbeat(bvid: String, cid: Long, positionMs: Long) {
        synchronized(jobLock) {
            heartbeatJobs.remove(bvid)?.cancel()
            val job = reporterScope.launch(dispatcherProvider.io, start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    heartbeatNow(bvid, cid, positionMs)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // 心跳失败静默降级，下一次心跳覆盖。
                } finally {
                    synchronized(jobLock) {
                        if (heartbeatJobs[bvid]?.isActive != true) heartbeatJobs.remove(bvid)
                    }
                }
            }
            heartbeatJobs[bvid] = job
            job.start()
        }
    }

    private suspend fun resolveAid(bvid: String): Long? {
        synchronized(metaLock) { videoMeta[bvid]?.aid }?.let { if (it > 0L) return it }
        return try {
            aidLookup(bvid)?.takeIf { it > 0L }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MAX_HEARTBEAT_RETRIES: Int = 2
        const val DEFAULT_RETRY_DELAY_MS: Long = 500L
        const val HEARTBEAT_INTERVAL_MS: Long = 15_000L
    }
}
