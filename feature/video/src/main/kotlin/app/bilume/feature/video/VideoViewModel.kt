package app.bilume.feature.video

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import app.bilume.core.common.AppResult
import app.bilume.core.common.PagingState
import app.bilume.core.data.action.ActionState
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.data.timeline.TimelineSkipPolicy
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.DanmakuPreferences
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.offline.DownloadStatus
import app.bilume.core.offline.DownloadUiState
import app.bilume.core.offline.EnqueueOutcome
import app.bilume.core.offline.OfflineDownloadRequest
import app.bilume.core.player.AutoSkipPolicy
import app.bilume.core.player.AutoSkipState
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.model.Comment
import app.bilume.core.model.Reply
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoPage
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoSummary
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.navigation.VideoRoute
import app.bilume.core.player.DefaultCdnCandidateSelector
import app.bilume.core.player.PlaybackContentKeys
import app.bilume.core.player.PlaybackController
import app.bilume.core.player.PlaybackQueueItem
import app.bilume.core.player.PlaybackSessionControl
import app.bilume.core.player.PlaybackSessionMetadata
import app.bilume.core.player.PlaybackSessionRestoreDecision
import app.bilume.core.player.PlaybackSessionRestorePolicy
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import app.bilume.core.player.SubtitleController
import app.bilume.core.player.SubtitleState
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

private data class SelectionSnapshot(
    val quality: VideoQuality,
    val cid: Long,
    val page: Int,
)

/**
 * 视频详情与播放页 ViewModel。
 *
 * 播放控制委托给 core:player 的 [PlaybackController]；本类负责详情/分P、续播策略、
 * 清晰度/编码/倍速、字幕、弹幕分段与显示、时间轴跳过、评论与互动、自动连播与资源释放。
 */
class VideoViewModel(
    private val initialRoute: VideoRoute,
    private val deps: VideoDependencies,
    private val positionDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    initialActive: Boolean = true,
    private val watchLaterWriter: WatchLaterWriter? = null,
) : ViewModel() {

    /** 稍后再看写入端口；未显式注入时使用由 historyStore 接入的 LibraryRepository。 */
    private val effectiveWatchLaterWriter: WatchLaterWriter? by lazy {
        watchLaterWriter ?: (deps.historyStore as? LibraryRepository)?.let { repository ->
            WatchLaterWriter { item -> repository.addWatchLater(item) }
        }
    }

    private var engine: PlayerEngine = deps.playerFactory.create()
    val playerEngine: PlayerEngine get() = engine

    private fun createController(engine: PlayerEngine): PlaybackController = PlaybackController(
        engine = engine,
        resolver = deps.playbackResolver,
        history = deps.historyStore,
        queue = deps.queueSource,
        cdnSelector = DefaultCdnCandidateSelector(),
        scope = viewModelScope,
        clock = deps.clockMs,
        config = deps.controllerConfig,
    )

    private var controller: PlaybackController = createController(engine)

    private val subtitleController = SubtitleController()
    val subtitleState: StateFlow<SubtitleState> = subtitleController.state

    private val _uiState = MutableStateFlow(VideoUiState(bvid = initialRoute.bvid, isLoggedIn = deps.isLoggedIn.value))
    val uiState: StateFlow<VideoUiState> = _uiState.asStateFlow()

    private val _playerState = MutableStateFlow(controller.state.value)
    val playerState: StateFlow<PlayerState> = _playerState.asStateFlow()
    private val _positionMs = MutableStateFlow(controller.positionMs.value)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _danmakuPreferences = MutableStateFlow(DanmakuPreferences())
    val danmakuPreferences: StateFlow<DanmakuPreferences> = _danmakuPreferences.asStateFlow()

    private val _danmakuConfig = MutableStateFlow(DanmakuConfig())
    val danmakuConfig: StateFlow<DanmakuConfig> = _danmakuConfig.asStateFlow()

    private val _danmakuSegments = MutableStateFlow<Map<Int, List<Danmaku>>>(emptyMap())
    val danmakuSegments: StateFlow<Map<Int, List<Danmaku>>> = _danmakuSegments.asStateFlow()

    private val _currentDanmakuSegment = MutableStateFlow(0)
    val currentDanmakuSegment: StateFlow<Int> = _currentDanmakuSegment.asStateFlow()

    private val _skippableMark = MutableStateFlow<TimelineMark?>(null)
    val skippableMark: StateFlow<TimelineMark?> = _skippableMark.asStateFlow()

    private val commentController = CommentController(
        comments = deps.comments,
        scope = viewModelScope,
        oidProvider = { _uiState.value.detail?.aid ?: 0L },
        type = 1,
        isLoggedIn = { deps.isLoggedIn.value },
        onMessage = ::emitMessage,
        onRequireLogin = ::emitLoginRequest,
    )
    val commentSheet: StateFlow<CommentSheetUiState> = commentController.state

    private val _selectedVideoTab = MutableStateFlow(
        savedStateHandle.get<Int>(KEY_SELECTED_VIDEO_TAB)?.coerceIn(0, VIDEO_CONTENT_TAB_COUNT - 1)
            ?: initialRoute.initialTab.coerceIn(0, VIDEO_CONTENT_TAB_COUNT - 1),
    )
    val selectedVideoTab: StateFlow<Int> = _selectedVideoTab.asStateFlow()

    private val _events = Channel<VideoEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val _emptyDownloadState = MutableStateFlow(DownloadUiState())
    val downloadState: StateFlow<DownloadUiState> =
        deps.offlineDownloads?.state ?: _emptyDownloadState

    private val resumePolicy = ResumePolicy()
    private var preferences = AppPreferences()
    private var userSelectedQuality = false
    private var speedInitialized = false
    private var pendingSelection: SelectionSnapshot? = null

    private var detailJob: Job? = null
    private var relatedJob: Job? = null
    private var relatedRequestId = 0L
    private var marksJob: Job? = null
    private var danmakuCacheJob: Job? = null

    // 当前播放运行时；离开页面时整体释放，回到页面时重建并恢复进度但不自动出声。
    private var runtimeActive = initialActive
    private var runtimeVersion = 0L
    private var playerStateJob: Job? = null
    private var subtitleJob: Job? = null
    private var positionCollectorJob: Job? = null
    private var desiredItem: PlaybackQueueItem? = null
    private var resumeItem: PlaybackQueueItem? = null
    private var resumePositionMs = 0L
    private var requestedStartPositionMs = 0L
    private var danmakuCid = 0L
    private var lastDanmakuDurationMs = 0L

    private var serverSegments: Map<Int, List<Danmaku>> = emptyMap()
    private var immediateMarks: List<TimelineMark> = emptyList()
    private var storedMarks: List<TimelineMark> = emptyList()
    private var autoSkipState = AutoSkipState()
    private var endedHandled = false
    private val positionLock = Any()
    private val positionEpochCounter = AtomicLong(0L)
    @Volatile
    private var activePositionEpoch: Long = 0L
    private val positionSamples = MutableSharedFlow<PositionSample>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private var lastPrefetchCid: Long = 0L
    private var lastPrefetchSegment: Int = -1
    private var lastPrefetchNear: Boolean = false
    @Volatile
    private var markIndex: TimelineMarkIndex = TimelineMarkIndex.Empty
    @Volatile
    private var enabledSkipKinds: Set<TimelineMarkKind> = emptySet()
    private val attemptedSubtitleLans = HashSet<String>()
    private val inFlightActions = HashSet<String>()

    init {
        observePreferences()
        observeLogin()
        if (runtimeActive) {
            attachRuntimeCollectors()
        } else {
            controller.release()
            _playerState.value = PlayerState.Released
        }
        observeSubtitles()
        observePosition()
        viewModelScope.launch {
            preferences = try {
                deps.settings.current()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                AppPreferences()
            }
            applyPreferences(preferences)
            loadDetail(initialRoute.bvid, initialRoute.cid, initialRoute.page, force = false)
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            deps.settings.preferences.collect { prefs ->
                applyPreferences(prefs)
            }
        }
    }

    private fun applyPreferences(prefs: AppPreferences) {
        preferences = prefs
        val applyStoredSpeed = !speedInitialized
        speedInitialized = true
        _danmakuPreferences.value = prefs.danmaku
        _danmakuConfig.value = prefs.danmaku.toDanmakuConfig()
        _uiState.update { state ->
            state.copy(
                isLoggedIn = deps.isLoggedIn.value,
                selectedQuality = if (!userSelectedQuality) prefs.playback.defaultQuality else state.selectedQuality,
                codecPreference = prefs.playback.codecPreference,
                autoplay = prefs.playback.autoplay,
                autoNext = prefs.playback.autoNext,
                gesturesEnabled = prefs.playback.gesturesEnabled,
                pipAutoEnter = prefs.playback.pipAutoEnter,
                speed = if (applyStoredSpeed && prefs.playback.rememberSpeed) {
                    prefs.playback.lastSpeed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)
                } else {
                    state.speed
                },
                danmakuEnabled = prefs.danmaku.enabled,
                marksEnabled = prefs.timeline.marksEnabled,
                autoSkipCategories = prefs.timeline.autoSkipCategories,
                subtitleFontScale = prefs.subtitles.fontScale,
                subtitleBackgroundOpacity = prefs.subtitles.backgroundOpacity,
                subtitleAtTop = prefs.subtitles.position == app.bilume.core.datastore.SubtitlePosition.Top,
            )
        }
        applySubtitlePreferences()
        publishMarks()
    }

    private fun observeLogin() {
        viewModelScope.launch {
            deps.isLoggedIn.collect { loggedIn ->
                _uiState.update { it.copy(isLoggedIn = loggedIn) }
                val state = controller.state.value
                if (loggedIn && state is PlayerState.Error && state.error.isLoginRelated()) {
                    retry()
                }
            }
        }
    }

    private fun attachRuntimeCollectors() {
        playerStateJob?.cancel()
        subtitleJob?.cancel()
        positionCollectorJob?.cancel()
        val version = ++runtimeVersion
        val activeController = controller
        playerStateJob = viewModelScope.launch {
            activeController.state.collect { state ->
                if (version != runtimeVersion || !runtimeActive || controller !== activeController) {
                    return@collect
                }
                _playerState.value = state
                handlePlayerState(state)
            }
        }
        subtitleJob = viewModelScope.launch {
            activeController.subtitles.collect { tracks ->
                if (version != runtimeVersion || !runtimeActive || controller !== activeController) {
                    return@collect
                }
                subtitleController.setTracks(tracks)
                applySubtitlePreferences()
            }
        }
        positionCollectorJob = viewModelScope.launch {
            activeController.positionMs.collect { position ->
                if (version != runtimeVersion || !runtimeActive || controller !== activeController) {
                    return@collect
                }
                _positionMs.value = position
                val epoch = activePositionEpoch
                if (epoch != 0L) {
                    // 在位置发射的主线程上绑定会话版本，旧会话的位置事件不会拿到新版本号。
                    positionSamples.tryEmit(PositionSample(epoch, position))
                }
            }
        }
    }

    private fun markFirstFrameReady(playerState: PlayerState) {
        val ui = _uiState.value
        val item = controller.currentItem.value
        if (!shouldMarkFirstFrameReady(
                state = playerState,
                playerItem = item,
                targetCid = ui.selectedCid,
                targetQn = ui.selectedQuality.qn,
                playbackToken = ui.playbackToken,
                firstFrameReadyToken = ui.firstFrameReadyToken,
            )
        ) {
            return
        }
        _uiState.update { state ->
            if (state.playbackToken == ui.playbackToken) {
                state.copy(firstFrameReadyToken = ui.playbackToken)
            } else {
                state
            }
        }
    }

    private fun handlePlayerState(state: PlayerState) {
        markFirstFrameReady(state)
        when (state) {
            is PlayerState.Ready -> pendingSelection = null
            is PlayerState.Error -> rollbackSelectionOnFailure()
            is PlayerState.Ended -> maybeAutoNext()
            else -> Unit
        }
    }

    private fun observeSubtitles() {
        viewModelScope.launch {
            subtitleController.state.collect { state ->
                _uiState.update {
                    it.copy(
                        subtitlesEnabled = state.enabled,
                        subtitleTracks = state.tracks,
                        selectedSubtitleLan = state.selectedTrack?.lan,
                    )
                }
                val track = state.selectedTrack
                if (state.enabled && track != null && state.cues.isEmpty() && attemptedSubtitleLans.add(track.lan)) {
                    viewModelScope.launch {
                        when (val result = deps.subtitleLoader.load(track.url)) {
                            is AppResult.Success -> subtitleController.setCues(track.lan, result.value)
                            is AppResult.Failure -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun applySubtitlePreferences() {
        val state = subtitleController.state.value
        if (state.tracks.isEmpty()) {
            subtitleController.setEnabled(false)
            return
        }
        val subtitlePrefs = preferences.subtitles
        if (!subtitlePrefs.enabled) {
            subtitleController.setEnabled(false)
            return
        }
        val preferred = subtitlePrefs.preferredLanguage
        if (preferred != null && state.tracks.any { it.lan == preferred }) {
            subtitleController.selectLanguage(preferred)
        } else {
            subtitleController.setEnabled(true)
        }
    }

    private fun observePosition() {
        viewModelScope.launch {
            positionSamples
                .mapNotNull { sample -> reducePosition(sample) }
                .flowOn(positionDispatcher)
                .collect { update -> applyPositionUpdate(update) }
        }
    }

    private fun invalidatePositionSession() {
        activePositionEpoch = 0L
    }

    private fun activatePositionSession(): Long {
        val epoch = positionEpochCounter.incrementAndGet()
        activePositionEpoch = epoch
        return epoch
    }

    /** 在位置调度器上执行；只有可见状态变化时才返回事件并切回主线程写入。 */
    private fun reducePosition(sample: PositionSample): PositionUpdate? {
        val epoch = sample.epoch
        if (epoch == 0L || epoch != activePositionEpoch) return null
        val state = _uiState.value
        val cid = state.selectedCid
        if (cid <= 0L) return null
        // 解析/加载新条目期间 currentItem 仍是旧条目，直接丢弃旧位置快照。
        if (controller.currentItem.value?.cid != cid) return null
        val safePosition = sample.positionMs.coerceAtLeast(0L)
        val segmentIndex = DanmakuProtocolConfig.segmentIndexAt(safePosition)
        val segmentChanged = _currentDanmakuSegment.value != segmentIndex

        val speed = if (state.temporarySpeed) TEMPORARY_SPEED else state.speed
        val near = isNearPrefetchBoundary(safePosition, segmentIndex, speed)
        var prefetch: PrefetchRequest? = null
        synchronized(positionLock) {
            if (lastPrefetchCid != cid || lastPrefetchSegment != segmentIndex || lastPrefetchNear != near) {
                lastPrefetchCid = cid
                lastPrefetchSegment = segmentIndex
                lastPrefetchNear = near
                val duration = controller.state.value.durationOrZero(engine.durationMs)
                prefetch = PrefetchRequest(cid, safePosition, duration, speed)
            }
        }

        val marksActive = state.marksEnabled && state.timelineMarks.isNotEmpty()
        var skippableChanged = false
        var skippableMark: TimelineMark? = null
        var autoSkipPosition = NO_POSITION
        if (marksActive) {
            val index = markIndex
            val currentSkippable = _skippableMark.value
            val eligible = index.eligibleMarkAt(safePosition)
            if (currentSkippable != eligible) {
                skippableChanged = true
                skippableMark = eligible
            }
            val kinds = enabledSkipKinds
            if (kinds.isNotEmpty() && controller.state.value is PlayerState.Ready) {
                val shouldSkip = synchronized(positionLock) {
                    autoSkipCandidateAt(
                        index = index,
                        positionMs = safePosition,
                        enabledKinds = kinds,
                        state = autoSkipState,
                        nowMs = deps.clockMs(),
                    ) != null
                }
                if (shouldSkip) autoSkipPosition = safePosition
            }
        } else if (_skippableMark.value != null) {
            skippableChanged = true
            skippableMark = null
        }

        if (!segmentChanged && prefetch == null && !skippableChanged && autoSkipPosition == NO_POSITION) return null
        return PositionUpdate(
            epoch = epoch,
            cid = cid,
            segmentIndex = if (segmentChanged) segmentIndex else NO_SEGMENT,
            prefetch = prefetch,
            skippableChanged = skippableChanged,
            skippableMark = skippableMark,
            autoSkipPosition = autoSkipPosition,
        )
    }

    /** 在主线程应用位置处理结果，只写入实际变化的 state。 */
    private fun applyPositionUpdate(update: PositionUpdate) {
        if (update.epoch == 0L || update.epoch != activePositionEpoch) return
        if (_uiState.value.selectedCid != update.cid) return
        if (controller.currentItem.value?.cid != update.cid) return
        if (update.segmentIndex != NO_SEGMENT && _currentDanmakuSegment.value != update.segmentIndex) {
            _currentDanmakuSegment.value = update.segmentIndex
        }
        if (update.skippableChanged) {
            _skippableMark.value = update.skippableMark
        }
        update.prefetch?.let { request ->
            viewModelScope.launch {
                if (update.epoch != activePositionEpoch) return@launch
                if (_uiState.value.selectedCid != request.cid) return@launch
                deps.danmaku.prefetch(request.cid, request.positionMs, request.durationMs, request.speed)
            }
        }
        if (update.autoSkipPosition != NO_POSITION &&
            update.epoch == activePositionEpoch &&
            _uiState.value.marksEnabled &&
            _uiState.value.timelineMarks.isNotEmpty()
        ) {
            val decision = synchronized(positionLock) {
                val result = decideAutoSkipAt(
                    index = markIndex,
                    positionMs = update.autoSkipPosition,
                    enabledKinds = enabledSkipKinds,
                    state = autoSkipState,
                    nowMs = deps.clockMs(),
                )
                if (result != null) autoSkipState = result.nextState
                result
            }
            if (decision != null && update.epoch == activePositionEpoch && _uiState.value.selectedCid == update.cid) {
                controller.seekTo(decision.targetPositionMs)
                emitMessage("已跳过：${decision.mark.label}")
            }
        }
    }

    private fun loadDetail(bvid: String, cid: Long?, page: Int, force: Boolean) {
        if (bvid.isBlank()) return
        detailJob?.cancel()
        cancelRelatedJob()
        val switchingVideo = _uiState.value.bvid != bvid
        if (switchingVideo) {
            if (runtimeActive) engine.pause()
            resetPerItemState()
        }
        if (switchingVideo || _uiState.value.detail == null) {
            markIndex = TimelineMarkIndex.Empty
        }
        _uiState.update { state ->
            if (switchingVideo || state.detail == null) {
                state.copy(
                    bvid = bvid,
                    detail = null,
                    detailLoading = true,
                    detailError = null,
                    related = emptyList(),
                    relatedLoading = false,
                    relatedError = null,
                    selectedCid = 0L,
                    selectedPage = page,
                    playbackToken = state.playbackToken + 1,
                    watchLaterAdded = false,
                    timelineMarks = emptyList(),
                )
            } else {
                state.copy(detailLoading = true, detailError = null, relatedLoading = false)
            }
        }
        detailJob = viewModelScope.launch {
            when (val result = deps.detailSource.detail(bvid, force)) {
                is AppResult.Success -> {
                    val detail = result.value
                    val targetBvid = detail.bvid.ifBlank { bvid }
                    val selectedPage = resolvePage(detail, cid, page)
                    _uiState.update { state ->
                        val sameVideo = state.bvid == targetBvid && state.detail != null
                        val detailRelated = uniqueRelated(detail.related, targetBvid)
                        state.copy(
                            bvid = targetBvid,
                            detail = detail,
                            detailLoading = false,
                            detailError = null,
                            related = detailRelated.ifEmpty { if (sameVideo) state.related else emptyList() },
                            relatedLoading = true,
                            relatedError = null,
                            selectedCid = selectedPage.cid,
                            selectedPage = selectedPage.page,
                            playbackToken = state.playbackToken + 1,
                            actionState = videoDefaults(detail),
                            upActionState = ActionState(),
                        )
                    }
                    refreshActionStates()
                    preloadComments(detail.aid)
                    deps.registerVideo?.invoke(
                        targetBvid,
                        detail.aid,
                        detail.title,
                        detail.coverUrl,
                        detail.up.name,
                    )
                    observeMarksFor(targetBvid)
                    startPlayback(detail, selectedPage)
                    loadRelatedAsync(targetBvid)
                }
                is AppResult.Failure -> {
                    val offline = resolveOfflineDetail(bvid, cid, page)
                    if (offline != null) {
                        val (detail, selectedPage) = offline
                        _uiState.update { state ->
                            state.copy(
                                bvid = detail.bvid,
                                detail = detail,
                                detailLoading = false,
                                detailError = null,
                                related = emptyList(),
                                relatedLoading = false,
                                relatedError = null,
                                selectedCid = selectedPage.cid,
                                selectedPage = selectedPage.page,
                                playbackToken = state.playbackToken + 1,
                                actionState = videoDefaults(detail),
                                upActionState = ActionState(),
                            )
                        }
                        preloadComments(detail.aid)
                        startPlayback(detail, selectedPage)
                    } else {
                        _uiState.update { state ->
                            state.copy(
                                detailLoading = false,
                                detailError = result.error.toUiMessage(),
                                relatedLoading = false,
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * 详情渲染与播放启动后再独立拉取相关推荐；失败保留已有列表并记录可重试错误。
     * 切换视频或重新加载时取消旧任务，返回后校验请求代际、bvid 与详情状态。
     */
    private fun loadRelatedAsync(bvid: String) {
        if (bvid.isBlank()) return
        cancelRelatedJob()
        val requestId = relatedRequestId
        _uiState.update { state ->
            if (state.bvid == bvid && state.detail != null) {
                state.copy(relatedLoading = true, relatedError = null)
            } else {
                state
            }
        }
        relatedJob = viewModelScope.launch {
            when (val result = deps.detailSource.related(bvid, forceRefresh = false)) {
                is AppResult.Success -> _uiState.update { state ->
                    if (requestId == relatedRequestId && state.bvid == bvid && state.detail != null) {
                        state.copy(
                            related = uniqueRelated(result.value, bvid),
                            relatedLoading = false,
                            relatedError = null,
                        )
                    } else {
                        state
                    }
                }
                is AppResult.Failure -> _uiState.update { state ->
                    if (requestId == relatedRequestId && state.bvid == bvid && state.detail != null) {
                        state.copy(
                            relatedLoading = false,
                            relatedError = result.error.toUiMessage(),
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun cancelRelatedJob() {
        relatedRequestId += 1
        relatedJob?.cancel()
        relatedJob = null
    }

    /**
     * 详情就绪后立即预取评论第一页（docs/technical-design.md §5.4）。
     *
     * 与播放源解析并行，失败只停留在评论域，不阻塞播放；切换视频时由 CommentController
     * 按 oid 去重/重建，重复切到评论页签不会再次请求。
     */
    private fun preloadComments(aid: Long) {
        if (aid <= 0L) return
        try {
            commentController.ensureLoaded()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 评论预取失败不影响详情与播放。
        }
    }

    /** 断网时用已完成离线下载的本地元数据构造最小详情并直接播放，不依赖在线详情接口。 */
    private suspend fun resolveOfflineDetail(
        bvid: String,
        cid: Long?,
        page: Int,
    ): Pair<VideoDetail, VideoPage>? {
        val downloads = deps.offlineDownloads ?: return null
        // 离线仓库懒初始化：限量等待一次 refresh 触发索引加载，后端卡住时仍回落到详情错误。
        try {
            withTimeoutOrNull(OFFLINE_REFRESH_TIMEOUT_MS) { downloads.refresh() }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 初始化失败时保留空状态，由上层继续展示原详情错误。
        }
        val completed = downloads.state.value.records.filter {
            it.bvid == bvid && it.status == DownloadStatus.Completed
        }
        if (completed.isEmpty()) return null
        val record = if (cid != null && cid > 0L) {
            completed.firstOrNull { it.cid == cid } ?: completed.firstOrNull()
        } else {
            completed.firstOrNull()
        } ?: return null
        val entry = try {
            downloads.findCompleted(bvid, record.cid, record.qn)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        } ?: return null
        val durationSec = (record.durationMs.takeIf { it > 0L } ?: entry.durationMs) / 1000L
        val videoPage = VideoPage(
            cid = record.cid,
            page = record.page.coerceAtLeast(1),
            title = record.pageTitle.ifBlank { record.title },
            durationSec = durationSec,
        )
        val detail = VideoDetail(
            bvid = bvid,
            cid = record.cid,
            title = record.title,
            coverUrl = record.coverUrl,
            durationSec = durationSec,
            up = UserSummary(name = record.upName),
            pages = listOf(videoPage),
        )
        return detail to videoPage
    }

    private fun resolvePage(detail: VideoDetail, cid: Long?, page: Int): VideoPage {
        val fallback = VideoPage(
            cid = detail.cid,
            page = page.coerceAtLeast(1),
            title = detail.title,
            durationSec = detail.durationSec,
        )
        if (cid != null && cid > 0L) {
            detail.pages.firstOrNull { it.cid == cid }?.let { return it }
            if (detail.cid == cid) return fallback.copy(page = page.coerceAtLeast(1))
            detail.pages.firstOrNull { it.page == page }?.let { return it }
            return detail.pages.firstOrNull() ?: fallback
        }
        return detail.pages.firstOrNull { it.page == page }
            ?: detail.pages.firstOrNull()
            ?: fallback
    }

    private fun currentPage(detail: VideoDetail, state: VideoUiState): VideoPage? {
        detail.pages.firstOrNull { it.cid == state.selectedCid }?.let { return it }
        if (state.selectedCid > 0L) {
            return VideoPage(
                cid = state.selectedCid,
                page = state.selectedPage,
                title = detail.title,
                durationSec = detail.durationSec,
            )
        }
        return detail.pages.firstOrNull { it.page == state.selectedPage }
            ?: detail.pages.firstOrNull()
            ?: if (detail.cid > 0L) {
                VideoPage(cid = detail.cid, page = 1, title = detail.title, durationSec = detail.durationSec)
            } else {
                null
            }
    }

    private fun pageTitle(detail: VideoDetail, page: VideoPage): String =
        if (detail.pages.size > 1) "${detail.title} P${page.page}" else detail.title

    private suspend fun startPlayback(detail: VideoDetail, page: VideoPage) {
        val cid = page.cid
        if (cid <= 0L) return
        resetPerItemState()
        val item = PlaybackQueueItem(
            bvid = detail.bvid,
            cid = cid,
            qn = _uiState.value.selectedQuality.qn,
            title = pageTitle(detail, page),
        )
        val stored = try {
            deps.historyStore.loadProgress(detail.bvid, cid)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
        val durationMs = (page.durationSec.takeIf { it > 0L } ?: detail.durationSec) * 1000L
        val startPosition = resumePolicy.resumePosition(stored, durationMs)
        lastDanmakuDurationMs = durationMs
        if (!runtimeActive) {
            desiredItem = item
            resumeItem = item
            resumePositionMs = startPosition
            requestedStartPositionMs = startPosition
            return
        }
        val metadata = playbackMetadata(detail, page)
        val sessionControl = engine as? PlaybackSessionControl
        if (sessionControl != null) {
            sessionControl.updateSessionMetadata(metadata)
            if (PlaybackSessionRestorePolicy.decide(
                    sessionControl.sessionSnapshot.value,
                    metadata.contentKey,
                ) == PlaybackSessionRestoreDecision.AdoptExisting
            ) {
                sessionControl.adoptSession()
                val position = engine.currentPositionMs().coerceAtLeast(0L)
                desiredItem = item
                requestedStartPositionMs = position
                lastDanmakuDurationMs = durationMs
                controller.adoptExisting(item)
                _uiState.update { it.copy(playbackToken = it.playbackToken + 1) }
                markFirstFrameReady(controller.state.value)
                startDanmakuForCid(cid, durationMs, startPositionMs = position)
                return
            }
        }
        loadItem(item, playWhenReady = _uiState.value.autoplay, startPositionMs = startPosition)
        startDanmakuForCid(cid, durationMs)
    }

    private fun playbackMetadata(detail: VideoDetail, page: VideoPage): PlaybackSessionMetadata {
        val subtitleParts = buildList {
            if (detail.up.name.isNotBlank()) add(detail.up.name)
            if (detail.pages.size > 1) {
                val pageTitlePart = page.title.takeIf { it.isNotBlank() && it != detail.title }
                add(if (pageTitlePart != null) "P${page.page} $pageTitlePart" else "P${page.page}")
            }
        }
        return PlaybackSessionMetadata(
            contentKey = PlaybackContentKeys.video(detail.bvid.ifBlank { _uiState.value.bvid }, page.cid),
            title = detail.title.ifBlank { page.title },
            subtitle = subtitleParts.joinToString(" · "),
            artworkUri = detail.coverUrl.takeIf { it.isNotBlank() },
        )
    }

    private fun syncCurrentSessionMetadata(item: PlaybackQueueItem) {
        val detail = _uiState.value.detail ?: return
        val page = detail.pages.firstOrNull { it.cid == item.cid }
            ?: currentPage(detail, _uiState.value)
            ?: return
        (engine as? PlaybackSessionControl)?.updateSessionMetadata(playbackMetadata(detail, page))
    }

    private fun loadItem(item: PlaybackQueueItem, playWhenReady: Boolean, startPositionMs: Long) {
        if (!runtimeActive) return
        _uiState.update { it.copy(playbackToken = it.playbackToken + 1) }
        endedHandled = false
        desiredItem = item
        requestedStartPositionMs = startPositionMs.coerceAtLeast(0L)
        syncCurrentSessionMetadata(item)
        synchronized(positionLock) { autoSkipState = AutoSkipState() }
        val previous = controller.currentItem.value
        if (previous != null && previous.bvid == item.bvid && previous.cid == item.cid) {
            controller.pause()
        } else {
            engine.pause()
        }
        // 每次加载都建立新的位置会话版本，之前排队的旧位置事件在新版本下直接失效。
        activatePositionSession()
        val version = runtimeVersion
        // pause() 会同步发出 playWhenReady=false 的引擎状态；先让控制器消费该状态再发起新加载，
        // 避免旧状态覆盖本次的 playWhenReady。
        viewModelScope.launch {
            if (!runtimeActive || version != runtimeVersion) return@launch
            val activeController = controller
            activeController.load(item, playWhenReady = playWhenReady, startPositionMs = startPositionMs)
            if (!runtimeActive || version != runtimeVersion || controller !== activeController) return@launch
            activeController.setSpeed(effectiveSpeed())
        }
    }

    private fun reloadCurrentPreservingPosition() {
        if (!runtimeActive) return
        invalidatePositionSession()
        val state = _uiState.value
        val detail = state.detail ?: return
        val page = currentPage(detail, state) ?: return
        val playWhenReady = when (val current = controller.state.value) {
            is PlayerState.Ready -> current.playWhenReady
            else -> state.autoplay
        }
        val start = engine.currentPositionMs().coerceAtLeast(0L)
        val item = PlaybackQueueItem(
            bvid = detail.bvid,
            cid = page.cid,
            qn = state.selectedQuality.qn,
            title = pageTitle(detail, page),
        )
        loadItem(item, playWhenReady = playWhenReady, startPositionMs = start)
    }

    private fun resetPerItemState() {
        danmakuCacheJob?.cancel()
        danmakuCacheJob = null
        serverSegments = emptyMap()
        _danmakuSegments.value = emptyMap()
        _currentDanmakuSegment.value = 0
        _skippableMark.value = null
        danmakuCid = 0L
        lastDanmakuDurationMs = 0L
        desiredItem = null
        resumeItem = null
        resumePositionMs = 0L
        requestedStartPositionMs = 0L
        invalidatePositionSession()
        synchronized(positionLock) {
            autoSkipState = AutoSkipState()
            lastPrefetchCid = 0L
            lastPrefetchSegment = -1
            lastPrefetchNear = false
        }
        endedHandled = false
        attemptedSubtitleLans.clear()
        subtitleController.setTracks(emptyList())
    }

    private fun startDanmakuForCid(cid: Long, durationMs: Long, startPositionMs: Long? = null) {
        danmakuCacheJob?.cancel()
        danmakuCid = cid
        lastDanmakuDurationMs = durationMs
        val position = startPositionMs?.coerceAtLeast(0L)
            ?: engine.currentPositionMs().coerceAtLeast(0L)
        _currentDanmakuSegment.value = DanmakuProtocolConfig.segmentIndexAt(position)
        danmakuCacheJob = viewModelScope.launch {
            deps.danmaku.cachedFlow(cid).collect { cached ->
                serverSegments = cached
                recomputeDanmakuSegments()
            }
        }
        viewModelScope.launch {
            deps.danmaku.prefetch(cid, position, durationMs, effectiveSpeed())
        }
    }

    private fun recomputeDanmakuSegments() {
        if (!runtimeActive) return
        _danmakuSegments.value = serverSegments
    }

    private fun observeMarksFor(bvid: String) {
        marksJob?.cancel()
        marksJob = viewModelScope.launch {
            val stored = deps.timelineMarks?.observeMarks(bvid) ?: flowOf(emptyList())
            combine(controller.timelineMarks, stored) { immediate, saved -> immediate to saved }
                .collect { (immediate, saved) ->
                    immediateMarks = immediate
                    storedMarks = saved
                    publishMarks()
                }
        }
    }

    private fun publishMarks() {
        val enabled = preferences.timeline.marksEnabled
        val marks = if (enabled) mergeTimelineMarks(immediateMarks, storedMarks) else emptyList()
        markIndex = TimelineMarkIndex.of(marks)
        enabledSkipKinds = TimelineSkipPolicy.enabledKinds(preferences.timeline.autoSkipCategories)
        _uiState.update {
            it.copy(
                timelineMarks = marks,
                marksEnabled = enabled,
                autoSkipCategories = preferences.timeline.autoSkipCategories,
            )
        }
        if (marks.isEmpty()) _skippableMark.value = null
    }

    private fun videoDefaults(detail: VideoDetail): ActionState = ActionState(
        likeCount = detail.stat.likeCount.toInt(),
        coinCount = detail.stat.coinCount.toInt(),
        favoriteCount = detail.stat.favoriteCount.toInt(),
        forwardCount = detail.stat.shareCount.toInt(),
    )

    private fun refreshActionStates() {
        val state = _uiState.value
        val detail = state.detail ?: return
        val defaults = videoDefaults(detail)
        val upDefaults = ActionState()
        _uiState.update {
            it.copy(
                actionState = deps.actions.videoState(detail.bvid, defaults),
                upActionState = deps.actions.userState(detail.up.mid, upDefaults),
            )
        }
    }

    private fun effectiveSpeed(): Float = if (_uiState.value.temporarySpeed) TEMPORARY_SPEED else _uiState.value.speed

    private fun emitMessage(text: String) {
        _events.trySend(VideoEvent.Message(text))
    }

    private fun emitLoginRequest() {
        _events.trySend(VideoEvent.RequestLogin)
    }

    // ---- 播放控制 ----

    fun togglePlayPause() {
        if (!runtimeActive) return
        when (val state = controller.state.value) {
            is PlayerState.Ended -> replay()
            is PlayerState.Ready -> if (state.isPlaying) controller.pause() else controller.play()
            is PlayerState.Error -> controller.retry()
            else -> controller.play()
        }
    }

    fun play() {
        if (runtimeActive) controller.play()
    }

    fun pause() {
        if (runtimeActive) controller.pause()
    }

    fun seekTo(positionMs: Long) {
        if (!runtimeActive) return
        val state = controller.state.value
        val item = controller.currentItem.value
        if (state is PlayerState.Ended && item != null) {
            loadItem(item, playWhenReady = true, startPositionMs = positionMs.coerceAtLeast(0L))
        } else {
            controller.seekTo(positionMs)
        }
    }

    fun replay() {
        if (!runtimeActive) return
        val item = controller.currentItem.value ?: return
        loadItem(item, playWhenReady = true, startPositionMs = 0L)
    }

    fun retry() {
        val state = _uiState.value
        if (state.detail == null && state.detailError != null) {
            loadDetail(state.bvid, state.selectedCid.takeIf { it > 0L }, state.selectedPage, force = true)
        } else if (!runtimeActive) {
            // 离屏期间保持可恢复状态，回到页面时由 onEnter 处理。
            return
        } else if (controller.currentItem.value == null) {
            // 首次解析失败（如 -101/-111 需要登录）时控制器尚未持有条目，重新走一次加载流程。
            reloadCurrentPreservingPosition()
        } else {
            controller.retry()
        }
    }

    fun retryDetail() {
        val state = _uiState.value
        loadDetail(state.bvid, state.selectedCid.takeIf { it > 0L }, state.selectedPage, force = true)
    }

    /**
     * 只刷新当前视频的相关推荐，不重启播放、不清空弹幕与续播进度。
     * 刷新期间保留已有列表并忽略重复调用；失败记录可重试错误并通过一次性事件提示。
     */
    fun refreshRelated() {
        val current = _uiState.value
        val bvid = current.bvid
        if (bvid.isBlank() || current.detail == null || current.relatedLoading) return
        cancelRelatedJob()
        val requestId = relatedRequestId
        _uiState.update { state ->
            state.copy(relatedLoading = true, relatedError = null)
        }
        relatedJob = viewModelScope.launch {
            when (val result = deps.detailSource.related(bvid, forceRefresh = true)) {
                is AppResult.Success -> {
                    _uiState.update { state ->
                        if (requestId == relatedRequestId && state.bvid == bvid && state.detail != null) {
                            state.copy(
                                related = uniqueRelated(result.value, bvid),
                                relatedLoading = false,
                                relatedError = null,
                            )
                        } else {
                            state
                        }
                    }
                }
                is AppResult.Failure -> {
                    val message = result.error.toUiMessage()
                    _uiState.update { state ->
                        if (requestId == relatedRequestId && state.bvid == bvid) {
                            state.copy(relatedLoading = false, relatedError = message)
                        } else {
                            state
                        }
                    }
                    val updated = _uiState.value
                    if (requestId == relatedRequestId &&
                        updated.bvid == bvid &&
                        updated.relatedError == message
                    ) {
                        emitMessage("刷新失败：${message.title}")
                    }
                }
            }
        }
    }

    fun setSpeed(speed: Float) {
        val safe = quantizePlaybackSpeed(speed)
        speedInitialized = true
        _uiState.update { it.copy(speed = safe) }
        if (!_uiState.value.temporarySpeed) {
            if (runtimeActive) controller.setSpeed(safe)
            if (preferences.playback.rememberSpeed) {
                viewModelScope.launch {
                    deps.settings.updatePlayback { it.copy(lastSpeed = safe) }
                }
            }
        }
    }

    fun beginTemporarySpeed() {
        if (_uiState.value.temporarySpeed) return
        _uiState.update { it.copy(temporarySpeed = true) }
        if (runtimeActive) controller.setSpeed(TEMPORARY_SPEED)
    }

    fun endTemporarySpeed() {
        if (!_uiState.value.temporarySpeed) return
        _uiState.update { it.copy(temporarySpeed = false) }
        if (runtimeActive) controller.setSpeed(_uiState.value.speed)
    }

    fun selectQuality(quality: VideoQuality) {
        val option = qualityOptions.firstOrNull { it.quality == quality } ?: return
        if (option.requiresLogin && !deps.isLoggedIn.value) {
            emitLoginRequest()
            return
        }
        if (_uiState.value.selectedQuality == quality && controller.currentItem.value != null) return
        userSelectedQuality = true
        if (pendingSelection == null) {
            val state = _uiState.value
            pendingSelection = SelectionSnapshot(state.selectedQuality, state.selectedCid, state.selectedPage)
        }
        _uiState.update { it.copy(selectedQuality = quality) }
        reloadCurrentPreservingPosition()
    }

    fun setCodecPreference(codec: CodecPreference) {
        if (_uiState.value.codecPreference == codec) return
        _uiState.update { it.copy(codecPreference = codec) }
        viewModelScope.launch {
            deps.settings.updatePlayback { it.copy(codecPreference = codec) }
            reloadCurrentPreservingPosition()
        }
    }

    /** 刷新离线下载列表；每次打开下载面板时调用。 */
    fun refreshDownloads() {
        val downloads = deps.offlineDownloads ?: return
        viewModelScope.launch {
            try {
                downloads.refresh()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // 刷新失败保留现有列表。
            }
        }
    }

    /** 把当前视频的指定分 P 与清晰度加入离线下载队列。 */
    fun downloadPage(page: VideoPage, quality: VideoQuality) {
        val downloads = deps.offlineDownloads
        if (downloads == null) {
            emitMessage("当前环境不支持离线下载")
            return
        }
        val option = qualityOptions.firstOrNull { it.quality == quality } ?: return
        if (option.requiresLogin && !deps.isLoggedIn.value) {
            emitLoginRequest()
            return
        }
        val detail = _uiState.value.detail
        if (detail == null) {
            emitMessage("视频信息尚未加载")
            return
        }
        val durationSec = page.durationSec.takeIf { it > 0L } ?: detail.durationSec
        val request = OfflineDownloadRequest(
            bvid = detail.bvid,
            cid = page.cid,
            qn = quality.qn,
            title = detail.title,
            coverUrl = detail.coverUrl,
            upName = detail.up.name,
            page = page.page,
            pageTitle = page.title,
            durationMs = durationSec * 1000L,
        )
        viewModelScope.launch {
            try {
                val message = when (val outcome = downloads.enqueue(request)) {
                    EnqueueOutcome.Enqueued -> "已加入下载队列"
                    is EnqueueOutcome.AlreadyExists -> "该清晰度已在下载列表中"
                    is EnqueueOutcome.InsufficientStorage -> outcome.message
                    is EnqueueOutcome.Failed -> outcome.message
                }
                emitMessage(message)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                emitMessage("加入下载队列失败，请稍后重试")
            }
        }
    }

    fun pauseDownload(id: String) {
        runDownloadAction(id, "已暂停下载") { downloads -> downloads.pause(id) }
    }

    fun resumeDownload(id: String) {
        runDownloadAction(id, "已继续下载") { downloads -> downloads.resume(id) }
    }

    fun retryDownload(id: String) {
        runDownloadAction(id, "已重新开始下载") { downloads -> downloads.retry(id) }
    }

    fun removeDownload(id: String) {
        runDownloadAction(id, "已删除下载") { downloads -> downloads.remove(id) }
    }

    private fun runDownloadAction(
        id: String,
        successMessage: String,
        action: suspend (app.bilume.core.offline.OfflineDownloads) -> AppResult<Unit>,
    ) {
        val downloads = deps.offlineDownloads ?: return
        viewModelScope.launch {
            try {
                when (val result = action(downloads)) {
                    is AppResult.Success -> emitMessage(successMessage)
                    is AppResult.Failure -> emitMessage(downloadErrorMessage(result.error))
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                emitMessage("操作失败，请稍后重试")
            }
        }
    }

    private fun downloadErrorMessage(error: app.bilume.core.common.AppError): String = when (error) {
        is app.bilume.core.common.AppError.Unknown -> {
            error.cause?.message?.takeIf { it.isNotBlank() } ?: "操作失败，请稍后重试"
        }
        else -> "操作失败，请稍后重试"
    }

    fun selectPage(page: VideoPage) {
        val detail = _uiState.value.detail ?: return
        if (page.cid == _uiState.value.selectedCid && page.page == _uiState.value.selectedPage) return
        if (pendingSelection == null) {
            val state = _uiState.value
            pendingSelection = SelectionSnapshot(state.selectedQuality, state.selectedCid, state.selectedPage)
        }
        // selectPage 更新 selectedCid 后、startPlayback 真正执行前仍有窗口，先失效旧会话。
        invalidatePositionSession()
        _uiState.update {
            it.copy(
                selectedCid = page.cid,
                selectedPage = page.page,
                playbackToken = it.playbackToken + 1,
            )
        }
        viewModelScope.launch { startPlayback(detail, page) }
    }

    /** 清晰度/分 P 切流失败时恢复切换前的选中状态与弹幕会话，避免 UI 与实际播放不一致。 */
    private fun rollbackSelectionOnFailure() {
        val pending = pendingSelection ?: return
        pendingSelection = null
        val current = controller.currentItem.value
        val stillPrevious = current == null ||
            (current.cid == pending.cid && current.qn == pending.quality.qn)
        if (!stillPrevious) return
        val previousCid = _uiState.value.selectedCid
        _uiState.update { state ->
            state.copy(
                selectedQuality = pending.quality,
                selectedCid = pending.cid,
                selectedPage = pending.page,
                playbackToken = state.playbackToken + 1,
            )
        }
        if (pending.cid != previousCid && pending.cid > 0L) {
            val detail = _uiState.value.detail
            val page = detail?.pages?.firstOrNull { it.cid == pending.cid }
            val durationMs = (page?.durationSec?.takeIf { it > 0L } ?: detail?.durationSec ?: 0L) * 1000L
            startDanmakuForCid(pending.cid, durationMs)
        }
        emitMessage("切换播放源失败，已恢复原选择")
    }

    fun openVideo(bvid: String) {
        if (bvid.isBlank() || bvid == _uiState.value.bvid) return
        loadDetail(bvid, cid = null, page = 1, force = false)
    }

    /** 路由变化时同步页面：不同 bvid 重新加载详情，同 bvid 切换指定分 P。 */
    fun syncRoute(route: VideoRoute) {
        val state = _uiState.value
        if (route.bvid != state.bvid) {
            loadDetail(route.bvid, route.cid, route.page, force = false)
            return
        }
        val detail = state.detail ?: return
        val target = resolvePage(detail, route.cid, route.page)
        if (target.cid != state.selectedCid || target.page != state.selectedPage) {
            selectPage(target)
        }
    }

    fun playNext() {
        viewModelScope.launch {
            val currentItem = controller.currentItem.value
            val nextFromQueue = if (currentItem != null) controller.nextInQueue() else null
            val state = _uiState.value
            val next = nextFromQueue ?: state.related
                .firstOrNull { it.bvid.isNotBlank() && it.bvid != state.bvid }
                ?.let { summary ->
                    PlaybackQueueItem(
                        bvid = summary.bvid,
                        cid = summary.cid,
                        qn = state.selectedQuality.qn,
                        title = summary.title,
                    )
                }
            if (next == null) {
                emitMessage("没有下一个视频")
                return@launch
            }
            val detail = state.detail
            if (detail != null && next.bvid == state.bvid) {
                val page = detail.pages.firstOrNull { it.cid == next.cid }
                    ?: VideoPage(
                        cid = next.cid,
                        page = detail.pages.maxOfOrNull { it.page }?.plus(1) ?: 1,
                        title = next.title,
                        durationSec = 0L,
                    )
                selectPage(page)
            } else {
                loadDetail(next.bvid, cid = next.cid.takeIf { it > 0L }, page = 1, force = false)
            }
        }
    }

    private fun maybeAutoNext() {
        if (endedHandled) return
        endedHandled = true
        if (_uiState.value.autoNext) {
            playNext()
        }
    }

    /**
     * 离开页面（返回/停止/被新播放页覆盖）：释放引擎与解码器，只保留可恢复条目与进度。
     *
     * 释放前 [PlaybackController.release] 会补报一次进度；返回时由 [onEnter] 重建运行时并停在原进度。
     */
    fun onLeave() {
        if (!runtimeActive) return
        runtimeActive = false
        val loaded = controller.currentItem.value
        val fallback = desiredItem ?: currentItemFromUi()
        val item = loaded ?: fallback
        val position = if (loaded != null) {
            engine.currentPositionMs().coerceAtLeast(0L)
        } else {
            requestedStartPositionMs.coerceAtLeast(0L)
        }
        if (item != null) {
            resumeItem = item
            resumePositionMs = position
        }
        if (lastDanmakuDurationMs <= 0L) {
            lastDanmakuDurationMs = currentDurationMs()
        }
        invalidatePositionSession()
        runtimeVersion++
        playerStateJob?.cancel()
        subtitleJob?.cancel()
        positionCollectorJob?.cancel()
        playerStateJob = null
        subtitleJob = null
        positionCollectorJob = null
        (engine as? PlaybackSessionControl)?.stopSession()
        controller.release()
        _playerState.value = PlayerState.Released
        _positionMs.value = position
    }

    /** 回到当前播放页：重建引擎并加载上次条目，停在原进度等待用户恢复播放。 */
    fun onEnter() {
        if (runtimeActive) return
        runtimeActive = true
        engine = deps.playerFactory.create()
        controller = createController(engine)
        _playerState.value = controller.state.value
        attachRuntimeCollectors()
        val item = resumeItem ?: currentItemFromUi()
        if (item != null) {
            val position = resumePositionMs.coerceAtLeast(0L)
            resumeItem = item
            loadItem(item, playWhenReady = false, startPositionMs = position)
            val duration = lastDanmakuDurationMs.takeIf { it > 0L } ?: currentDurationMs()
            if (danmakuCid != item.cid) {
                startDanmakuForCid(item.cid, duration, startPositionMs = position)
            } else {
                _currentDanmakuSegment.value = DanmakuProtocolConfig.segmentIndexAt(position)
                recomputeDanmakuSegments()
            }
        }
    }

    private fun currentItemFromUi(): PlaybackQueueItem? {
        val state = _uiState.value
        val detail = state.detail ?: return null
        val page = currentPage(detail, state) ?: return null
        if (page.cid <= 0L) return null
        return PlaybackQueueItem(
            bvid = detail.bvid,
            cid = page.cid,
            qn = state.selectedQuality.qn,
            title = pageTitle(detail, page),
        )
    }

    private fun currentDurationMs(): Long {
        val state = _uiState.value
        val detail = state.detail
        val page = detail?.let { currentPage(it, state) }
        return (page?.durationSec?.takeIf { it > 0L } ?: detail?.durationSec ?: 0L) * 1000L
    }

    private fun uniqueRelated(items: List<VideoSummary>, currentBvid: String): List<VideoSummary> {
        val current = currentBvid.trim()
        val seen = HashSet<String>()
        return items.mapNotNull { item ->
            val bvid = item.bvid.trim()
            if (bvid.isEmpty() || bvid == current || !seen.add(bvid)) {
                null
            } else {
                if (bvid == item.bvid) item else item.copy(bvid = bvid)
            }
        }
    }

    // ---- 字幕 ----

    fun toggleSubtitles() {
        val state = subtitleController.state.value
        if (state.tracks.isEmpty()) {
            emitMessage("该视频暂无字幕")
            return
        }
        val enable = !state.enabled
        if (enable) {
            val preferred = preferences.subtitles.preferredLanguage
            if (preferred != null && state.tracks.any { it.lan == preferred }) {
                subtitleController.selectLanguage(preferred)
            } else {
                subtitleController.setEnabled(true)
            }
        } else {
            subtitleController.setEnabled(false)
        }
        viewModelScope.launch {
            deps.settings.updateSubtitles { it.copy(enabled = enable) }
        }
    }

    fun selectSubtitle(lan: String?) {
        if (lan == null) {
            subtitleController.setEnabled(false)
            viewModelScope.launch {
                deps.settings.updateSubtitles { it.copy(enabled = false) }
            }
            return
        }
        if (subtitleController.state.value.tracks.none { it.lan == lan }) return
        subtitleController.selectLanguage(lan)
        viewModelScope.launch {
            deps.settings.updateSubtitles { it.copy(enabled = true, preferredLanguage = lan) }
        }
    }

    fun setSubtitleFontScale(scale: Float) {
        if (!scale.isFinite()) return
        viewModelScope.launch {
            deps.settings.updateSubtitles { it.copy(fontScale = scale) }
        }
    }

    fun setSubtitleAtTop(atTop: Boolean) {
        val position = if (atTop) {
            app.bilume.core.datastore.SubtitlePosition.Top
        } else {
            app.bilume.core.datastore.SubtitlePosition.Bottom
        }
        viewModelScope.launch {
            deps.settings.updateSubtitles { it.copy(position = position) }
        }
    }

    // ---- 弹幕 ----

    fun setDanmakuEnabled(enabled: Boolean) {
        updateDanmaku { it.copy(enabled = enabled) }
    }

    fun toggleDanmaku() {
        setDanmakuEnabled(!_uiState.value.danmakuEnabled)
    }

    fun updateDanmaku(transform: (DanmakuPreferences) -> DanmakuPreferences) {
        val updated = transform(_danmakuPreferences.value).sanitized()
        _danmakuPreferences.value = updated
        _danmakuConfig.value = updated.toDanmakuConfig()
        _uiState.update { it.copy(danmakuEnabled = updated.enabled) }
        viewModelScope.launch {
            deps.settings.updateDanmaku { transform(it).sanitized() }
        }
    }

    // ---- 时间轴 ----

    fun skipMark(mark: TimelineMark) {
        val nowMs = deps.clockMs()
        synchronized(positionLock) {
            autoSkipState = AutoSkipState(
                skipped = autoSkipState.skipped + AutoSkipPolicy.keyOf(mark),
                lastSkipAtMs = nowMs,
            )
        }
        _skippableMark.value = null
        controller.seekTo(mark.endMs)
    }

    fun skipCurrentMark() {
        val mark = _skippableMark.value ?: return
        skipMark(mark)
    }

    // ---- 互动 ----

    private fun runAction(key: String, block: suspend () -> Unit) {
        if (!inFlightActions.add(key)) return
        viewModelScope.launch {
            try {
                block()
            } finally {
                inFlightActions.remove(key)
            }
        }
    }

    fun toggleLike() {
        val state = _uiState.value
        val detail = state.detail ?: return
        if (!deps.isLoggedIn.value) {
            emitLoginRequest()
            return
        }
        if (inFlightActions.contains(ACTION_LIKE)) return
        runAction(ACTION_LIKE) {
            val before = _uiState.value.actionState
            val liked = !before.liked
            val optimistic = before.copy(
                liked = liked,
                likeCount = (before.likeCount + if (liked) 1 else -1).coerceAtLeast(0),
            )
            _uiState.update { it.copy(actionState = optimistic) }
            when (
                val result = deps.actions.toggleLike(
                    detail.bvid,
                    detail.aid,
                    before.liked,
                    before.likeCount,
                    currentState = before,
                )
            ) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        actionState = it.actionState.copy(
                            liked = result.value.liked,
                            likeCount = result.value.likeCount,
                        ),
                    )
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            actionState = it.actionState.copy(
                                liked = before.liked,
                                likeCount = before.likeCount,
                            ),
                        )
                    }
                    emitMessage("操作失败，请稍后重试")
                }
            }
        }
    }

    fun addCoin() {
        val state = _uiState.value
        val detail = state.detail ?: return
        if (!deps.isLoggedIn.value) {
            emitLoginRequest()
            return
        }
        if (inFlightActions.contains(ACTION_COIN)) return
        runAction(ACTION_COIN) {
            val before = _uiState.value.actionState
            _uiState.update {
                it.copy(actionState = before.copy(coinCount = before.coinCount + 1, coined = true))
            }
            when (
                val result = deps.actions.addCoin(
                    detail.bvid,
                    detail.aid,
                    1,
                    before.coinCount,
                    currentState = before,
                )
            ) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        actionState = it.actionState.copy(
                            coinCount = result.value.coinCount,
                            coined = result.value.coined,
                        ),
                    )
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            actionState = it.actionState.copy(
                                coinCount = before.coinCount,
                                coined = before.coined,
                            ),
                        )
                    }
                    emitMessage("操作失败，请稍后重试")
                }
            }
        }
    }

    fun toggleFavorite() {
        val state = _uiState.value
        val detail = state.detail ?: return
        if (!deps.isLoggedIn.value) {
            emitLoginRequest()
            return
        }
        if (inFlightActions.contains(ACTION_FAVORITE)) return
        runAction(ACTION_FAVORITE) {
            val before = _uiState.value.actionState
            val favorited = !before.favorited
            _uiState.update {
                it.copy(
                    actionState = before.copy(
                        favorited = favorited,
                        favoriteCount = (before.favoriteCount + if (favorited) 1 else -1).coerceAtLeast(0),
                    ),
                )
            }
            when (
                val result = deps.actions.toggleFavorite(
                    detail.bvid,
                    detail.aid,
                    before.favorited,
                    before.favoriteCount,
                    currentState = before,
                )
            ) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        actionState = it.actionState.copy(
                            favorited = result.value.favorited,
                            favoriteCount = result.value.favoriteCount,
                        ),
                    )
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            actionState = it.actionState.copy(
                                favorited = before.favorited,
                                favoriteCount = before.favoriteCount,
                            ),
                        )
                    }
                    emitMessage("操作失败，请稍后重试")
                }
            }
        }
    }

    fun toggleFollow() {
        val state = _uiState.value
        val detail = state.detail ?: return
        if (!deps.isLoggedIn.value) {
            emitLoginRequest()
            return
        }
        if (inFlightActions.contains(ACTION_FOLLOW)) return
        runAction(ACTION_FOLLOW) {
            val before = _uiState.value.upActionState
            val followed = !before.followed
            _uiState.update {
                it.copy(
                    upActionState = before.copy(
                        followed = followed,
                        followerCount = (before.followerCount + if (followed) 1 else -1).coerceAtLeast(0),
                    ),
                )
            }
            when (
                val result = deps.actions.toggleFollow(
                    detail.up.mid,
                    before.followed,
                    before.followerCount,
                    currentState = before,
                )
            ) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        upActionState = it.upActionState.copy(
                            followed = result.value.followed,
                            followerCount = result.value.followerCount,
                        ),
                    )
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            upActionState = it.upActionState.copy(
                                followed = before.followed,
                                followerCount = before.followerCount,
                            ),
                        )
                    }
                    emitMessage("操作失败，请稍后重试")
                }
            }
        }
    }

    fun addToWatchLater() {
        val state = _uiState.value
        val detail = state.detail ?: return
        if (!deps.isLoggedIn.value) {
            emitLoginRequest()
            return
        }
        val writer = effectiveWatchLaterWriter ?: return
        if (inFlightActions.contains(ACTION_WATCH_LATER)) return
        runAction(ACTION_WATCH_LATER) {
            val page = currentPage(detail, state)
            val durationSec = page?.durationSec?.takeIf { it > 0L } ?: detail.durationSec
            val item = WatchLaterItem(
                bvid = detail.bvid.ifBlank { state.bvid },
                title = detail.title,
                coverUrl = detail.coverUrl,
                upName = detail.up.name,
                progressMs = controller.positionMs.value.coerceAtLeast(0L),
                durationMs = durationSec * 1000L,
                addedAtSec = deps.clockSec(),
            )
            when (val result = writer.add(item)) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(watchLaterAdded = true) }
                    emitMessage("已加入稍后再看")
                }

                is AppResult.Failure -> {
                    if (result.error.isLoginRelated()) {
                        emitLoginRequest()
                    } else {
                        emitMessage("操作失败，请稍后重试")
                    }
                }
            }
        }
    }

    // ---- 评论 ----

    /** Persists the selected detail tab across configuration changes and process recreation. */
    fun selectVideoTab(index: Int) {
        val coerced = index.coerceIn(0, VIDEO_CONTENT_TAB_COUNT - 1)
        if (_selectedVideoTab.value == coerced) return
        _selectedVideoTab.value = coerced
        savedStateHandle[KEY_SELECTED_VIDEO_TAB] = coerced
    }

    fun openComments() {
        commentController.open()
    }

    /** Ensures the embedded comments page has a pager without opening the legacy overlay pane. */
    fun ensureCommentsLoaded() {
        commentController.ensureLoaded()
    }

    fun closeComments() {
        commentController.close()
    }

    fun setCommentSort(sort: VideoCommentSort) {
        commentController.setSort(sort)
    }

    fun refreshComments() {
        commentController.refresh()
    }

    fun loadMoreComments() {
        commentController.loadMore()
    }

    fun setCommentDraft(text: String) {
        commentController.setDraft(text)
    }

    fun setReplyTarget(comment: Comment?) {
        commentController.setReplyTarget(comment)
    }

    fun sendComment() {
        commentController.sendComment()
    }

    fun openCommentReplies(comment: Comment) {
        commentController.openReplies(comment)
    }

    fun closeCommentReplies() {
        commentController.closeReplies()
    }

    fun refreshCommentReplies() {
        commentController.refreshReplies()
    }

    fun loadMoreCommentReplies() {
        commentController.loadMoreReplies()
    }

    fun retryCommentReplies() {
        commentController.retryReplies()
    }

    fun retryLoadMoreCommentReplies() {
        commentController.retryLoadMoreReplies()
    }

    fun onCommentRepliesVisibleIndexChanged(lastVisibleIndex: Int) {
        commentController.onRepliesVisibleIndexChanged(lastVisibleIndex)
    }

    fun setReplyDraft(text: String) {
        commentController.setReplyDraft(text)
    }

    fun setReplyTargetReply(reply: Reply?) {
        commentController.setReplyTargetReply(reply)
    }

    fun sendReply() {
        commentController.sendReply()
    }

    fun toggleCommentLike(comment: Comment) {
        commentController.toggleCommentLike(comment)
    }

    fun toggleCommentDislike(comment: Comment) {
        commentController.toggleCommentDislike(comment)
    }

    fun toggleReplyLike(reply: Reply) {
        commentController.toggleReplyLike(reply)
    }

    fun toggleReplyDislike(reply: Reply) {
        commentController.toggleReplyDislike(reply)
    }

    override fun onCleared() {
        detailJob?.cancel()
        cancelRelatedJob()
        marksJob?.cancel()
        danmakuCacheJob?.cancel()
        playerStateJob?.cancel()
        subtitleJob?.cancel()
        positionCollectorJob?.cancel()
        runtimeVersion++
        runtimeActive = false
        controller.release()
        commentController.release()
        _playerState.value = PlayerState.Released
        super.onCleared()
    }

    companion object {
        private const val TEMPORARY_SPEED = 2f
        private const val ACTION_LIKE = "like"
        private const val ACTION_COIN = "coin"
        private const val ACTION_FAVORITE = "favorite"
        private const val ACTION_FOLLOW = "follow"
        private const val ACTION_WATCH_LATER = "watch_later"

        fun factory(
            route: VideoRoute,
            dependencies: VideoDependencies,
            initialActive: Boolean = true,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    createVideoViewModel(modelClass, route, dependencies, SavedStateHandle(), initialActive)

                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
                    createVideoViewModel(
                        modelClass,
                        route,
                        dependencies,
                        extras.createSavedStateHandle(),
                        initialActive,
                    )
            }
    }
}

private const val NO_SEGMENT = -1
private const val NO_POSITION = Long.MIN_VALUE
private const val KEY_SELECTED_VIDEO_TAB = "video.selectedContentTab"
private const val VIDEO_CONTENT_TAB_COUNT = 2
private const val OFFLINE_REFRESH_TIMEOUT_MS = 3_000L

@Suppress("UNCHECKED_CAST")
private fun <T : ViewModel> createVideoViewModel(
    modelClass: Class<T>,
    route: VideoRoute,
    dependencies: VideoDependencies,
    savedStateHandle: SavedStateHandle,
    initialActive: Boolean,
): T {
    require(modelClass.isAssignableFrom(VideoViewModel::class.java)) {
        "Unknown ViewModel class: ${modelClass.name}"
    }
    return VideoViewModel(
        initialRoute = route,
        deps = dependencies,
        savedStateHandle = savedStateHandle,
        initialActive = initialActive,
    ) as T
}

private data class PrefetchRequest(
    val cid: Long,
    val positionMs: Long,
    val durationMs: Long,
    val speed: Float,
)

private data class PositionSample(
    val epoch: Long,
    val positionMs: Long,
)

private data class PositionUpdate(
    val epoch: Long,
    val cid: Long,
    val segmentIndex: Int,
    val prefetch: PrefetchRequest?,
    val skippableChanged: Boolean,
    val skippableMark: TimelineMark?,
    val autoSkipPosition: Long,
)
