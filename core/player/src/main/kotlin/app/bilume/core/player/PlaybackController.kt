package app.bilume.core.player

import app.bilume.core.common.AppResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PlaybackControllerConfig(
    val progressHeartbeatMs: Long = DEFAULT_PROGRESS_HEARTBEAT_MS,
    val progressMaxRetries: Int = DEFAULT_PROGRESS_MAX_RETRIES,
    val progressRetryDelayMs: Long = DEFAULT_PROGRESS_RETRY_DELAY_MS,
) {
    companion object {
        const val DEFAULT_PROGRESS_HEARTBEAT_MS: Long = 15_000L
        const val DEFAULT_PROGRESS_MAX_RETRIES: Int = 2
        const val DEFAULT_PROGRESS_RETRY_DELAY_MS: Long = 500L
    }
}

/**
 * 纯 JVM 播放协调器（docs/player-engine.md §2、§6；不处理解码、View、MediaSession 或 PiP）。
 *
 * 职责：
 * - 通过注入的 [PlaybackMediaResolver] 解析播放源并调用 [PlayerEngine.load]；
 * - 把 [PlayerEngine.state] 归约为对外 [state]，按 [PlaybackErrorClassifier] 自动降级重试一次；
 * - 读取续播进度并按节流上报心跳（内存缓存 + 可注入时钟），暂停/退出/切视频立即补报；
 * - 暴露 [CdnCandidateSelector] 排序入口与 [PlaybackQueueSource] 连播查询。
 */
class PlaybackController(
    private val engine: PlayerEngine,
    private val resolver: PlaybackMediaResolver,
    private val history: PlaybackHistoryStore,
    private val queue: PlaybackQueueSource,
    private val cdnSelector: CdnCandidateSelector,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val config: PlaybackControllerConfig = PlaybackControllerConfig(),
) {
    private val _state = MutableStateFlow<PlayerState>(PlayerState.Idle)
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _currentItem = MutableStateFlow<PlaybackQueueItem?>(null)
    val currentItem: StateFlow<PlaybackQueueItem?> = _currentItem.asStateFlow()

    private val _subtitles = MutableStateFlow<List<SubtitleTrack>>(emptyList())
    val subtitles: StateFlow<List<SubtitleTrack>> = _subtitles.asStateFlow()

    private val _timelineMarks = MutableStateFlow<List<TimelineMark>>(emptyList())
    val timelineMarks: StateFlow<List<TimelineMark>> = _timelineMarks.asStateFlow()

    val isPlaying: StateFlow<Boolean>
        get() = engine.isPlaying

    val positionMs: StateFlow<Long>
        get() = engine.positionMs

    private val progressThrottle = ProgressReportThrottle(config.progressHeartbeatMs)
    private val resumeCache = HashMap<Pair<String, Long>, Long>()
    private var loadJob: Job? = null
    private var supplementJob: Job? = null
    private var activeMedia: PlayableMedia? = null
    private var activeDurationMs: Long = 0L
    private var desiredPlayWhenReady: Boolean = true
    private var speed: Float = 1f
    private var volume: Float = 1f
    private var autoRetryUsed: Boolean = false
    private var released: Boolean = false

    init {
        scope.launch {
            engine.state.collect { engineState -> onEngineState(engineState) }
        }
        scope.launch {
            engine.positionMs.collect { position -> onPositionChanged(position) }
        }
    }

    /** 加载并准备播放条目；[startPositionMs] 为空时读取内存缓存或 [PlaybackHistoryStore]。 */
    fun load(
        item: PlaybackQueueItem,
        playWhenReady: Boolean = true,
        startPositionMs: Long? = null,
    ) {
        val previous = _currentItem.value
        if (previous != null && previous != item) {
            flushProgress(force = true)
        }
        released = false
        desiredPlayWhenReady = playWhenReady
        launchLoad(item, startPositionMs)
    }

    fun load(
        bvid: String,
        cid: Long,
        qn: Int = 0,
        title: String = "",
        playWhenReady: Boolean = true,
        startPositionMs: Long? = null,
    ) {
        load(
            item = PlaybackQueueItem(bvid = bvid, cid = cid, qn = qn, title = title),
            playWhenReady = playWhenReady,
            startPositionMs = startPositionMs,
        )
    }

    fun play() {
        desiredPlayWhenReady = true
        engine.play()
    }

    fun pause() {
        desiredPlayWhenReady = false
        flushProgress(force = true)
        engine.pause()
    }

    fun seekTo(positionMs: Long) {
        val upper = currentDurationMs()
        val clamped = if (upper > 0L) positionMs.coerceIn(0L, upper) else positionMs.coerceAtLeast(0L)
        engine.seekTo(clamped)
    }

    fun setSpeed(speed: Float) {
        if (!speed.isFinite() || speed <= 0f) return
        this.speed = speed
        engine.setSpeed(speed)
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        this.volume = clamped
        engine.setVolume(clamped)
    }

    /** 用户触发的重试：重置自动重试额度并重新解析当前条目。 */
    fun retry() {
        val item = _currentItem.value ?: return
        if (released) return
        autoRetryUsed = false
        _state.value = PlayerState.Preparing
        launchLoad(item, startPositionMsOverride = engine.currentPositionMs().coerceAtLeast(0L))
    }

    /**
     * 接管后台会话中已经在播放的条目：不重新解析或加载，直接同步控制器状态与进度节流。
     */
    fun adoptExisting(item: PlaybackQueueItem) {
        loadJob?.cancel()
        loadJob = null
        supplementJob?.cancel()
        supplementJob = null
        released = false
        autoRetryUsed = false
        _currentItem.value = item
        val engineState = engine.state.value
        _state.value = engineState
        activeMedia = null
        activeDurationMs = engine.durationMs
        if (engineState is PlayerState.Ready) {
            desiredPlayWhenReady = engineState.playWhenReady
            speed = engineState.speed
        } else {
            desiredPlayWhenReady = false
        }
        progressThrottle.reset()
        progressThrottle.markReported(clock(), engine.currentPositionMs().coerceAtLeast(0L))
    }

    /** 立即补报当前进度并释放引擎。 */
    fun release() {
        if (released) return
        flushProgress(force = true)
        released = true
        loadJob?.cancel()
        loadJob = null
        supplementJob?.cancel()
        supplementJob = null
        engine.release()
        _state.value = PlayerState.Released
    }

    /** 当前条目之后的下一条（由调用方决定是否自动连播）。 */
    suspend fun nextInQueue(): PlaybackQueueItem? {
        val item = _currentItem.value ?: return null
        return queue.nextAfter(item)
    }

    /** 当前视频的连播队列。 */
    suspend fun currentQueue(): List<PlaybackQueueItem> {
        val item = _currentItem.value ?: return emptyList()
        return queue.loadQueue(item.bvid, item.cid)
    }

    /** 转发 CDN 候选排序；探测与缓存写入由 :core:data / :core:player-media3 负责。 */
    fun orderCdnCandidates(
        candidates: List<CdnCandidate>,
        cached: List<CdnProbeRecord>,
        context: CdnSelectionContext,
    ): List<CdnCandidate> = cdnSelector.order(candidates, cached, context)

    private fun launchLoad(
        item: PlaybackQueueItem,
        startPositionMs: Long? = null,
        startPositionMsOverride: Long? = null,
    ) {
        loadJob?.cancel()
        supplementJob?.cancel()
        supplementJob = null
        _state.value = PlayerState.Preparing
        autoRetryUsed = false
        loadJob = scope.launch {
            val request = PlaybackRequest(item.bvid, item.cid, item.qn)
            val resolved = when (val result = resolver.resolve(request)) {
                is AppResult.Success -> result.value
                is AppResult.Failure -> {
                    _state.value = PlayerState.Error(result.error)
                    return@launch
                }
            }
            val unavailable = resolved.media as? PlayableMedia.Unavailable
            if (unavailable != null) {
                _state.value = PlayerState.Error(unavailable.error)
                return@launch
            }
            val requestedStart = startPositionMsOverride ?: startPositionMs
            val start = requestedStart
                ?: resumeCache[item.bvid to item.cid]
                ?: loadStoredProgress(item)
                ?: 0L
            val clampedStart = if (resolved.durationMs > 0L) {
                start.coerceIn(0L, resolved.durationMs)
            } else {
                start.coerceAtLeast(0L)
            }
            _currentItem.value = item
            _subtitles.value = resolved.subtitles
            _timelineMarks.value = resolved.timelineMarks
            activeMedia = resolved.media
            activeDurationMs = resolved.durationMs
            progressThrottle.reset()
            progressThrottle.markReported(clock(), clampedStart)
            engine.load(resolved.media, clampedStart, desiredPlayWhenReady)
            applyDesiredParameters()
            subscribeSupplements(request)
        }
    }

    /**
     * 首帧加载完成后订阅补充分片：playerV2 字幕/时间轴异步到达时更新，失败静默忽略。
     * 独立于 [loadJob]，不阻塞 [PlayerEngine.load] 也不影响引擎状态归约。
     */
    private fun subscribeSupplements(request: PlaybackRequest) {
        supplementJob?.cancel()
        supplementJob = null
        val supplements = try {
            resolver.supplements(request)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        } ?: return
        supplementJob = scope.launch {
            try {
                supplements.collect { supplement ->
                    if (supplement.subtitles.isNotEmpty()) {
                        _subtitles.value = supplement.subtitles
                    }
                    if (supplement.timelineMarks.isNotEmpty()) {
                        _timelineMarks.value = supplement.timelineMarks
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // 补充信息失败只影响字幕/时间轴，不影响播放。
            }
        }
    }

    private suspend fun loadStoredProgress(item: PlaybackQueueItem): Long? = try {
        history.loadProgress(item.bvid, item.cid)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }

    private fun applyDesiredParameters() {
        engine.setSpeed(speed)
        engine.setVolume(volume)
    }

    private fun onEngineState(engineState: PlayerState) {
        if (released) return
        when (engineState) {
            is PlayerState.Error -> handleEngineError(engineState)
            is PlayerState.Ready -> {
                desiredPlayWhenReady = engineState.playWhenReady
                _state.value = engineState
            }
            is PlayerState.Ended -> {
                _state.value = engineState
                flushProgress(force = true)
            }
            is PlayerState.Idle, is PlayerState.Released -> {
                if (loadJob?.isActive != true) {
                    _state.value = engineState
                }
            }
            is PlayerState.Preparing -> {
                _state.value = engineState
            }
        }
    }

    private fun handleEngineError(errorState: PlayerState.Error) {
        val action = PlaybackErrorClassifier.retryAction(errorState.error)
        val canAutoRetry = !autoRetryUsed && when (action) {
            PlaybackRetryAction.FallbackProgressive -> (activeMedia as? PlayableMedia.Dash)?.fallback != null
            PlaybackRetryAction.RetryResolve -> true
            PlaybackRetryAction.UserAction -> false
        }
        if (!canAutoRetry) {
            _state.value = errorState
            return
        }
        autoRetryUsed = true
        when (action) {
            PlaybackRetryAction.FallbackProgressive -> {
                val fallback = (activeMedia as? PlayableMedia.Dash)?.fallback ?: return
                val position = engine.currentPositionMs().coerceAtLeast(0L)
                activeMedia = fallback
                _state.value = PlayerState.Preparing
                engine.load(fallback, position, desiredPlayWhenReady)
                applyDesiredParameters()
            }
            PlaybackRetryAction.RetryResolve -> {
                val item = _currentItem.value
                if (item == null) {
                    _state.value = errorState
                    return
                }
                _state.value = PlayerState.Preparing
                launchLoad(item, startPositionMsOverride = engine.currentPositionMs().coerceAtLeast(0L))
                // launchLoad resets autoRetryUsed; keep the one-shot budget consumed for this erroneous load.
                autoRetryUsed = true
            }
            PlaybackRetryAction.UserAction -> Unit
        }
    }

    private fun onPositionChanged(position: Long) {
        if (released) return
        val item = _currentItem.value ?: return
        val now = clock()
        if (!progressThrottle.shouldReport(now, position)) return
        progressThrottle.markReported(now, position)
        submitProgress(item, position, currentDurationMs())
    }

    private fun flushProgress(force: Boolean) {
        val item = _currentItem.value ?: return
        val position = engine.currentPositionMs().coerceAtLeast(0L)
        val now = clock()
        if (!progressThrottle.shouldReport(now, position, force)) return
        progressThrottle.markReported(now, position)
        submitProgress(item, position, currentDurationMs())
    }

    private fun submitProgress(item: PlaybackQueueItem, positionMs: Long, durationMs: Long) {
        resumeCache[item.bvid to item.cid] = positionMs
        scope.launch {
            reportWithRetry(item, positionMs, durationMs)
        }
    }

    private suspend fun reportWithRetry(item: PlaybackQueueItem, positionMs: Long, durationMs: Long) {
        var attempt = 0
        while (true) {
            try {
                history.reportProgress(item.bvid, item.cid, positionMs, durationMs)
                return
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                if (attempt >= config.progressMaxRetries) return
                attempt++
                if (config.progressRetryDelayMs > 0L) {
                    delay(config.progressRetryDelayMs)
                }
            }
        }
    }

    private fun currentDurationMs(): Long =
        activeDurationMs.takeIf { it > 0L } ?: engine.durationMs
}
