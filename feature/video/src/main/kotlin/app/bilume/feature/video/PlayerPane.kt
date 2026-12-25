package app.bilume.feature.video

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerRounding
import androidx.compose.foundation.shape.MorphPolygonShape
import androidx.compose.foundation.shape.PolygonShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.ui.DanmakuOverlay
import app.bilume.core.danmaku.ui.DanmakuOverlayClock
import app.bilume.core.danmaku.ui.rememberDanmakuSession
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.designsystem.BilumeFixedColors
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumePaneSheet
import app.bilume.core.designsystem.BilumePointerSource
import app.bilume.core.designsystem.LocalPointerSource
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import app.bilume.core.player.SubtitleState
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.player.media3.BilumeVideoSurface
import app.bilume.core.ui.BiliImageUrl
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import java.time.LocalTime
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import android.view.accessibility.AccessibilityManager as AndroidAccessibilityManager

/** 播放器时钟适配：core:player 的 PlayerClock 与 danmaku-ui 的 overlay 时钟形状一致。 */
private class PlayerDanmakuClock(private val engine: PlayerEngine) : DanmakuOverlayClock {
    override val isPlaying: StateFlow<Boolean> = engine.isPlaying
    override fun currentPositionMs(): Long = engine.currentPositionMs()
}

private sealed interface GestureHud {
    data class Brightness(val value: Float) : GestureHud
    data class Volume(val value: Float) : GestureHud
}

private data class SeekPreview(val targetMs: Long, val durationMs: Long)

private const val SEEK_DRAG_WINDOW_MS = 60_000f
private const val DOUBLE_TAP_SEEK_MS = 10_000L
private const val TOUCH_CONTROLS_AUTO_HIDE_MS = 3_000L
private const val KEYBOARD_CONTROLS_AUTO_HIDE_MS = 5_000L
private const val GESTURE_AXIS_UNDECIDED = 0
private const val GESTURE_AXIS_HORIZONTAL = 1
private const val GESTURE_AXIS_VERTICAL = 2

/**
 * Player surface, danmaku, subtitles, gestures, and chrome.
 *
 * [externalControlsHold] is a visibility request source owned by the host for panels that are
 * composed outside this pane. Internal menus, sheets, dragging, keyboard focus, mouse hover, and
 * touch exploration register their own hold sources below.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerPane(
    engine: PlayerEngine,
    playerState: PlayerState,
    positionMs: StateFlow<Long>,
    uiState: VideoUiState,
    subtitleState: SubtitleState,
    danmakuConfig: DanmakuConfig,
    danmakuSegments: Map<Int, List<Danmaku>>,
    currentDanmakuSegment: Int,
    skippableMark: TimelineMark?,
    controlsVisible: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    locked: Boolean,
    onLockedChange: (Boolean) -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    inPip: Boolean,
    actions: PlayerActions,
    modifier: Modifier = Modifier,
    externalControlsHold: Boolean = false,
    panelsWide: Boolean = false,
    onVerticalPageScroll: ((Float) -> Boolean)? = null,
    coverUrl: String? = null,
) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val session = rememberDanmakuSession()
    val danmakuClock = remember(engine) { PlayerDanmakuClock(engine) }
    val currentItems = danmakuSegments[currentDanmakuSegment]
    var boundDanmakuCid by remember { mutableLongStateOf(0L) }
    var boundDanmakuIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    LaunchedEffect(uiState.selectedCid, currentDanmakuSegment, currentItems) {
        if (currentItems == null) {
            if (session.loadedSegmentIndex != NO_DANMAKU_SEGMENT) {
                session.clear()
                boundDanmakuCid = 0L
                boundDanmakuIds = emptySet()
            }
            return@LaunchedEffect
        }
        val sameSource = boundDanmakuCid == uiState.selectedCid
        val sameSegment = session.loadedSegmentIndex == currentDanmakuSegment
        val currentIds = currentItems.mapTo(HashSet(currentItems.size)) { it.id }
        if (sameSource && sameSegment && boundDanmakuIds.all { it in currentIds }) {
            // 同分段增量（如待合并弹幕进入对应分段）只追加，不重置正在飞行的条目。
            session.append(currentItems)
            boundDanmakuIds = currentIds
        } else {
            if (!sameSource && boundDanmakuCid != 0L) session.clear()
            session.loadSegment(currentDanmakuSegment, currentItems)
            boundDanmakuCid = uiState.selectedCid
            boundDanmakuIds = currentIds
        }
    }
    LaunchedEffect(danmakuConfig) {
        session.updateConfig(danmakuConfig)
    }

    val isPlaying = playerState.isPlayingState()
    val isBuffering = playerState.isBufferingState()
    val reduceMotion = rememberReduceMotion()
    val playerMotion = MotionScheme.standard()
    val controlsFadeSpec: FiniteAnimationSpec<Float> =
        if (reduceMotion) BilumeMotion.reducedFade() else playerMotion.fastEffectsSpec()
    val durationMs = playerState.durationOrZero(engine.durationMs)
    var firstFrameSeen by remember(uiState.selectedCid) { mutableStateOf(false) }
    val firstFrameAvailable = playerFirstFrameAvailable(playerState)
    LaunchedEffect(uiState.selectedCid, firstFrameAvailable) {
        if (firstFrameAvailable) firstFrameSeen = true
    }
    val showPlayerCover = shouldShowPlayerCover(playerState, firstFrameSeen, inPip)

    var interactionTick by remember { mutableIntStateOf(0) }
    val resetHide: () -> Unit = { interactionTick++ }
    val gestureHud = remember { mutableStateOf<GestureHud?>(null) }
    val dragPreview = remember { mutableStateOf<SeekPreview?>(null) }
    var sliderDragging by remember { mutableStateOf(false) }
    var gestureDragging by remember { mutableStateOf(false) }
    var controlsFocusActive by remember { mutableStateOf(false) }
    val controlsHover = remember { MutableInteractionSource() }
    val hoveringControls by controlsHover.collectIsHoveredAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showKeyboardShortcuts by remember { mutableStateOf(false) }
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    var playerWidthPx by remember { mutableIntStateOf(0) }
    var playerHeightPx by remember { mutableIntStateOf(0) }

    val focusRequester = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current.inputMode
    val accessibilityManager = remember(context) {
        context.getSystemService(AndroidAccessibilityManager::class.java)
    }
    var touchExplorationActive by remember {
        mutableStateOf(accessibilityManager?.isTouchExplorationEnabled == true)
    }
    DisposableEffect(accessibilityManager) {
        val manager = accessibilityManager ?: return@DisposableEffect onDispose {}
        val listener = AndroidAccessibilityManager.TouchExplorationStateChangeListener { enabled ->
            touchExplorationActive = enabled
        }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }

    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    var volume by remember { mutableFloatStateOf(1f) }
    var volumeBeforeMute by remember { mutableFloatStateOf(0.5f) }
    LaunchedEffect(audioManager) {
        volume = readSystemVolume(audioManager)
        engine.setVolume(volume)
    }
    val setPlayerVolume: (Float) -> Unit = { value ->
        val clamped = value.coerceIn(0f, 1f)
        volume = clamped
        writeSystemVolume(audioManager, clamped)
        engine.setVolume(clamped)
        if (clamped > 0f) volumeBeforeMute = clamped
    }

    val currentActions by rememberUpdatedState(actions)
    val currentControlsVisible by rememberUpdatedState(controlsVisible)
    val currentOnControlsVisibleChange by rememberUpdatedState(onControlsVisibleChange)
    val currentLocked by rememberUpdatedState(locked)
    val currentInPip by rememberUpdatedState(inPip)
    val currentPlayerState by rememberUpdatedState(playerState)
    val currentResetHide by rememberUpdatedState(resetHide)
    val currentOnToggleFullscreen by rememberUpdatedState(onToggleFullscreen)
    val currentVerticalPageScroll by rememberUpdatedState(onVerticalPageScroll)
    val currentSetPlayerVolume by rememberUpdatedState(setPlayerVolume)
    val currentIsFullscreen by rememberUpdatedState(isFullscreen)
    val currentVolume by rememberUpdatedState(volume)
    val currentGesturesEnabled by rememberUpdatedState(uiState.gesturesEnabled)

    fun seekRelative(deltaMs: Long): Boolean {
        val duration = currentPlayerState.durationOrZero(engine.durationMs)
        if (duration <= 0L) return false
        val target = (engine.currentPositionMs().coerceAtLeast(0L) + deltaMs).coerceIn(0L, duration)
        currentResetHide()
        currentActions.onSeek(target)
        return true
    }

    fun seekToPercent(percent: Int): Boolean {
        val duration = currentPlayerState.durationOrZero(engine.durationMs)
        if (duration <= 0L) return false
        val target = (duration * percent / 100L).coerceIn(0L, duration)
        currentResetHide()
        currentActions.onSeek(target)
        return true
    }

    val handlePlaybackKey: (KeyEvent) -> Boolean = { event ->
        val focusInsideControls = controlsFocusActive
        val keyIsContextualFocusKey = event.key == Key.Spacebar ||
            event.key == Key.DirectionLeft ||
            event.key == Key.DirectionRight ||
            event.key == Key.DirectionUp ||
            event.key == Key.DirectionDown
        if (event.type != KeyEventType.KeyDown ||
            currentLocked ||
            inPip ||
            menuOpen ||
            showSpeedSheet ||
            showQualitySheet ||
            showSubtitleSheet ||
            showKeyboardShortcuts ||
            (focusInsideControls && keyIsContextualFocusKey)
        ) {
            false
        } else {
            val code = event.key.toPlaybackKeyCode()
            val action = code?.let {
                playbackKeyAction(it, isRepeat = event.nativeKeyEvent.repeatCount > 0)
            }
            if (action != null && !currentControlsVisible) {
                // Hardware-key playback input reveals chrome first; Tab can then enter the controls.
                currentOnControlsVisibleChange(true)
            }
            when (action) {
                null -> false
                PlaybackKeyAction.TogglePlayPause -> {
                    currentResetHide()
                    currentActions.onTogglePlayPause()
                    true
                }
                PlaybackKeyAction.SeekBackward5s -> seekRelative(-5_000L)
                PlaybackKeyAction.SeekForward5s -> seekRelative(5_000L)
                PlaybackKeyAction.SeekBackward10s -> seekRelative(-10_000L)
                PlaybackKeyAction.SeekForward10s -> seekRelative(10_000L)
                PlaybackKeyAction.ToggleFullscreen -> {
                    currentResetHide()
                    currentOnToggleFullscreen()
                    true
                }
                PlaybackKeyAction.Replay -> {
                    currentResetHide()
                    val state = currentPlayerState
                    if (state is PlayerState.Ended) {
                        currentActions.onReplay()
                    } else {
                        currentActions.onSeek(0L)
                        if (state is PlayerState.Ready && !state.isPlaying) {
                            currentActions.onTogglePlayPause()
                        }
                    }
                    true
                }
                is PlaybackKeyAction.SeekPercent -> seekToPercent(action.percent)
            }
        }
    }

    val panelOpen = showSpeedSheet || showQualitySheet || showSubtitleSheet || showKeyboardShortcuts
    val anyHoldRequest = locked ||
        inPip ||
        menuOpen ||
        panelOpen ||
        externalControlsHold ||
        sliderDragging ||
        gestureDragging ||
        controlsFocusActive ||
        hoveringControls ||
        touchExplorationActive
    val composeAccessibilityManager = LocalAccessibilityManager.current
    LaunchedEffect(
        controlsVisible,
        isPlaying,
        isBuffering,
        anyHoldRequest,
        interactionTick,
        inputMode,
        composeAccessibilityManager,
    ) {
        if (inPip) {
            if (controlsVisible) onControlsVisibleChange(false)
            return@LaunchedEffect
        }
        if (!shouldAutoHidePlayerControls(controlsVisible, isPlaying, isBuffering, anyHoldRequest)) {
            return@LaunchedEffect
        }
        val baseTimeout = if (inputMode == InputMode.Keyboard) {
            KEYBOARD_CONTROLS_AUTO_HIDE_MS
        } else {
            TOUCH_CONTROLS_AUTO_HIDE_MS
        }
        val timeout = composeAccessibilityManager?.calculateRecommendedTimeoutMillis(
            baseTimeout,
            false,
            false,
            true,
        ) ?: baseTimeout
        delay(timeout)
        onControlsVisibleChange(false)
    }

    LaunchedEffect(controlsVisible, inputMode) {
        if (!controlsVisible && controlsFocusActive && inputMode == InputMode.Keyboard) {
            try {
                focusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // The player root may be temporarily unavailable while the layout changes.
            }
        }
    }

    val playerWidthDp = with(density) { playerWidthPx.toDp().value }
    val fontScale = density.fontScale
    val barMetrics = rememberPlayerBarMetrics(
        playerWidthDp = playerWidthDp,
        fontScale = fontScale,
        speed = uiState.speed,
        durationMs = durationMs,
    )

    Box(
        modifier = modifier
            .background(BilumeFixedColors.PlayerBackground)
            .onSizeChanged { size ->
                playerWidthPx = size.width
                playerHeightPx = size.height
            }
            .bilumeInitialFocus(focusRequester)
            .onPreviewKeyEvent { event -> handlePlaybackKey(event) }
            .semantics { contentDescription = "播放器" }
            .bilumeFocusBorder(MaterialTheme.shapes.small)
            .onFocusChanged { focusState ->
                // ActiveParent means a descendant control owns focus; the player surface itself
                // remains shortcut-only and does not count as a visible-chrome hold request.
                controlsFocusActive = focusState.hasFocus && !focusState.isFocused
            }
            .focusable()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var lastMousePos: Offset? = null
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull()
                        if (change?.type != PointerType.Mouse || currentLocked || currentInPip) continue
                        when (event.type) {
                            PointerEventType.Move -> {
                                if (change.position == lastMousePos) continue
                                lastMousePos = change.position
                                if (!currentControlsVisible) currentOnControlsVisibleChange(true)
                                currentResetHide()
                            }
                            PointerEventType.Exit -> {
                                lastMousePos = null
                                val state = currentPlayerState
                                if (state.isPlayingState() &&
                                    !state.isBufferingState() &&
                                    !menuOpen &&
                                    !sliderDragging &&
                                    !gestureDragging &&
                                    dragPreview.value == null
                                ) {
                                    currentOnControlsVisibleChange(false)
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            },
    ) {
        BilumeVideoSurface(
            engine = engine,
            modifier = Modifier.matchParentSize(),
        )

        if (!inPip) {
            AnimatedVisibility(
                visible = showPlayerCover,
                enter = fadeIn(animationSpec = controlsFadeSpec),
                exit = fadeOut(animationSpec = controlsFadeSpec),
            ) {
                PlayerCoverPlaceholder(
                    coverUrl = coverUrl,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            PlayerScrims(
                visible = controlsVisible && !locked,
                topBarHeightPx = topBarHeightPx,
                bottomBarHeightPx = bottomBarHeightPx,
                playerHeightPx = playerHeightPx,
                fadeSpec = controlsFadeSpec,
                modifier = Modifier.matchParentSize(),
            )

            if (danmakuConfig.enabled) {
                val reserve = if (subtitleState.enabled) with(density) { 72.dp.toPx() } else 0f
                DanmakuOverlay(
                    session = session,
                    clock = danmakuClock,
                    config = danmakuConfig,
                    modifier = Modifier
                        .matchParentSize()
                        .clearAndSetSemantics {},
                    bottomReservePx = reserve,
                )
            }

            if (subtitleState.enabled && subtitleState.cues.isNotEmpty()) {
                SubtitleOverlay(
                    state = subtitleState,
                    positionMs = positionMs,
                    fontScale = uiState.subtitleFontScale,
                    backgroundOpacity = uiState.subtitleBackgroundOpacity,
                    atTop = uiState.subtitleAtTop,
                    modifier = Modifier.matchParentSize(),
                )
            }

            // Axis-locked gesture layer. Horizontal drags seek. On the compact page vertical drags
            // are offered to the active content page first; elsewhere they adjust brightness/volume.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (!locked) {
                            Modifier
                                .pointerInput(Unit) {
                                    var longPressActive = false
                                    detectTapGestures(
                                        onDoubleTap = { offset ->
                                            if (currentLocked || !currentGesturesEnabled) return@detectTapGestures
                                            val width = size.width.coerceAtLeast(1)
                                            val duration = currentPlayerState.durationOrZero(engine.durationMs)
                                            val current = engine.currentPositionMs().coerceAtLeast(0L)
                                            val delta = when {
                                                offset.x < width / 3f -> -DOUBLE_TAP_SEEK_MS
                                                offset.x > width * 2f / 3f -> DOUBLE_TAP_SEEK_MS
                                                else -> 0L
                                            }
                                            if (delta != 0L) {
                                                currentActions.onSeek((current + delta).coerceIn(0L, max(0L, duration)))
                                            } else {
                                                currentActions.onTogglePlayPause()
                                            }
                                        },
                                        onLongPress = {
                                            if (!currentLocked && currentGesturesEnabled) {
                                                longPressActive = true
                                                currentActions.onBeginTemporarySpeed()
                                            }
                                        },
                                        onPress = {
                                            longPressActive = false
                                            tryAwaitRelease()
                                            if (longPressActive) {
                                                longPressActive = false
                                                currentActions.onEndTemporarySpeed()
                                            }
                                        },
                                        onTap = {
                                            if (!currentLocked) {
                                                currentOnControlsVisibleChange(!currentControlsVisible)
                                                currentResetHide()
                                            }
                                        },
                                    )
                                }
                                .pointerInput(uiState.gesturesEnabled, locked) {
                                    val window = activity?.window
                                    var axis = GESTURE_AXIS_UNDECIDED
                                    var startPosition = 0L
                                    var totalX = 0f
                                    var totalY = 0f
                                    var verticalAdjustTotalY = 0f
                                    var previewTarget: Long? = null
                                    var verticalMode = 0
                                    var verticalStartValue = 0.5f
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            axis = GESTURE_AXIS_UNDECIDED
                                            startPosition = engine.currentPositionMs().coerceAtLeast(0L)
                                            totalX = 0f
                                            totalY = 0f
                                            verticalAdjustTotalY = 0f
                                            if (!currentGesturesEnabled) return@detectDragGestures
                                            previewTarget = startPosition
                                            verticalMode = if (offset.x < size.width / 2f) 1 else 2
                                            verticalStartValue = if (verticalMode == 1) {
                                                window?.attributes?.screenBrightness
                                                    ?.takeIf { it >= 0f }
                                                    ?: readSystemBrightness(context)
                                            } else {
                                                currentVolume
                                            }
                                            gestureDragging = true
                                            currentResetHide()
                                        },
                                        onDrag = { change, dragAmount ->
                                            totalX += dragAmount.x
                                            totalY += dragAmount.y
                                            if (!currentGesturesEnabled) {
                                                if (axis == GESTURE_AXIS_UNDECIDED &&
                                                    max(abs(totalX), abs(totalY)) >= 8f
                                                ) {
                                                    axis = if (abs(totalX) >= abs(totalY)) {
                                                        GESTURE_AXIS_HORIZONTAL
                                                    } else {
                                                        GESTURE_AXIS_VERTICAL
                                                    }
                                                }
                                                if (axis == GESTURE_AXIS_VERTICAL && !currentIsFullscreen) {
                                                    val handedToPage = currentVerticalPageScroll?.invoke(dragAmount.y) == true
                                                    if (handedToPage) change.consume()
                                                }
                                                return@detectDragGestures
                                            }
                                            if (axis == GESTURE_AXIS_UNDECIDED &&
                                                max(abs(totalX), abs(totalY)) >= 8f
                                            ) {
                                                axis = if (abs(totalX) >= abs(totalY)) {
                                                    GESTURE_AXIS_HORIZONTAL
                                                } else {
                                                    GESTURE_AXIS_VERTICAL
                                                }
                                            }
                                            if (axis == GESTURE_AXIS_UNDECIDED) {
                                                change.consume()
                                                return@detectDragGestures
                                            }
                                            if (axis == GESTURE_AXIS_HORIZONTAL) {
                                                val width = size.width.coerceAtLeast(1).toFloat()
                                                val duration = currentPlayerState.durationOrZero(engine.durationMs)
                                                val delta = (totalX / width * SEEK_DRAG_WINDOW_MS).toLong()
                                                val target = (startPosition + delta).coerceIn(0L, max(0L, duration))
                                                previewTarget = target
                                                dragPreview.value = SeekPreview(target, duration)
                                            } else {
                                                val pageScroll = currentVerticalPageScroll
                                                val handedToPage = pageScroll != null &&
                                                    !currentIsFullscreen &&
                                                    pageScroll(dragAmount.y)
                                                if (!handedToPage) {
                                                    verticalAdjustTotalY += dragAmount.y
                                                    val height = size.height.coerceAtLeast(1).toFloat()
                                                    val value = (verticalStartValue - verticalAdjustTotalY / height).coerceIn(0f, 1f)
                                                    if (verticalMode == 1) {
                                                        try {
                                                            val attrs = window?.attributes
                                                            if (attrs != null) {
                                                                attrs.screenBrightness = value
                                                                window.attributes = attrs
                                                            }
                                                        } catch (_: Throwable) {
                                                            // Window brightness is not available on every host.
                                                        }
                                                        gestureHud.value = GestureHud.Brightness(value)
                                                    } else {
                                                        currentSetPlayerVolume(value)
                                                        gestureHud.value = GestureHud.Volume(value)
                                                    }
                                                }
                                            }
                                            change.consume()
                                        },
                                        onDragEnd = {
                                            if (axis == GESTURE_AXIS_HORIZONTAL) {
                                                previewTarget?.let { currentActions.onSeek(it) }
                                            }
                                            previewTarget = null
                                            dragPreview.value = null
                                            gestureHud.value = null
                                            gestureDragging = false
                                            currentResetHide()
                                        },
                                        onDragCancel = {
                                            previewTarget = null
                                            dragPreview.value = null
                                            gestureHud.value = null
                                            gestureDragging = false
                                        },
                                    )
                                }
                        } else {
                            Modifier
                        },
                    ),
            )

            GestureFeedback(
                hud = gestureHud,
                preview = dragPreview,
                modifier = Modifier.align(Alignment.Center),
            )

            if (locked) {
                if (playerState !is PlayerState.Error && playerState !is PlayerState.Ended && !isBuffering) {
                    PlayerPillButton(
                        text = "解锁",
                        onClick = { onLockedChange(false) },
                        icon = BilumeIcons.Lock,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(8.dp)
                            .hoverable(controlsHover),
                    )
                }
            } else {
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(controlsFadeSpec),
                    exit = fadeOut(controlsFadeSpec),
                    modifier = Modifier.matchParentSize(),
                ) {
                    MaterialTheme(
                        colorScheme = MaterialTheme.colorScheme,
                        motionScheme = playerMotion,
                        shapes = MaterialTheme.shapes,
                        typography = MaterialTheme.typography,
                    ) {
                        CompositionLocalProvider(LocalContentColor provides BilumeFixedColors.PlayerChrome) {
                            Box(Modifier.fillMaxSize()) {
                                PlayerTopBar(
                                    title = playerTitle(uiState),
                                    danmakuEnabled = uiState.danmakuEnabled,
                                    quality = uiState.selectedQuality,
                                    marksAvailable = uiState.timelineMarks.isNotEmpty(),
                                    isFullscreen = isFullscreen,
                                    showSystemStatus = isFullscreen && controlsVisible && !inPip && !locked,
                                    compactControls = barMetrics.compactControls,
                                    inlineSpeed = barMetrics.inlineSpeed,
                                    speed = uiState.speed,
                                    temporarySpeed = uiState.temporarySpeed,
                                    volume = volume,
                                    actions = actions,
                                    onToggleDanmaku = {
                                        resetHide()
                                        actions.onToggleDanmaku()
                                    },
                                    onOpenQuality = {
                                        resetHide()
                                        showQualitySheet = true
                                    },
                                    onOpenSubtitleSettings = {
                                        resetHide()
                                        showSubtitleSheet = true
                                    },
                                    onOpenSpeedSheet = {
                                        resetHide()
                                        showSpeedSheet = true
                                    },
                                    onOpenKeyboardShortcuts = {
                                        resetHide()
                                        showKeyboardShortcuts = true
                                    },
                                    onToggleVolume = {
                                        resetHide()
                                        if (volume <= 0.01f) {
                                            setPlayerVolume(volumeBeforeMute.coerceAtLeast(0.2f))
                                        } else {
                                            setPlayerVolume(0f)
                                        }
                                    },
                                    onLock = {
                                        resetHide()
                                        onLockedChange(true)
                                    },
                                    onResetHide = resetHide,
                                    onMenuOpenChange = { menuOpen = it },
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .hoverable(controlsHover)
                                        .onSizeChanged { topBarHeightPx = it.height },
                                )

                                if (inputMode != InputMode.Keyboard &&
                                    !isBuffering &&
                                    playerState !is PlayerState.Error &&
                                    playerState !is PlayerState.Ended
                                ) {
                                    val playInteraction = remember { MutableInteractionSource() }
                                    val pressed by playInteraction.collectIsPressedAsState()
                                    val pressProgress = animateFloatAsState(
                                        targetValue = if (pressed && !reduceMotion) 1f else 0f,
                                        animationSpec = if (reduceMotion) {
                                            snap()
                                        } else {
                                            playerMotion.fastSpatialSpec<Float>()
                                        },
                                        label = "playerMainButtonPress",
                                    )
                                    val pressShape = remember {
                                        val rest = PolygonShape.regularPolygon(4, CornerRounding.fraction(0.5f))
                                        val pressedShape = PolygonShape.regularPolygon(4, CornerRounding.fraction(0.25f))
                                        rest.transform { rotate(45f) }
                                        pressedShape.transform { rotate(45f) }
                                        MorphPolygonShape(
                                            start = rest,
                                            end = pressedShape,
                                            progress = { pressProgress.value },
                                        )
                                    }
                                    FilledIconButton(
                                        onClick = {
                                            resetHide()
                                            actions.onTogglePlayPause()
                                        },
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(64.dp)
                                            .hoverable(controlsHover)
                                            .graphicsLayer {
                                                val scale = 1f - 0.08f * pressProgress.value
                                                scaleX = scale
                                                scaleY = scale
                                            }
                                            .bilumeFocusBorder(pressShape),
                                        shape = pressShape,
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = BilumeFixedColors.PlayerControlContainer,
                                            contentColor = BilumeFixedColors.PlayerChrome,
                                        ),
                                        interactionSource = playInteraction,
                                    ) {
                                        BilumeIcon(
                                            icon = if (isPlaying) BilumeIcons.Pause else BilumeIcons.PlayArrow,
                                            contentDescription = if (isPlaying) "暂停" else "播放",
                                            size = 36.dp,
                                            tint = BilumeFixedColors.PlayerChrome,
                                        )
                                    }
                                }

                                PlayerBottomBar(
                                    positionMs = positionMs,
                                    playerState = playerState,
                                    durationMs = durationMs,
                                    marks = uiState.timelineMarks,
                                    speed = uiState.speed,
                                    temporarySpeed = uiState.temporarySpeed,
                                    volume = volume,
                                    isFullscreen = isFullscreen,
                                    compactControls = barMetrics.compactControls,
                                    inlineSpeed = barMetrics.inlineSpeed,
                                    actions = actions,
                                    onToggleFullscreen = {
                                        resetHide()
                                        onToggleFullscreen()
                                    },
                                    onOpenSpeedSheet = {
                                        resetHide()
                                        showSpeedSheet = true
                                    },
                                    onToggleVolume = {
                                        resetHide()
                                        if (volume <= 0.01f) {
                                            setPlayerVolume(volumeBeforeMute.coerceAtLeast(0.2f))
                                        } else {
                                            setPlayerVolume(0f)
                                        }
                                    },
                                    onLock = {
                                        resetHide()
                                        onLockedChange(true)
                                    },
                                    onDragHoldChange = { sliderDragging = it },
                                    onResetHide = resetHide,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .hoverable(controlsHover)
                                        .onSizeChanged { bottomBarHeightPx = it.height },
                                )
                            }
                        }
                    }
                }
            }

            // Error and ended states sit above chrome so they are never covered by the auto-hiding bar.
            if (playerState is PlayerState.Error) {
                PlayerErrorOverlay(
                    state = playerState,
                    actions = actions,
                    modifier = Modifier.matchParentSize(),
                )
            } else if (playerState is PlayerState.Ended) {
                PlayerEndedOverlay(
                    actions = actions,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (isBuffering) {
                CircularWavyProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(48.dp),
                    color = BilumeFixedColors.PlayerChrome,
                    trackColor = BilumeFixedColors.PlayerChrome.copy(alpha = 0.24f),
                )
            }

            if (skippableMark != null && !locked) {
                val skipBottomPadding = if (controlsVisible) {
                    with(density) { bottomBarHeightPx.toDp() } + 12.dp
                } else {
                    16.dp
                }
                PlayerPillButton(
                    text = "跳过 ${skippableMark.label.ifBlank { "片段" }}",
                    onClick = { actions.onSkipMark(skippableMark) },
                    icon = BilumeIcons.SkipNext,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = skipBottomPadding)
                        .then(if (isFullscreen) Modifier.navigationBarsPadding() else Modifier),
                )
            }
        }
    }

    if (showSpeedSheet) {
        VideoSpeedSheet(
            currentSpeed = uiState.speed,
            onSpeedChange = { speed -> currentActions.onSelectSpeed(speed) },
            onDismiss = { showSpeedSheet = false },
            isWide = panelsWide,
        )
    }
    if (showQualitySheet) {
        VideoQualitySheet(
            currentQuality = uiState.selectedQuality,
            currentCodec = uiState.codecPreference,
            isLoggedIn = uiState.isLoggedIn,
            onSelectQuality = { quality -> currentActions.onSelectQuality(quality) },
            onSelectCodec = { codec -> currentActions.onSelectCodec(codec) },
            onDismiss = { showQualitySheet = false },
            onLogin = currentActions.onLogin,
            isWide = panelsWide,
        )
    }
    if (showSubtitleSheet) {
        VideoSubtitleSheet(
            enabled = uiState.subtitlesEnabled,
            tracks = uiState.subtitleTracks,
            selectedLan = uiState.selectedSubtitleLan,
            fontScale = uiState.subtitleFontScale,
            atTop = uiState.subtitleAtTop,
            onToggleEnabled = { currentActions.onToggleSubtitles() },
            onSelectTrack = { lan -> currentActions.onSelectSubtitle(lan) },
            onFontScaleChange = { scale -> currentActions.onSubtitleFontScaleChange(scale) },
            onPositionChange = { atTop -> currentActions.onSubtitlePositionChange(atTop) },
            onDismiss = { showSubtitleSheet = false },
            isWide = panelsWide,
        )
    }
    if (showKeyboardShortcuts) {
        KeyboardShortcutHelpSheet(
            onDismiss = { showKeyboardShortcuts = false },
            isWide = panelsWide,
        )
    }
}

/**
 * Top and bottom chrome gradients. Kept below danmaku and subtitles so the scrim never dims
 * flying comments or captions; controls rely on their own containers for contrast.
 */
@Composable
private fun PlayerCoverPlaceholder(
    coverUrl: String?,
    modifier: Modifier = Modifier,
) {
    Box(modifier.background(BilumeFixedColors.PlayerBackground)) {
        val normalized = remember(coverUrl) { BiliImageUrl.normalize(coverUrl) }
        var retryOriginal by remember(coverUrl) { mutableStateOf(false) }
        var failed by remember(coverUrl) { mutableStateOf(false) }
        if (normalized != null && !failed) {
            val original = remember(normalized) { BiliImageUrl.original(normalized) ?: normalized }
            val model = remember(normalized, retryOriginal) {
                if (retryOriginal) {
                    original
                } else {
                    BiliImageUrl.cover(normalized, 720) ?: original
                }
            }
            AsyncImage(
                model = model,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onState = { state ->
                    when (state) {
                        is AsyncImagePainter.State.Success -> Unit
                        is AsyncImagePainter.State.Error -> {
                            if (!retryOriginal && model != original) {
                                retryOriginal = true
                            } else {
                                failed = true
                            }
                        }
                        else -> Unit
                    }
                },
            )
        }
    }
}

@Composable
private fun PlayerScrims(
    visible: Boolean,
    topBarHeightPx: Int,
    bottomBarHeightPx: Int,
    playerHeightPx: Int,
    fadeSpec: FiniteAnimationSpec<Float>,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(fadeSpec),
        exit = fadeOut(fadeSpec),
        modifier = modifier,
    ) {
        val density = LocalDensity.current
        Box(Modifier.fillMaxSize()) {
            val rawTopScrimHeight = with(density) { topBarHeightPx.toDp() + 16.dp }
            val rawBottomScrimHeight = with(density) { bottomBarHeightPx.toDp() + 16.dp }
            val playerHeightDp = with(density) { playerHeightPx.toDp() }
            val scrimTotal = rawTopScrimHeight + rawBottomScrimHeight
            val scrimScale = if (playerHeightDp > 0.dp && scrimTotal > playerHeightDp * 0.8f) {
                (playerHeightDp * 0.8f / scrimTotal).coerceIn(0f, 1f)
            } else {
                1f
            }
            val topScrimHeight = rawTopScrimHeight * scrimScale
            val bottomScrimHeight = rawBottomScrimHeight * scrimScale
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(topScrimHeight)
                    .background(
                        Brush.verticalGradient(
                            0f to BilumeFixedColors.PlayerScrim,
                            1f to Color.Transparent,
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(bottomScrimHeight)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to BilumeFixedColors.PlayerScrim,
                        ),
                    ),
            )
        }
    }
}

/** Player chrome hides only while playback is actually running and nothing holds it open. */
internal fun shouldAutoHidePlayerControls(
    controlsVisible: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    anyHoldRequest: Boolean,
): Boolean = controlsVisible && isPlaying && !isBuffering && !anyHoldRequest

internal data class KeyboardShortcutHelpRow(val keys: String, val action: String)

private val PlaybackKeyCode.helpLabel: String
    get() = when (this) {
        PlaybackKeyCode.Space -> "空格"
        PlaybackKeyCode.Left -> "←"
        PlaybackKeyCode.Right -> "→"
        PlaybackKeyCode.Digit0 -> "0"
        PlaybackKeyCode.Digit1 -> "1"
        PlaybackKeyCode.Digit2 -> "2"
        PlaybackKeyCode.Digit3 -> "3"
        PlaybackKeyCode.Digit4 -> "4"
        PlaybackKeyCode.Digit5 -> "5"
        PlaybackKeyCode.Digit6 -> "6"
        PlaybackKeyCode.Digit7 -> "7"
        PlaybackKeyCode.Digit8 -> "8"
        PlaybackKeyCode.Digit9 -> "9"
        else -> name
    }

/** Shortcut help rows derived from the same key map that drives playback input. */
internal fun keyboardShortcutHelpRows(): List<KeyboardShortcutHelpRow> {
    val codes = PlaybackKeyCode.entries
    val byAction = codes.groupBy { playbackKeyAction(it) }
    fun keysFor(action: PlaybackKeyAction): String =
        byAction[action].orEmpty().joinToString(" / ") { it.helpLabel }

    val percentActions = codes.mapNotNull { playbackKeyAction(it) as? PlaybackKeyAction.SeekPercent }
    val percentKeys = codes.filter { playbackKeyAction(it) is PlaybackKeyAction.SeekPercent }
    return buildList {
        add(KeyboardShortcutHelpRow(keysFor(PlaybackKeyAction.TogglePlayPause), "播放 / 暂停"))
        add(KeyboardShortcutHelpRow(keysFor(PlaybackKeyAction.SeekBackward5s), "后退 5 秒"))
        add(KeyboardShortcutHelpRow(keysFor(PlaybackKeyAction.SeekForward5s), "前进 5 秒"))
        add(KeyboardShortcutHelpRow(keysFor(PlaybackKeyAction.SeekBackward10s), "后退 10 秒"))
        add(KeyboardShortcutHelpRow(keysFor(PlaybackKeyAction.SeekForward10s), "前进 10 秒"))
        add(KeyboardShortcutHelpRow(keysFor(PlaybackKeyAction.ToggleFullscreen), "全屏 / 退出全屏"))
        add(KeyboardShortcutHelpRow(keysFor(PlaybackKeyAction.Replay), "从头重播"))
        if (percentActions.isNotEmpty() && percentKeys.isNotEmpty()) {
            val minPercent = percentActions.minOf { it.percent }
            val maxPercent = percentActions.maxOf { it.percent }
            add(
                KeyboardShortcutHelpRow(
                    keys = "${percentKeys.first().helpLabel}–${percentKeys.last().helpLabel}",
                    action = "跳转到 $minPercent%–$maxPercent%",
                ),
            )
        }
    }
}

@Composable
private fun KeyboardShortcutHelpSheet(
    onDismiss: () -> Unit,
    isWide: Boolean,
) {
    BilumePaneSheet(
        isWide = isWide,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "键盘快捷键",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                BilumeIconButton(
                    icon = BilumeIcons.Close,
                    contentDescription = "关闭键盘快捷键",
                    onClick = onDismiss,
                )
            }
            keyboardShortcutHelpRows().forEach { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = row.keys,
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(0.38f),
                    )
                    Text(
                        text = row.action,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(0.62f)
                            .padding(start = 12.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private fun playerTitle(uiState: VideoUiState): String {
    val detail = uiState.detail ?: return "视频"
    val page = detail.pages.firstOrNull { it.cid == uiState.selectedCid }
    return if (page != null && detail.pages.size > 1) {
        "${detail.title} P${page.page}"
    } else {
        detail.title
    }
}

private fun readSystemBrightness(context: Context): Float = runCatching {
    Settings.System.getInt(
        context.contentResolver,
        Settings.System.SCREEN_BRIGHTNESS,
        128,
    ) / 255f
}.getOrDefault(0.5f).coerceIn(0f, 1f)

private fun readSystemVolume(audioManager: AudioManager?): Float {
    if (audioManager == null) return 1f
    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    return (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) / maxVolume.toFloat()).coerceIn(0f, 1f)
}

private fun writeSystemVolume(audioManager: AudioManager?, value: Float) {
    if (audioManager == null) return
    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val index = (value.coerceIn(0f, 1f) * maxVolume).toInt().coerceIn(0, maxVolume)
    runCatching {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0)
    }
}

@Composable
private fun PlayerTopBar(
    title: String,
    danmakuEnabled: Boolean,
    quality: VideoQuality,
    marksAvailable: Boolean,
    isFullscreen: Boolean,
    showSystemStatus: Boolean,
    compactControls: Boolean,
    inlineSpeed: Boolean,
    speed: Float,
    temporarySpeed: Boolean,
    volume: Float,
    actions: PlayerActions,
    onToggleDanmaku: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenSubtitleSettings: () -> Unit,
    onOpenSpeedSheet: () -> Unit,
    onOpenKeyboardShortcuts: () -> Unit,
    onToggleVolume: () -> Unit,
    onLock: () -> Unit,
    onResetHide: () -> Unit,
    onMenuOpenChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var moreExpanded by remember { mutableStateOf(false) }
    val closeMenu = {
        moreExpanded = false
        onMenuOpenChange(false)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isFullscreen) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerIconButton(
            icon = BilumeIcons.ArrowBack,
            contentDescription = "返回",
            onClick = {
                onResetHide()
                actions.onBack()
            },
        )
        val hideTitleForStatus = showSystemStatus && LocalConfiguration.current.screenWidthDp < 600
        if (hideTitleForStatus) {
            Spacer(modifier = Modifier.weight(1f))
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = BilumeFixedColors.PlayerChrome,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
            )
        }
        if (showSystemStatus) {
            PlayerSystemStatusCapsule(
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        PlayerTextButton(
            text = qualityLabel(quality),
            description = "画质设置，当前 ${qualityLabel(quality)}",
            onClick = {
                onResetHide()
                onOpenQuality()
            },
            compact = true,
        )
        PlayerIconButton(
            icon = BilumeIcons.Chat,
            contentDescription = if (danmakuEnabled) "关闭弹幕" else "开启弹幕",
            onClick = onToggleDanmaku,
            compact = true,
        )
        Box {
            PlayerIconButton(
                icon = BilumeIcons.MoreVert,
                contentDescription = "更多",
                onClick = {
                    onResetHide()
                    moreExpanded = true
                    onMenuOpenChange(true)
                },
                compact = true,
            )
            DropdownMenu(
                expanded = moreExpanded,
                onDismissRequest = closeMenu,
            ) {
                if (compactControls && !inlineSpeed) {
                    DropdownMenuItem(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .bilumeFocusBorder(MaterialTheme.shapes.small),
                        text = {
                            Text(
                                if (temporarySpeed) {
                                    "倍速 ${formatSpeed(MAX_PLAYBACK_SPEED)}"
                                } else {
                                    "倍速 ${formatSpeed(speed)}"
                                },
                            )
                        },
                        leadingIcon = { BilumeIcon(BilumeIcons.Speed, contentDescription = null) },
                        onClick = {
                            closeMenu()
                            onResetHide()
                            onOpenSpeedSheet()
                        },
                    )
                }
                if (compactControls) {
                    DropdownMenuItem(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .bilumeFocusBorder(MaterialTheme.shapes.small),
                        text = { Text(if (volume <= 0.01f) "取消静音" else "静音") },
                        leadingIcon = {
                            BilumeIcon(
                                if (volume <= 0.01f) BilumeIcons.VolumeOff else BilumeIcons.VolumeUp,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            closeMenu()
                            onToggleVolume()
                        },
                    )
                    DropdownMenuItem(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .bilumeFocusBorder(MaterialTheme.shapes.small),
                        text = { Text("锁定屏幕") },
                        leadingIcon = { BilumeIcon(BilumeIcons.Lock, contentDescription = null) },
                        onClick = {
                            closeMenu()
                            onLock()
                        },
                    )
                }
                DropdownMenuItem(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.small),
                    text = { Text("字幕设置") },
                    leadingIcon = { BilumeIcon(BilumeIcons.Subtitles, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        onOpenSubtitleSettings()
                    },
                )
                DropdownMenuItem(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.small),
                    text = { Text("弹幕设置") },
                    leadingIcon = { BilumeIcon(BilumeIcons.Tune, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        actions.onOpenDanmakuSettings()
                    },
                )
                if (marksAvailable) {
                    DropdownMenuItem(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .bilumeFocusBorder(MaterialTheme.shapes.small),
                        text = { Text("章节与空降") },
                        leadingIcon = { BilumeIcon(BilumeIcons.History, contentDescription = null) },
                        onClick = {
                            closeMenu()
                            actions.onOpenChapters()
                        },
                    )
                }
                DropdownMenuItem(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.small),
                    text = { Text("键盘快捷键") },
                    leadingIcon = { BilumeIcon(BilumeIcons.Info, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        onResetHide()
                        onOpenKeyboardShortcuts()
                    },
                )
                DropdownMenuItem(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.small),
                    text = { Text("画中画") },
                    leadingIcon = { BilumeIcon(BilumeIcons.PictureInPicture, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        actions.onEnterPip()
                    },
                )
            }
        }
    }
}

internal enum class PlayerNetworkKind {
    Wifi,
    Cellular,
    Other,
    Offline,
    Unknown,
}

internal data class PlayerBatteryStatus(
    val percent: Int,
    val isCharging: Boolean,
)

internal data class PlayerSystemStatus(
    val timeText: String,
    val network: PlayerNetworkKind,
    val battery: PlayerBatteryStatus?,
)

internal fun formatClockTime(hour: Int, minute: Int): String =
    String.format(Locale.ROOT, "%02d:%02d", hour, minute)

/** 距离下一个整分边界的时间，用于分钟计时器。 */
internal fun millisUntilNextMinute(nowMillis: Long): Long =
    (60_000L - Math.floorMod(nowMillis, 60_000L) + 20L).coerceIn(50L, 60_050L)

internal fun networkLabel(kind: PlayerNetworkKind): String = when (kind) {
    PlayerNetworkKind.Wifi -> "Wi-Fi"
    PlayerNetworkKind.Cellular -> "移动网络"
    PlayerNetworkKind.Other -> "其他"
    PlayerNetworkKind.Offline -> "离线"
    PlayerNetworkKind.Unknown -> ""
}

internal fun formatBatteryStatus(status: PlayerBatteryStatus): String =
    if (status.isCharging) "${status.percent}% 充电" else "${status.percent}%"

internal fun parseBatteryStatus(
    present: Boolean,
    level: Int,
    scale: Int,
    status: Int,
    plugged: Int,
    chargingStatus: Int = BatteryManager.BATTERY_STATUS_CHARGING,
): PlayerBatteryStatus? {
    if (!present || level < 0 || scale <= 0) return null
    val percent = ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
    return PlayerBatteryStatus(
        percent = percent,
        isCharging = status == chargingStatus || plugged != 0,
    )
}

internal fun playerSystemStatusText(status: PlayerSystemStatus): String = buildList {
    if (status.timeText.isNotEmpty()) add(status.timeText)
    networkLabel(status.network).takeIf { it.isNotEmpty() }?.let(::add)
    status.battery?.let { add(formatBatteryStatus(it)) }
}.joinToString(" ")

/** 全屏且控件可见时才显示、注册监听；隐藏后随组合销毁自动清理。 */
@Composable
private fun PlayerSystemStatusCapsule(modifier: Modifier = Modifier) {
    val status = rememberPlayerSystemStatus(enabled = true)
    val description = playerSystemStatusText(status)
    if (description.isEmpty()) return
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(BilumeFixedColors.PlayerControlContainer)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (status.timeText.isNotEmpty()) {
            Text(
                text = status.timeText,
                style = MaterialTheme.typography.labelMediumEmphasized.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = BilumeFixedColors.PlayerChrome,
                maxLines = 1,
                softWrap = false,
            )
        }
        val network = networkLabel(status.network)
        if (network.isNotEmpty()) {
            Text(
                text = network,
                style = MaterialTheme.typography.labelSmallEmphasized,
                color = BilumeFixedColors.PlayerChrome,
                maxLines = 1,
                softWrap = false,
            )
        }
        status.battery?.let { battery ->
            Text(
                text = formatBatteryStatus(battery),
                style = MaterialTheme.typography.labelSmallEmphasized,
                color = BilumeFixedColors.PlayerChrome,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun rememberPlayerSystemStatus(enabled: Boolean): PlayerSystemStatus {
    val context = LocalContext.current
    val timeText by produceState(
        initialValue = if (enabled) currentClockTimeText() else "",
        key1 = enabled,
    ) {
        if (!enabled) {
            value = ""
            return@produceState
        }
        while (true) {
            value = currentClockTimeText()
            delay(millisUntilNextMinute(System.currentTimeMillis()))
        }
    }
    var battery by remember { mutableStateOf<PlayerBatteryStatus?>(null) }
    var networkKind by remember { mutableStateOf(PlayerNetworkKind.Unknown) }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            battery = null
            return@DisposableEffect onDispose {}
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                parseBatteryIntent(intent)?.let { battery = it }
            }
        }
        val sticky = runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.getOrNull()
        battery = parseBatteryIntent(sticky)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            networkKind = PlayerNetworkKind.Unknown
            return@DisposableEffect onDispose {}
        }
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        if (connectivity == null) {
            networkKind = PlayerNetworkKind.Unknown
            return@DisposableEffect onDispose {}
        }
        networkKind = resolveNetworkKind(connectivity)
        val handler = Handler(Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkKind = resolveNetworkKind(connectivity)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                networkKind = resolveNetworkKind(connectivity, networkCapabilities)
            }

            override fun onLost(network: Network) {
                networkKind = resolveNetworkKind(connectivity)
            }

            override fun onUnavailable() {
                networkKind = PlayerNetworkKind.Offline
            }
        }
        var registered = false
        runCatching {
            connectivity.registerDefaultNetworkCallback(callback, handler)
            registered = true
        }
        onDispose {
            if (registered) {
                runCatching { connectivity.unregisterNetworkCallback(callback) }
            }
        }
    }

    return PlayerSystemStatus(
        timeText = timeText,
        network = networkKind,
        battery = battery,
    )
}

private fun currentClockTimeText(): String {
    val now = LocalTime.now()
    return formatClockTime(now.hour, now.minute)
}

private fun parseBatteryIntent(intent: Intent?): PlayerBatteryStatus? {
    if (intent == null) return null
    return parseBatteryStatus(
        present = intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true),
        level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
        scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
        status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1),
        plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0),
    )
}

private fun resolveNetworkKind(
    connectivity: ConnectivityManager,
    capabilitiesOverride: NetworkCapabilities? = null,
): PlayerNetworkKind {
    val capabilities = capabilitiesOverride ?: connectivity.activeNetwork?.let {
        connectivity.getNetworkCapabilities(it)
    }
    if (capabilities == null ||
        !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    ) {
        return PlayerNetworkKind.Offline
    }
    return when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> PlayerNetworkKind.Wifi
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> PlayerNetworkKind.Cellular
        else -> PlayerNetworkKind.Other
    }
}

private data class PlayerBarMetrics(
    val compactControls: Boolean,
    val inlineSpeed: Boolean,
)

/**
 * 仅在宽度、字体缩放、倍速或时长档位变化时测量进度时间与倍速文案，避免每次重组重复测量。
 */
@Composable
private fun rememberPlayerBarMetrics(
    playerWidthDp: Float,
    fontScale: Float,
    speed: Float,
    durationMs: Long,
): PlayerBarMetrics {
    val density = LocalDensity.current
    val compactControls = playerWidthDp < 440f || fontScale >= 1.5f
    val textMeasurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelSmallEmphasized
    val speedStyle = MaterialTheme.typography.labelMediumEmphasized
    val timeSample = if (durationMs >= 3_600_000L) "00:00:00" else "00:00"
    val timeWidthDp = remember(density, textMeasurer, timeStyle, timeSample) {
        with(density) {
            textMeasurer.measure(timeSample, timeStyle).size.width.toDp().value
        } + 4f
    }
    val speedSamples = remember(speed) {
        listOf(formatSpeed(speed), formatSpeed(MAX_PLAYBACK_SPEED))
    }
    val speedWidthDp = remember(density, textMeasurer, speedStyle, speedSamples) {
        speedSamples.maxOf { sample ->
            with(density) {
                textMeasurer.measure(sample, speedStyle).size.width.toDp().value
            }
        }
    }
    val inlineSpeed = remember(compactControls, playerWidthDp, fontScale, timeWidthDp, speedWidthDp) {
        shouldShowInlineSpeed(
            compactControls = compactControls,
            playerWidthDp = playerWidthDp,
            fontScale = fontScale,
            timeWidthDp = timeWidthDp,
            speedButtonWidthDp = maxOf(48f, speedWidthDp + 14f),
        )
    }
    return remember(compactControls, inlineSpeed) {
        PlayerBarMetrics(compactControls = compactControls, inlineSpeed = inlineSpeed)
    }
}

@Composable
private fun PlayerBottomBar(
    positionMs: StateFlow<Long>,
    playerState: PlayerState,
    durationMs: Long,
    marks: List<TimelineMark>,
    speed: Float,
    temporarySpeed: Boolean,
    volume: Float,
    isFullscreen: Boolean,
    compactControls: Boolean,
    inlineSpeed: Boolean,
    actions: PlayerActions,
    onToggleFullscreen: () -> Unit,
    onOpenSpeedSheet: () -> Unit,
    onToggleVolume: () -> Unit,
    onLock: () -> Unit,
    onDragHoldChange: (Boolean) -> Unit,
    onResetHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dragValue = remember { mutableStateOf<Float?>(null) }
    val isPlaying = playerState.isPlayingState()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isFullscreen) Modifier.navigationBarsPadding() else Modifier)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerIconButton(
            icon = if (isPlaying) BilumeIcons.Pause else BilumeIcons.PlayArrow,
            contentDescription = if (isPlaying) "暂停" else "播放",
            onClick = {
                onResetHide()
                actions.onTogglePlayPause()
            },
            compact = true,
        )
        PositionTimeText(
            positionMs = positionMs,
            dragValue = dragValue,
            durationMs = durationMs,
            showDuration = !compactControls,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (isFullscreen) {
                        Modifier.windowInsetsPadding(
                            WindowInsets.systemGestures.only(WindowInsetsSides.Horizontal),
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
            TimelineMarksTrack(
                marks = marks,
                durationMs = durationMs,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .height(3.dp),
            )
            PositionSlider(
                positionMs = positionMs,
                dragValue = dragValue,
                durationMs = durationMs,
                onSeek = actions.onSeek,
                onResetHide = onResetHide,
                onDragHoldChange = onDragHoldChange,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (inlineSpeed) {
            PlayerTextButton(
                text = if (temporarySpeed) formatSpeed(MAX_PLAYBACK_SPEED) else formatSpeed(speed),
                description = if (temporarySpeed) {
                    "临时倍速 ${formatSpeed(MAX_PLAYBACK_SPEED)}"
                } else {
                    "倍速 ${formatSpeed(speed)}"
                },
                onClick = {
                    onResetHide()
                    onOpenSpeedSheet()
                },
                containerColor = if (temporarySpeed) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    BilumeFixedColors.PlayerControlContainer
                },
                contentColor = if (temporarySpeed) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    BilumeFixedColors.PlayerChrome
                },
                compact = true,
            )
        }
        if (!compactControls) {
            PlayerIconButton(
                icon = if (volume <= 0.01f) BilumeIcons.VolumeOff else BilumeIcons.VolumeUp,
                contentDescription = if (volume <= 0.01f) "取消静音" else "静音",
                onClick = onToggleVolume,
                compact = true,
            )
            PlayerIconButton(
                icon = BilumeIcons.Lock,
                contentDescription = "锁定屏幕",
                onClick = onLock,
                compact = true,
            )
        }
        PlayerIconButton(
            icon = if (isFullscreen) BilumeIcons.FullscreenExit else BilumeIcons.Fullscreen,
            contentDescription = if (isFullscreen) "退出全屏" else "全屏",
            onClick = onToggleFullscreen,
            compact = true,
        )
    }
}

/**
 * Returns whether the speed pill stays inline in the bottom bar.
 * Non-compact bars have no overflow menu, so the pill must stay visible there.
 * Before the first width measurement, fall back to the font scale so the pill does not flash out.
 */
internal fun shouldShowInlineSpeed(
    compactControls: Boolean,
    playerWidthDp: Float,
    fontScale: Float,
    timeWidthDp: Float,
    speedButtonWidthDp: Float,
): Boolean =
    if (playerWidthDp <= 0f) {
        fontScale < 1.5f
    } else {
        !compactControls || fitsInlineSpeed(
            availableWidthDp = playerWidthDp - 16f,
            timeWidthDp = timeWidthDp,
            speedButtonWidthDp = speedButtonWidthDp,
        )
    }

/**
 * Returns whether the inline speed pill fits beside the seek bar at the current font scale.
 * When false, the speed entry stays reachable from the overflow menu.
 */
internal fun fitsInlineSpeed(
    availableWidthDp: Float,
    timeWidthDp: Float,
    speedButtonWidthDp: Float,
    minSliderWidthDp: Float = 96f,
): Boolean {
    val playWidth = 48f
    val fullscreenWidth = 48f
    val moreWidth = 48f
    val needed = playWidth + timeWidthDp + minSliderWidthDp + speedButtonWidthDp + fullscreenWidth + moreWidth
    return availableWidthDp >= needed
}

@Composable
private fun PlayerOverflowMenuItem(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        },
        leadingIcon = {
            BilumeIcon(
                icon = icon,
                contentDescription = null,
            )
        },
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .bilumeFocusBorder(MaterialTheme.shapes.small),
    )
}

@Composable
private fun PositionTimeText(
    positionMs: StateFlow<Long>,
    dragValue: State<Float?>,
    durationMs: Long,
    modifier: Modifier = Modifier,
    showDuration: Boolean = true,
) {
    val position by positionMs.collectAsStateWithLifecycle()
    val shownPosition = dragValue.value?.toLong() ?: position
    val timeText = if (showDuration) {
        "${formatPlaybackTime(shownPosition)}/${formatPlaybackDuration(durationMs)}"
    } else {
        formatPlaybackTime(shownPosition)
    }
    Text(
        text = timeText,
        style = MaterialTheme.typography.labelSmallEmphasized.copy(fontFeatureSettings = "tnum"),
        color = BilumeFixedColors.PlayerChrome,
        maxLines = 1,
        modifier = modifier.padding(horizontal = 2.dp),
    )
}

private val SeekThumbRadiusActive = seekThumbRadiusDp(dragging = true).dp
private val SeekTouchHeight = 48.dp
private val SeekBubbleGap = 8.dp
private const val SEEK_KEY_STEP_MS = 5_000L

/** 当前播放位置换算为 0..1 的进度比例。 */
internal fun seekFraction(positionMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 0f
    return (positionMs.coerceIn(0L, durationMs).toDouble() / durationMs.toDouble())
        .toFloat()
        .coerceIn(0f, 1f)
}

/** 进度比例换算回毫秒，并夹在有效时长内。 */
internal fun seekPositionMs(fraction: Float, durationMs: Long): Long {
    if (durationMs <= 0L) return 0L
    return (fraction.coerceIn(0f, 1f).toDouble() * durationMs.toDouble())
        .roundToLong()
        .coerceIn(0L, durationMs)
}

/** 触点横坐标换算为进度比例；两端各留出一个滑块半径。 */
internal fun seekTapFraction(xPx: Float, widthPx: Float, insetPx: Float): Float {
    val usable = widthPx - insetPx * 2f
    if (usable <= 0f) return 0f
    return ((xPx - insetPx) / usable).coerceIn(0f, 1f)
}

/** 相对拖动：在按下时的进度上累加位移对应的比例。 */
internal fun seekDragFraction(startFraction: Float, deltaPx: Float, usableWidthPx: Float): Float {
    if (usableWidthPx <= 0f) return startFraction.coerceIn(0f, 1f)
    return (startFraction + deltaPx / usableWidthPx).coerceIn(0f, 1f)
}

/** 轨道高度：默认 4dp，悬停或拖动时 6dp。 */
internal fun seekTrackHeightDp(active: Boolean): Float = if (active) 6f else 4f

/** 滑块半径：默认 5dp，拖动时 8dp。 */
internal fun seekThumbRadiusDp(dragging: Boolean): Float = if (dragging) 8f else 5f

/** 键盘左右/Home/End 的目标位置；不处理的键返回 null。 */
internal fun seekKeyboardTarget(
    key: Key,
    currentMs: Long,
    durationMs: Long,
    stepMs: Long = SEEK_KEY_STEP_MS,
): Long? {
    if (durationMs <= 0L) return null
    val current = currentMs.coerceIn(0L, durationMs)
    return when (key) {
        Key.DirectionLeft -> (current - stepMs).coerceIn(0L, durationMs)
        Key.DirectionRight -> (current + stepMs).coerceIn(0L, durationMs)
        Key.MoveHome -> 0L
        Key.MoveEnd -> durationMs
        else -> null
    }
}

/** 时间气泡的水平位置，贴在进度条范围内。 */
internal fun seekBubbleX(centerPx: Float, bubbleWidthPx: Int, containerWidthPx: Int): Int {
    val centered = (centerPx - bubbleWidthPx / 2f).roundToInt()
    val maxX = (containerWidthPx - bubbleWidthPx).coerceAtLeast(0)
    return centered.coerceIn(0, maxX)
}

@Composable
private fun PositionSlider(
    positionMs: StateFlow<Long>,
    dragValue: MutableState<Float?>,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    onResetHide: () -> Unit,
    onDragHoldChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    bufferedPositionMs: Long = 0L,
    activeColor: Color = BilumeFixedColors.PlayerChrome,
    inactiveColor: Color = BilumeFixedColors.PlayerChrome.copy(alpha = 0.32f),
    bufferedColor: Color = BilumeFixedColors.PlayerChrome.copy(alpha = 0.55f),
) {
    val position by positionMs.collectAsStateWithLifecycle()
    val duration = durationMs.coerceAtLeast(0L)
    val isMouse = LocalPointerSource.current == BilumePointerSource.Mouse
    val density = LocalDensity.current
    val insetPx = with(density) { SeekThumbRadiusActive.toPx() }
    val bubbleGapPx = with(density) { (SeekBubbleGap + SeekThumbRadiusActive).roundToPx() }
    var widthPx by remember { mutableIntStateOf(0) }
    var hovered by remember { mutableStateOf(false) }
    val dragging = dragValue.value != null
    val shownPosition = dragValue.value?.toLong()?.coerceIn(0L, duration)
        ?: position.coerceIn(0L, duration)
    val latestPosition by rememberUpdatedState(position)
    val latestOnSeek by rememberUpdatedState(onSeek)
    val latestOnResetHide by rememberUpdatedState(onResetHide)
    val latestOnDragHoldChange by rememberUpdatedState(onDragHoldChange)
    val trackHeight by animateDpAsState(
        targetValue = seekTrackHeightDp(dragging || (hovered && duration > 0L)).dp,
        animationSpec = BilumeMotion.spatialFast(),
        label = "seekTrackHeight",
    )
    val thumbRadius by animateDpAsState(
        targetValue = seekThumbRadiusDp(dragging).dp,
        animationSpec = BilumeMotion.spatialFast(),
        label = "seekThumbRadius",
    )

    fun preview(fraction: Float) {
        if (dragValue.value == null) latestOnDragHoldChange(true)
        dragValue.value = seekPositionMs(fraction, duration).toFloat()
        latestOnResetHide()
    }

    fun finishDrag() {
        val target = dragValue.value
        if (target != null) latestOnSeek(target.toLong())
        dragValue.value = null
        if (target != null) latestOnDragHoldChange(false)
        latestOnResetHide()
    }

    Box(
        modifier = modifier
            .heightIn(min = SeekTouchHeight)
            .onSizeChanged { widthPx = it.width }
            .then(if (duration > 0L) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .pointerInput(duration) {
                if (duration <= 0L) {
                    hovered = false
                    return@pointerInput
                }
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull() ?: continue
                        if (change.type != PointerType.Mouse) {
                            hovered = false
                            continue
                        }
                        when (event.type) {
                            PointerEventType.Enter,
                            PointerEventType.Move,
                            -> hovered = true
                            PointerEventType.Exit -> hovered = false
                            else -> Unit
                        }
                    }
                }
            }
            .semantics {
                contentDescription = "播放进度"
                if (duration > 0L) {
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = seekFraction(shownPosition, duration),
                        range = 0f..1f,
                    )
                    setProgress { target ->
                        latestOnSeek(seekPositionMs(target, duration))
                        latestOnResetHide()
                        true
                    }
                }
            }
            .pointerInput(duration, isMouse) {
                if (duration <= 0L) return@pointerInput
                var dragFraction = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragFraction = if (isMouse) {
                            seekTapFraction(offset.x, widthPx.toFloat(), insetPx)
                        } else {
                            seekFraction(latestPosition, duration)
                        }
                        preview(dragFraction)
                    },
                    onDragEnd = { finishDrag() },
                    onDragCancel = { finishDrag() },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragFraction = if (isMouse) {
                            seekTapFraction(change.position.x, widthPx.toFloat(), insetPx)
                        } else {
                            seekDragFraction(dragFraction, dragAmount, widthPx - insetPx * 2f)
                        }
                        preview(dragFraction)
                    },
                )
            }
            .pointerInput(duration, isMouse) {
                if (duration <= 0L) return@pointerInput
                detectTapGestures { offset ->
                    val fraction = seekTapFraction(offset.x, widthPx.toFloat(), insetPx)
                    latestOnResetHide()
                    latestOnSeek(seekPositionMs(fraction, duration))
                }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val target = seekKeyboardTarget(event.key, shownPosition, duration) ?: return@onKeyEvent false
                latestOnResetHide()
                latestOnSeek(target)
                true
            }
            .focusable()
            .bilumeFocusBorder(MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(SeekThumbRadiusActive * 2),
        ) {
            val trackY = size.height / 2f
            val trackPx = trackHeight.toPx()
            val thumbPx = thumbRadius.toPx()
            val startX = insetPx
            val endX = (size.width - insetPx).coerceAtLeast(startX)
            val span = endX - startX
            fun x(fraction: Float): Float = startX + span * fraction
            val fraction = seekFraction(shownPosition, duration)
            val bufferedFraction = seekFraction(bufferedPositionMs, duration)
            drawLine(
                color = inactiveColor,
                start = Offset(startX, trackY),
                end = Offset(endX, trackY),
                strokeWidth = trackPx,
                cap = StrokeCap.Round,
            )
            if (duration > 0L && bufferedFraction > fraction) {
                drawLine(
                    color = bufferedColor,
                    start = Offset(x(fraction), trackY),
                    end = Offset(x(bufferedFraction), trackY),
                    strokeWidth = trackPx,
                    cap = StrokeCap.Round,
                )
            }
            if (duration > 0L && fraction > 0f) {
                drawLine(
                    color = activeColor,
                    start = Offset(startX, trackY),
                    end = Offset(x(fraction), trackY),
                    strokeWidth = trackPx,
                    cap = StrokeCap.Round,
                )
            }
            drawCircle(
                color = activeColor,
                radius = thumbPx,
                center = Offset(x(fraction), trackY),
            )
        }

        val previewMs = dragValue.value?.toLong()
        if (previewMs != null && duration > 0L) {
            val targetFraction = seekFraction(previewMs, duration)
            Surface(
                color = BilumeFixedColors.DurationBadgeScrim,
                contentColor = BilumeFixedColors.PlayerChrome,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .layout { measurable, constraints ->
                        val bubble = measurable.measure(
                            constraints.copy(minWidth = 0, minHeight = 0),
                        )
                        layout(0, 0) {
                            val center = insetPx + (widthPx - insetPx * 2f) * targetFraction
                            val x = seekBubbleX(center, bubble.width, widthPx)
                            bubble.place(x, -bubble.height - bubbleGapPx)
                        }
                    },
            ) {
                Text(
                    text = formatPlaybackTime(previewMs),
                    style = MaterialTheme.typography.labelMediumEmphasized.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun PlayerTextButton(
    text: String,
    description: String,
    onClick: () -> Unit,
    containerColor: Color = BilumeFixedColors.PlayerControlContainer,
    contentColor: Color = BilumeFixedColors.PlayerChrome,
    compact: Boolean = false,
) {
    PlayerPillButton(
        text = text,
        onClick = onClick,
        contentDescription = description,
        containerColor = containerColor,
        contentColor = contentColor,
        compact = compact,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    contentDescription: String? = null,
    containerColor: Color = BilumeFixedColors.PlayerControlContainer,
    contentColor: Color = BilumeFixedColors.PlayerChrome,
    compact: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 48.dp)
            .defaultMinSize(minWidth = 48.dp)
            .bilumeFocusBorder(ButtonDefaults.shape)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = containerColor,
            disabledContentColor = contentColor,
        ),
        contentPadding = PaddingValues(
            horizontal = if (compact) 7.dp else 16.dp,
            vertical = if (compact) 4.dp else 8.dp,
        ),
    ) {
        if (icon != null) {
            BilumeIcon(
                icon = icon,
                contentDescription = null,
                tint = contentColor,
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = if (compact) {
                MaterialTheme.typography.labelMediumEmphasized
            } else {
                MaterialTheme.typography.labelLargeEmphasized
            },
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    FilledIconButton(
        onClick = onClick,
        modifier = modifier
            .then(if (compact) Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp) else Modifier)
            .bilumeFocusBorder(IconButtonDefaults.filledShape),
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = BilumeFixedColors.PlayerControlContainer,
            contentColor = BilumeFixedColors.PlayerChrome,
        ),
    ) {
        BilumeIcon(
            icon = icon,
            contentDescription = contentDescription,
            tint = BilumeFixedColors.PlayerChrome,
        )
    }
}

@Composable
private fun PlayerErrorOverlay(
    state: PlayerState.Error,
    actions: PlayerActions,
    modifier: Modifier = Modifier,
) {
    val message = state.error.toUiMessage()
    val loginAction = message.nextAction == UiNextAction.Login || state.error.isLoginRelated()
    BilumeStateMessage(
        state = message.toBilumeState(canRetry = loginAction || message.canRetry),
        onRetry = if (loginAction) {
            actions.onLogin
        } else if (message.canRetry) {
            actions.onRetry
        } else {
            null
        },
        retryLabel = if (loginAction) "登录" else "重试",
        modifier = modifier,
    )
}

@Composable
private fun PlayerEndedOverlay(
    actions: PlayerActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(16.dp)
            .background(BilumeFixedColors.PlayerControlContainer, MaterialTheme.shapes.medium)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "播放结束",
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = BilumeFixedColors.PlayerChrome,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayerPillButton(
                text = "重播",
                onClick = actions.onReplay,
                containerColor = BilumeFixedColors.PlayerChrome,
                contentColor = BilumeFixedColors.PlayerBackground,
            )
            PlayerPillButton(
                text = "下一个",
                onClick = actions.onNext,
                containerColor = BilumeFixedColors.PlayerChrome,
                contentColor = BilumeFixedColors.PlayerBackground,
            )
        }
    }
}

@Composable
private fun GestureFeedback(
    hud: State<GestureHud?>,
    preview: State<SeekPreview?>,
    modifier: Modifier = Modifier,
) {
    val currentHud = hud.value
    val currentPreview = preview.value
    val text = when {
        currentHud is GestureHud.Brightness -> "亮度 ${(currentHud.value * 100).toInt()}%"
        currentHud is GestureHud.Volume -> "音量 ${(currentHud.value * 100).toInt()}%"
        currentPreview != null -> "${formatPlaybackTime(currentPreview.targetMs)} / ${formatPlaybackDuration(currentPreview.durationMs)}"
        else -> null
    } ?: return
    Surface(
        modifier = modifier,
        color = BilumeFixedColors.PlayerControlContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
            color = BilumeFixedColors.PlayerChrome,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun SubtitleOverlay(
    state: SubtitleState,
    positionMs: StateFlow<Long>,
    fontScale: Float,
    backgroundOpacity: Float,
    atTop: Boolean,
    modifier: Modifier = Modifier,
) {
    val index = remember(state.cues) { SubtitleCueIndex(state.cues) }
    var cue by remember(index) {
        mutableStateOf(if (state.enabled) index.cueAt(positionMs.value) else null)
    }
    LaunchedEffect(state.enabled, index, positionMs) {
        if (!state.enabled || index.isEmpty) {
            if (cue != null) cue = null
            return@LaunchedEffect
        }
        subtitleCueFlow(index, positionMs).collect { next ->
            if (next != cue) cue = next
        }
    }
    val current = cue ?: return
    val scale = fontScale.coerceIn(0.5f, 2f)
    val baseStyle = MaterialTheme.typography.bodyLarge
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = if (atTop) Alignment.TopCenter else Alignment.BottomCenter,
    ) {
        val verticalPadding = if (atTop) 64.dp else maxHeight * 0.12f
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = backgroundOpacity.coerceIn(0f, 1f)),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(top = if (atTop) verticalPadding else 0.dp, bottom = if (atTop) 0.dp else verticalPadding),
        ) {
            Text(
                text = current.content,
                style = baseStyle.copy(
                    fontSize = baseStyle.fontSize * scale,
                    lineHeight = baseStyle.lineHeight * scale,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun TimelineMarksTrack(
    marks: List<TimelineMark>,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    if (marks.isEmpty() || durationMs <= 0L) return
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    Canvas(modifier = modifier.semantics { contentDescription = "时间轴标记" }) {
        val width = size.width
        val height = size.height
        val minWidth = 2.dp.toPx()
        marks.forEach { mark ->
            val start = (mark.startMs.toFloat() / durationMs).coerceIn(0f, 1f)
            val end = (mark.endMs.toFloat() / durationMs).coerceIn(0f, 1f)
            val markWidth = (width * (end - start)).coerceAtLeast(minWidth)
            val x = (width * start).coerceAtMost(width - markWidth)
            val color = when (mark.kind) {
                TimelineMarkKind.Chapter -> primary
                TimelineMarkKind.HighEnergy -> tertiary
                else -> secondary
            }
            drawRect(color = color, topLeft = Offset(x, 0f), size = Size(markWidth, height))
        }
    }
}

private fun Key.toPlaybackKeyCode(): PlaybackKeyCode? = when (this) {
    Key.Spacebar -> PlaybackKeyCode.Space
    Key.K -> PlaybackKeyCode.K
    Key.A -> PlaybackKeyCode.A
    Key.D -> PlaybackKeyCode.D
    Key.J -> PlaybackKeyCode.J
    Key.L -> PlaybackKeyCode.L
    Key.DirectionLeft -> PlaybackKeyCode.Left
    Key.DirectionRight -> PlaybackKeyCode.Right
    Key.F -> PlaybackKeyCode.F
    Key.R -> PlaybackKeyCode.R
    Key.Zero -> PlaybackKeyCode.Digit0
    Key.One -> PlaybackKeyCode.Digit1
    Key.Two -> PlaybackKeyCode.Digit2
    Key.Three -> PlaybackKeyCode.Digit3
    Key.Four -> PlaybackKeyCode.Digit4
    Key.Five -> PlaybackKeyCode.Digit5
    Key.Six -> PlaybackKeyCode.Digit6
    Key.Seven -> PlaybackKeyCode.Digit7
    Key.Eight -> PlaybackKeyCode.Digit8
    Key.Nine -> PlaybackKeyCode.Digit9
    else -> null
}

private const val NO_DANMAKU_SEGMENT = -1
