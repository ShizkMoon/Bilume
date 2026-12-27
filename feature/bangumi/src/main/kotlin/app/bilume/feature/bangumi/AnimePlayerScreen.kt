package app.bilume.feature.bangumi

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.common.AppResult
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.DanmakuSession
import app.bilume.core.danmaku.ui.DanmakuOverlay
import app.bilume.core.danmaku.ui.DanmakuOverlayClock
import app.bilume.core.danmaku.ui.rememberDanmakuSession
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.DanmakuCandidate
import app.bilume.core.data.anime.EmbyPlayRequest
import app.bilume.core.designsystem.BilumeCircularProgressIndicator
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.PlaybackKeyAction
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.designsystem.playbackSeekPercentTarget
import app.bilume.core.designsystem.playbackSeekRelativeTarget
import app.bilume.core.designsystem.playbackShortcutAction
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackContentKeys
import app.bilume.core.player.PlaybackSessionControl
import app.bilume.core.player.PlaybackSessionMetadata
import app.bilume.core.player.PlaybackSessionRestoreDecision
import app.bilume.core.player.PlaybackSessionRestorePolicy
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import app.bilume.core.player.media3.BilumeVideoSurface
import app.bilume.core.player.media3.Media3PlayerEngineFactory
import app.bilume.core.player.media3.PlayerKeepScreenOn
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private const val CONTROLS_AUTO_HIDE_MS = 3_500L
private const val PLAYER_TITLE_MAX_LENGTH = 30

/**
 * 番剧播放页共享的 Media3 引擎工厂；由 app 路由注入复用共享 CdnClient 的工厂。
 * 未提供时（测试或独立预览）回退到按上下文创建的默认引擎。
 */
val LocalAnimePlayerEngineFactory = staticCompositionLocalOf<(() -> PlayerEngine)?> { null }

internal fun createAnimePlayerEngine(
    sharedFactory: (() -> PlayerEngine)?,
    fallback: () -> PlayerEngine,
): PlayerEngine = sharedFactory?.invoke() ?: fallback()

/**
 * 番剧外源播放页：隐藏 WebView 嗅探真实媒体地址，交给 Media3 播放，并并行匹配加载弹幕。
 *
 * @param repository 番剧仓库，用于弹幕匹配与分段加载。
 * @param subjectId 条目 id（路由来源保留，不在本页展示）。
 * @param subjectTitle 条目中文名，用于标题兜底与弹幕匹配。
 * @param episodeLabel 集数标签，例如“第 1 话”。
 * @param episodeSort 剧集排序值（路由来源保留）。
 * @param ruleId 规则 id（路由来源保留）。
 * @param ruleName 规则名称，展示在顶部与解析态。
 * @param matchedTitle 匹配到的剧集标题（路由来源保留）。
 * @param chapterTitle 线路章节标题。
 * @param pageUrl 规则站点播放页地址。
 * @param onBack 返回上一页。
 * @param danmakuConfig 弹幕显示配置；由外层从用户设置映射后传入，默认即产品默认值。
 * @param directMedia 非空时跳过 WebView 嗅探，直接按给出的地址、请求头与媒体类型交给 Media3 播放。
 * @param modifier 页面布局修饰符。
 */
@Composable
fun AnimePlayerScreen(
    repository: AnimeRepository,
    subjectId: Long,
    subjectTitle: String,
    episodeLabel: String,
    episodeSort: Double,
    ruleId: String,
    ruleName: String,
    matchedTitle: String,
    chapterTitle: String,
    pageUrl: String,
    onBack: () -> Unit,
    danmakuConfig: DanmakuConfig = DanmakuConfig(),
    directMedia: EmbyPlayRequest? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sharedEngineFactory = LocalAnimePlayerEngineFactory.current
    val engine = remember(sharedEngineFactory) {
        createAnimePlayerEngine(sharedEngineFactory) {
            Media3PlayerEngineFactory.create(context)
        }
    }
    val danmakuSession = rememberDanmakuSession()
    val danmakuClock = remember(engine) { AnimePlayerDanmakuClock(engine) }
    val playerState by engine.state.collectAsStateWithLifecycle()

    var retryKey by remember { mutableIntStateOf(0) }
    var danmakuRetryKey by remember { mutableIntStateOf(0) }
    var resolvedUrl by remember(directMedia) { mutableStateOf(directMedia?.url) }
    var parseFailed by remember { mutableStateOf(false) }
    var danmakuCandidate by remember { mutableStateOf<DanmakuCandidate?>(null) }
    var danmakuEnabled by remember { mutableStateOf(true) }
    var speed by remember { mutableFloatStateOf(1f) }
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsFocusActive by remember { mutableStateOf(false) }
    val accessibilityManager = remember(context) {
        context.getSystemService(AccessibilityManager::class.java)
    }
    var touchExplorationActive by remember {
        mutableStateOf(accessibilityManager?.isTouchExplorationEnabled == true)
    }
    DisposableEffect(accessibilityManager) {
        val manager = accessibilityManager ?: return@DisposableEffect onDispose {}
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled ->
            touchExplorationActive = enabled
        }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    val controlsHover = remember { MutableInteractionSource() }
    val hoveringControls by controlsHover.collectIsHoveredAsState()
    val focusRequester = remember { FocusRequester() }
    var interactionTick by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableStateOf<Float?>(null) }
    var resumePositionMs by rememberSaveable(subjectId, episodeLabel, directMedia?.url ?: pageUrl) {
        mutableStateOf(0L)
    }
    val isDirect = directMedia != null

    LaunchedEffect(resolvedUrl) {
        if (resolvedUrl == null && controlsFocusActive) {
            controlsFocusActive = false
            try {
                focusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // The player root may leave composition while the parse state is shown.
            }
        }
    }

    val danmakuDisplayEnabled = danmakuEnabled && danmakuConfig.enabled
    val playbackDurationMs = when (val state = playerState) {
        is PlayerState.Ready -> state.durationMs
        is PlayerState.Ended -> state.durationMs
        else -> engine.durationMs
    }.coerceAtLeast(0L)
    val latestDurationMs = rememberUpdatedState(playbackDurationMs)
    val latestSpeed = rememberUpdatedState(speed)
    val currentControlsVisible by rememberUpdatedState(controlsVisible)
    val currentPlayerState by rememberUpdatedState(playerState)

    var artworkUri by remember(subjectId, pageUrl, directMedia?.url) { mutableStateOf<String?>(null) }
    val displayTitle = remember(subjectTitle, episodeLabel, chapterTitle) {
        playerTitle(subjectTitle = subjectTitle, episodeLabel = episodeLabel, chapterTitle = chapterTitle)
    }
    LaunchedEffect(subjectId, directMedia?.url, pageUrl) {
        val url = artworkUri
        if (directMedia == null && subjectId > 0L && url.isNullOrBlank()) {
            val detail = try {
                repository.subjectDetail(subjectId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            if (detail is AppResult.Success) {
                artworkUri = detail.value.subject.coverUrl.takeIf { it.isNotBlank() }
            }
        }
    }
    val sessionMetadata = remember(
        subjectTitle,
        episodeLabel,
        ruleName,
        chapterTitle,
        pageUrl,
        directMedia?.url,
        artworkUri,
    ) {
        PlaybackSessionMetadata(
            contentKey = PlaybackContentKeys.anime(
                subjectId = subjectId,
                episodeLabel = episodeLabel,
                pageUrl = pageUrl.ifBlank { directMedia?.url.orEmpty() },
            ),
            title = subjectTitle.ifBlank { displayTitle },
            subtitle = listOf(episodeLabel, ruleName, chapterTitle)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" · "),
            artworkUri = artworkUri,
        )
    }
    val loadSessionMedia: (PlayableMedia, Long, Boolean, Boolean) -> Unit = { media, start, playWhenReady, forceFresh ->
        val control = engine as? PlaybackSessionControl
        control?.updateSessionMetadata(sessionMetadata)
        val snapshot = control?.sessionSnapshot?.value
        val adopt = !forceFresh &&
            control != null &&
            snapshot != null &&
            PlaybackSessionRestorePolicy.decide(snapshot, sessionMetadata.contentKey) ==
            PlaybackSessionRestoreDecision.AdoptExisting
        if (adopt) {
            control.adoptSession()
            (snapshot?.state as? PlayerState.Ready)?.let { restored ->
                speed = restored.speed
            }
        } else {
            engine.setSpeed(speed)
            engine.load(media, start, playWhenReady)
        }
    }
    val stopPlaybackAndBack: () -> Unit = {
        (engine as? PlaybackSessionControl)?.stopSession()
        onBack()
    }

    LaunchedEffect(sessionMetadata) {
        (engine as? PlaybackSessionControl)?.updateSessionMetadata(sessionMetadata)
    }

    LaunchedEffect(danmakuConfig) {
        danmakuSession.updateConfig(danmakuConfig)
    }

    val keepScreenOnOwner = remember { Any() }
    val isPlaying = (playerState as? PlayerState.Ready)?.isPlaying == true
    DisposableEffect(view, isPlaying) {
        PlayerKeepScreenOn.update(view, keepScreenOnOwner, isPlaying)
        onDispose { PlayerKeepScreenOn.update(view, keepScreenOnOwner, false) }
    }

    DisposableEffect(engine, lifecycleOwner) {
        onDispose {
            val activity = context.findActivity()
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                activity?.isChangingConfigurations != true
            ) {
                (engine as? PlaybackSessionControl)?.stopSession()
            }
            engine.release()
        }
    }

    LaunchedEffect(subjectTitle, episodeLabel) {
        val result = try {
            repository.matchDanmaku(subjectTitle, episodeLabel)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        danmakuCandidate = selectDanmakuCandidate((result as? AppResult.Success)?.value.orEmpty())
    }

    var boundDanmakuCandidate by remember { mutableStateOf<DanmakuCandidate?>(null) }
    LaunchedEffect(danmakuCandidate, danmakuRetryKey) {
        if (boundDanmakuCandidate != danmakuCandidate) {
            if (boundDanmakuCandidate != null) danmakuSession.clear()
            boundDanmakuCandidate = danmakuCandidate
        }
        val candidate = danmakuCandidate ?: return@LaunchedEffect
        val tracker = DanmakuSegmentLoadTracker()
        engine.positionMs
            .map { position ->
                planDanmakuWindow(position, latestDurationMs.value, latestSpeed.value)
            }
            .distinctUntilChanged()
            .collect { plan ->
                if (tracker.enterSegment(plan.currentSegment) && tracker.canRequest(plan.currentSegment)) {
                    val loaded = loadDanmakuSegment(
                        repository = repository,
                        session = danmakuSession,
                        candidate = candidate,
                        segmentIndex = plan.currentSegment,
                        durationMs = latestDurationMs.value,
                    )
                    if (loaded) {
                        tracker.onSuccess(plan.currentSegment)
                    } else {
                        tracker.onFailure(plan.currentSegment)
                    }
                }
                val prefetchIndex = plan.prefetchSegment
                if (prefetchIndex != null && tracker.canRequest(prefetchIndex)) {
                    val prefetched = loadDanmakuSegment(
                        repository = repository,
                        session = null,
                        candidate = candidate,
                        segmentIndex = prefetchIndex,
                        durationMs = latestDurationMs.value,
                    )
                    if (prefetched) {
                        tracker.onSuccess(prefetchIndex)
                    } else {
                        tracker.onFailure(prefetchIndex)
                    }
                }
            }
    }

    LaunchedEffect(directMedia, retryKey) {
        val media = directMedia ?: return@LaunchedEffect
        resolvedUrl = media.url
        parseFailed = false
        val startPositionMs = resumePositionMs.coerceAtLeast(0L)
        val playWhenReady = startPositionMs == 0L &&
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        loadSessionMedia(resolveEmbyMedia(media), startPositionMs, playWhenReady, false)
    }

    val retryParse: () -> Unit = {
        parseFailed = false
        if (!isDirect) {
            resolvedUrl = null
        }
        resumePositionMs = 0L
        dragValue = null
        isDragging = false
        controlsVisible = true
        interactionTick++
        engine.pause()
        retryKey++
        danmakuRetryKey++
    }

    val onSnifferResolved: (String) -> Unit = { url ->
        resolvedUrl = url
        parseFailed = false
        val headers = AnimeStreamUrlDetector.streamHeaders(pageUrl)
        val startPositionMs = resumePositionMs.coerceAtLeast(0L)
        val playWhenReady = startPositionMs == 0L &&
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        loadSessionMedia(resolveMedia(url, headers), startPositionMs, playWhenReady, false)
    }

    val onSnifferTimeout: () -> Unit = {
        if (resolvedUrl == null) {
            parseFailed = true
        }
    }

    val showControlsAndInteract: () -> Unit = {
        controlsVisible = true
        interactionTick++
    }

    val togglePlay: () -> Unit = {
        showControlsAndInteract()
        when (val current = currentPlayerState) {
            is PlayerState.Ready -> if (current.playWhenReady) engine.pause() else engine.play()
            is PlayerState.Ended -> {
                engine.seekTo(0L)
                engine.play()
            }

            else -> Unit
        }
    }

    fun playbackDurationMs(): Long = when (val current = currentPlayerState) {
        is PlayerState.Ready -> current.durationMs
        is PlayerState.Ended -> current.durationMs
        else -> engine.durationMs
    }.coerceAtLeast(0L)

    fun seekRelative(deltaMs: Long): Boolean {
        val duration = playbackDurationMs()
        if (duration <= 0L) return false
        engine.seekTo(playbackSeekRelativeTarget(engine.currentPositionMs(), deltaMs, duration))
        showControlsAndInteract()
        return true
    }

    fun seekToPercent(percent: Int): Boolean {
        val duration = playbackDurationMs()
        if (duration <= 0L) return false
        engine.seekTo(playbackSeekPercentTarget(percent, duration))
        showControlsAndInteract()
        return true
    }

    val handlePlaybackKey: (KeyEvent) -> Boolean = { event ->
        if (event.type != KeyEventType.KeyDown ||
            resolvedUrl == null ||
            currentPlayerState is PlayerState.Error
        ) {
            false
        } else {
            val action = playbackShortcutAction(
                key = event.key,
                isRepeat = event.nativeKeyEvent.repeatCount > 0,
                focusInsideControls = controlsFocusActive,
            )
            if (action != null && !currentControlsVisible) {
                showControlsAndInteract()
            }
            when (action) {
                null -> false
                PlaybackKeyAction.TogglePlayPause -> {
                    togglePlay()
                    true
                }
                PlaybackKeyAction.SeekBackward5s -> seekRelative(-5_000L)
                PlaybackKeyAction.SeekForward5s -> seekRelative(5_000L)
                PlaybackKeyAction.SeekBackward10s -> seekRelative(-10_000L)
                PlaybackKeyAction.SeekForward10s -> seekRelative(10_000L)
                PlaybackKeyAction.ToggleFullscreen -> false
                PlaybackKeyAction.Replay -> {
                    engine.seekTo(0L)
                    val current = currentPlayerState
                    if (current is PlayerState.Ready && !current.playWhenReady) engine.play()
                    if (current is PlayerState.Ended) engine.play()
                    showControlsAndInteract()
                    true
                }
                is PlaybackKeyAction.SeekPercent -> seekToPercent(action.percent)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .bilumeInitialFocus(focusRequester)
            .onPreviewKeyEvent { event -> handlePlaybackKey(event) }
            .semantics { contentDescription = "播放器" }
            .bilumeFocusBorder(MaterialTheme.shapes.small)
            .focusable(),
    ) {
        val url = resolvedUrl
        if (url == null) {
            AnimeParseStateOverlay(
                title = displayTitle,
                ruleName = ruleName,
                pageUrl = pageUrl,
                failed = parseFailed,
                onBack = stopPlaybackAndBack,
                onRetry = retryParse,
                modifier = Modifier.matchParentSize(),
            )
            if (!parseFailed) {
                AnimeStreamSniffer(
                    pageUrl = pageUrl,
                    retryKey = retryKey,
                    onResolved = onSnifferResolved,
                    onTimeout = onSnifferTimeout,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
        } else {
            val state = playerState
            val ready = state as? PlayerState.Ready
            val isActivelyPlaying = ready?.isPlaying == true
            val playWhenReady = ready?.playWhenReady == true
            val isBuffering = state is PlayerState.Preparing ||
                state is PlayerState.Idle ||
                ready?.isBuffering == true
            val showPlaybackError = state is PlayerState.Error
            val durationMs = when (state) {
                is PlayerState.Ready -> state.durationMs
                is PlayerState.Ended -> state.durationMs
                else -> engine.durationMs
            }.coerceAtLeast(0L)

            LaunchedEffect(
                controlsVisible,
                isActivelyPlaying,
                isBuffering,
                interactionTick,
                isDragging,
                controlsFocusActive,
                touchExplorationActive,
                hoveringControls,
            ) {
                if (!isActivelyPlaying || isBuffering) {
                    if (!controlsVisible) controlsVisible = true
                    return@LaunchedEffect
                }
                val shouldAutoHide = shouldAutoHideAnimePlayerControls(
                    controlsVisible = controlsVisible,
                    isPlaying = isActivelyPlaying,
                    isBuffering = isBuffering,
                    isHolding = isDragging,
                    controlsFocusActive = controlsFocusActive,
                    touchExplorationActive = touchExplorationActive,
                    hoveringControls = hoveringControls,
                )
                if (!shouldAutoHide) return@LaunchedEffect
                delay(CONTROLS_AUTO_HIDE_MS)
                controlsVisible = false
            }

            val cycleSpeed: () -> Unit = {
                showControlsAndInteract()
                val next = nextSpeed(speed)
                speed = next
                engine.setSpeed(next)
            }

            val toggleDanmaku: () -> Unit = {
                showControlsAndInteract()
                danmakuEnabled = !danmakuEnabled
            }

            val retryPlayback: () -> Unit = {
                val direct = directMedia
                if (direct != null) {
                    resumePositionMs = 0L
                    loadSessionMedia(resolveEmbyMedia(direct), 0L, true, true)
                    controlsVisible = true
                    interactionTick++
                    danmakuRetryKey++
                } else {
                    resolvedUrl?.let { currentUrl ->
                        val headers = AnimeStreamUrlDetector.streamHeaders(pageUrl)
                        resumePositionMs = 0L
                        loadSessionMedia(resolveMedia(currentUrl, headers), 0L, true, true)
                        controlsVisible = true
                        interactionTick++
                        danmakuRetryKey++
                    }
                }
            }

            val toggleControls: () -> Unit = {
                if (controlsVisible && controlsFocusActive) {
                    try {
                        focusRequester.requestFocus()
                    } catch (_: IllegalStateException) {
                        // The player root may leave composition while controls hide.
                    }
                }
                controlsVisible = !controlsVisible
                interactionTick++
            }

            LaunchedEffect(controlsVisible) {
                if (!controlsVisible && controlsFocusActive) {
                    controlsFocusActive = false
                    try {
                        focusRequester.requestFocus()
                    } catch (_: IllegalStateException) {
                        // The player root may leave composition while controls hide.
                    }
                }
            }

            LaunchedEffect(showPlaybackError) {
                if (showPlaybackError && controlsFocusActive) {
                    controlsFocusActive = false
                    try {
                        focusRequester.requestFocus()
                    } catch (_: IllegalStateException) {
                        // The player root may leave composition while the error overlay is shown.
                    }
                }
            }

            BilumeVideoSurface(
                engine = engine,
                modifier = Modifier.matchParentSize(),
            )

            if (danmakuCandidate != null && danmakuDisplayEnabled) {
                DanmakuOverlay(
                    session = danmakuSession,
                    clock = danmakuClock,
                    config = danmakuConfig,
                    modifier = Modifier
                        .matchParentSize()
                        .clearAndSetSemantics {},
                    bottomReservePx = 0f,
                )
            }

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = toggleControls,
                    ),
            )

            if (isBuffering && !showPlaybackError) {
                BilumeCircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(32.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                    strokeWidth = 2.dp,
                    contentDescription = "正在缓冲",
                    liveRegion = LiveRegionMode.Polite,
                )
            }

            if (showPlaybackError) {
                AnimePlaybackErrorOverlay(
                    onRetryPlayback = retryPlayback,
                    onRetryParse = retryParse,
                    reparseLabel = if (isDirect) "重新加载" else "重新解析",
                    modifier = Modifier.matchParentSize(),
                )
            } else {
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(BilumeMotion.effectsFast()),
                    exit = fadeOut(BilumeMotion.effectsFast()),
                    modifier = Modifier.matchParentSize(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .animePlayerControlsFocus { focused -> controlsFocusActive = focused },
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(140.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f), Color.Transparent),
                                    ),
                                ),
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(220.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
                                    ),
                                ),
                        )
                        AnimePlayerTopChrome(
                            title = displayTitle,
                            ruleName = ruleName,
                            onBack = stopPlaybackAndBack,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .hoverable(controlsHover),
                        )
                        AnimePlayerControls(
                            positionMsFlow = engine.positionMs,
                            dragValue = dragValue,
                            durationMs = durationMs,
                            playWhenReady = playWhenReady,
                            speed = speed,
                            danmakuEnabled = danmakuDisplayEnabled,
                            danmakuAvailable = danmakuCandidate != null && danmakuConfig.enabled,
                            onSliderValueChange = { value ->
                                if (dragValue == null) isDragging = true
                                dragValue = value
                                controlsVisible = true
                                interactionTick++
                            },
                            onSliderValueChangeFinished = {
                                dragValue?.let { value -> engine.seekTo(value.toLong()) }
                                dragValue = null
                                isDragging = false
                                interactionTick++
                            },
                            onTogglePlay = togglePlay,
                            onCycleSpeed = cycleSpeed,
                            onToggleDanmaku = toggleDanmaku,
                            onReparse = retryParse,
                            reparseContentDescription = if (isDirect) "重新加载" else "重新解析",
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .hoverable(controlsHover),
                        )
                    }
                }
            }
        }
    }
}

private class AnimePlayerDanmakuClock(
    private val engine: PlayerEngine,
) : DanmakuOverlayClock {
    override val isPlaying: StateFlow<Boolean> = engine.isPlaying

    override fun currentPositionMs(): Long = engine.currentPositionMs()
}

/**
 * 拉取指定分段；[session] 非空时把结果送入当前弹幕会话，为 null 时只预热仓库缓存。
 *
 * 返回是否成功，调用方据此记录失败并可重试。
 */
private suspend fun loadDanmakuSegment(
    repository: AnimeRepository,
    session: DanmakuSession?,
    candidate: DanmakuCandidate,
    segmentIndex: Int,
    durationMs: Long,
): Boolean {
    val result = try {
        repository.loadDanmakuSegment(candidate, segmentIndex, durationMs)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        return false
    }
    return when (result) {
        is AppResult.Success -> {
            session?.loadSegment(segmentIndex, result.value.items)
            true
        }
        is AppResult.Failure -> false
    }
}

private fun playerTitle(
    subjectTitle: String,
    episodeLabel: String,
    chapterTitle: String,
): String {
    val chapter = chapterTitle.ifBlank { subjectTitle }
    val combined = when {
        episodeLabel.isNotBlank() && chapter.isNotBlank() -> "$episodeLabel · $chapter"
        episodeLabel.isNotBlank() -> episodeLabel
        else -> chapter
    }
    return if (combined.length > PLAYER_TITLE_MAX_LENGTH && subjectTitle.isNotBlank()) {
        if (episodeLabel.isNotBlank()) "$episodeLabel · $subjectTitle" else subjectTitle
    } else {
        combined
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun pageHost(pageUrl: String): String {
    val trimmed = pageUrl.trim()
    val schemeIndex = trimmed.indexOf("://")
    if (schemeIndex < 0) return ""
    val authorityStart = schemeIndex + 3
    val authorityEnd = trimmed.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        .let { if (it < 0) trimmed.length else it }
    if (authorityEnd <= authorityStart) return ""
    return trimmed.substring(authorityStart, authorityEnd)
        .substringAfterLast('@')
        .substringBefore(':')
}

private fun formatSpeedLabel(speed: Float): String = when {
    !speed.isFinite() || speed <= 0f -> "1.0x"
    speed == 1.25f -> "1.25x"
    else -> String.format(Locale.US, "%.1fx", speed)
}

/**
 * 播放器加载状态：指示器不单独暴露 contentDescription，标题文本与指示器合并为一个语义节点，
 * 由容器统一做礼貌播报，避免 TalkBack 重复朗读同一句状态。
 */
@Composable
internal fun AnimePlayerLoadingStatus(
    text: String,
    modifier: Modifier = Modifier,
    supportingContent: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BilumeCircularProgressIndicator(
            modifier = Modifier.size(36.dp),
            color = MaterialTheme.colorScheme.onSurface,
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        supportingContent()
    }
}

@Composable
private fun AnimeParseStateOverlay(
    title: String,
    ruleName: String,
    pageUrl: String,
    failed: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        if (!failed) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 4.dp, end = 16.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .bilumeFocusBorder(CircleShape),
                ) {
                    BilumeIcon(
                        icon = BilumeIcons.ArrowBack,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onSurface,
                        size = 24.dp,
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            AnimePlayerLoadingStatus(
                text = "正在解析播放地址",
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
            ) {
                val host = remember(pageUrl) { pageHost(pageUrl) }
                val sourceLine = listOf(ruleName, host)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (sourceLine.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = sourceLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "未能解析到视频地址",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "规则站点可能已改版，或需要验证后重试",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.small),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                ) {
                    Text("重试")
                }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onBack,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.small),
                ) {
                    Text("返回", color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun AnimePlaybackErrorOverlay(
    onRetryPlayback: () -> Unit,
    onRetryParse: () -> Unit,
    reparseLabel: String = "重新解析",
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "播放失败",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onRetryPlayback,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .bilumeFocusBorder(MaterialTheme.shapes.small),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                ),
            ) {
                Text("重试播放")
            }
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = onRetryParse,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .bilumeFocusBorder(MaterialTheme.shapes.small),
            ) {
                Text(reparseLabel, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/**
 * 只跟踪控制条容器内的后代焦点，覆盖层控件（解析、错误、重试）不计入控制条焦点。
 */
internal fun Modifier.animePlayerControlsFocus(onChange: (Boolean) -> Unit): Modifier =
    onFocusChanged { focusState -> onChange(focusState.hasFocus) }
        .focusProperties { canFocus = false }
        .focusTarget()

@Composable
private fun AnimePlayerTopChrome(
    title: String,
    ruleName: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .bilumeFocusBorder(CircleShape),
            ) {
                BilumeIcon(
                    icon = BilumeIcons.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface,
                    size = 24.dp,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (ruleName.isNotBlank()) {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = ruleName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 120.dp),
                )
            }
        }
    }
}

@Composable
private fun AnimePlayerProgress(
    positionMsFlow: StateFlow<Long>,
    dragValue: Float?,
    durationMs: Long,
    onSliderValueChange: (Float) -> Unit,
    onSliderValueChangeFinished: () -> Unit,
) {
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val shownPositionMs = dragValue?.toLong() ?: positionMs
    val durationForSlider = durationMs.coerceAtLeast(1L)
    Slider(
        value = shownPositionMs.coerceIn(0L, durationForSlider).toFloat(),
        onValueChange = onSliderValueChange,
        onValueChangeFinished = onSliderValueChangeFinished,
        valueRange = 0f..durationForSlider.toFloat(),
        enabled = durationMs > 0L,
        colors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.onSurface,
            activeTrackColor = MaterialTheme.colorScheme.onSurface,
            inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f),
            disabledThumbColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            disabledActiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f),
            disabledInactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .bilumeFocusBorder(MaterialTheme.shapes.small)
            .semantics { contentDescription = "播放进度" },
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = formatPlaybackTime(shownPositionMs),
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = formatPlaybackTime(durationMs),
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun AnimePlayerControls(
    positionMsFlow: StateFlow<Long>,
    dragValue: Float?,
    durationMs: Long,
    playWhenReady: Boolean,
    speed: Float,
    danmakuEnabled: Boolean,
    danmakuAvailable: Boolean,
    onSliderValueChange: (Float) -> Unit,
    onSliderValueChangeFinished: () -> Unit,
    onTogglePlay: () -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onReparse: () -> Unit,
    reparseContentDescription: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        ) {
            AnimePlayerProgress(
                positionMsFlow = positionMsFlow,
                dragValue = dragValue,
                durationMs = durationMs,
                onSliderValueChange = onSliderValueChange,
                onSliderValueChangeFinished = onSliderValueChangeFinished,
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledIconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier
                        .size(56.dp)
                        .bilumeFocusBorder(CircleShape),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                ) {
                    BilumeIcon(
                        icon = if (playWhenReady) BilumeIcons.Pause else BilumeIcons.PlayArrow,
                        contentDescription = if (playWhenReady) "暂停" else "播放",
                        tint = MaterialTheme.colorScheme.surfaceContainerLowest,
                        size = 28.dp,
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onCycleSpeed,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .defaultMinSize(minWidth = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.small),
                ) {
                    Text(
                        text = formatSpeedLabel(speed),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                FilledIconButton(
                    onClick = onToggleDanmaku,
                    enabled = danmakuAvailable,
                    modifier = Modifier
                        .size(48.dp)
                        .bilumeFocusBorder(CircleShape),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (danmakuEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        contentColor = if (danmakuEnabled) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    ),
                ) {
                    BilumeIcon(
                        icon = BilumeIcons.Subtitles,
                        contentDescription = if (danmakuEnabled) "关闭弹幕" else "开启弹幕",
                        tint = if (danmakuEnabled) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        size = 24.dp,
                    )
                }
                FilledIconButton(
                    onClick = onReparse,
                    modifier = Modifier
                        .size(48.dp)
                        .bilumeFocusBorder(CircleShape),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    BilumeIcon(
                        icon = BilumeIcons.Refresh,
                        contentDescription = reparseContentDescription,
                        tint = MaterialTheme.colorScheme.onSurface,
                        size = 24.dp,
                    )
                }
            }
        }
    }
}
