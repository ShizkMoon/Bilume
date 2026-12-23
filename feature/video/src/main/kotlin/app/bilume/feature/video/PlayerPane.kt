package app.bilume.feature.video

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.DanmakuSession
import app.bilume.core.danmaku.ui.DanmakuOverlay
import app.bilume.core.danmaku.ui.DanmakuOverlayClock
import app.bilume.core.danmaku.ui.rememberDanmakuSession
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import app.bilume.core.player.SubtitleCue
import app.bilume.core.player.SubtitleState
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.player.media3.BilumeVideoSurface
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max

/** 播放器时钟适配：core:player 的 PlayerClock 与 danmaku-ui 的 overlay 时钟形状一致。 */
private class PlayerDanmakuClock(private val engine: PlayerEngine) : DanmakuOverlayClock {
    override val isPlaying: StateFlow<Boolean> = engine.isPlaying
    override fun currentPositionMs(): Long = engine.currentPositionMs()
}

private enum class PlayerMenu { Speed, Quality, Codec, Subtitle }

private sealed interface GestureHud {
    data class Brightness(val value: Float) : GestureHud
    data class Volume(val value: Float) : GestureHud
}

private data class SeekPreview(val targetMs: Long, val durationMs: Long)

private const val SEEK_DRAG_WINDOW_MS = 60_000f
private const val DOUBLE_TAP_SEEK_MS = 10_000L
private const val CONTROLS_AUTO_HIDE_MS = 3_000L
private val PlayerControlContainer = Color(0x66000000)
private val PlayerScrimTop = Color.Black.copy(alpha = 0.65f)
private val PlayerScrimBottom = Color.Black.copy(alpha = 0.75f)

/**
 * 播放器画面：视频 Surface、弹幕层、字幕层、手势层与自定义控制层。
 *
 * 进度只由底部控制条的文本与滑块叶子收集；控制层隐藏时不收集位置，弹幕在绘制阶段读取时钟，
 * 字幕由位置流驱动并按需二分查找当前 cue。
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
) {
    val activity = LocalActivity.current
    val density = LocalDensity.current
    val session = rememberDanmakuSession()
    val danmakuClock = remember(engine) { PlayerDanmakuClock(engine) }
    val currentItems = danmakuSegments[currentDanmakuSegment]
    LaunchedEffect(currentDanmakuSegment, currentItems) {
        if (currentItems != null) session.loadSegment(currentDanmakuSegment, currentItems)
    }
    LaunchedEffect(danmakuConfig) {
        session.updateConfig(danmakuConfig)
    }

    val isPlaying = playerState.isPlayingState()
    val isBuffering = playerState.isBufferingState()
    val reduceMotion = rememberReduceMotion()
    val durationMs = playerState.durationOrZero(engine.durationMs)
    val keepControlsVisible = when (playerState) {
        is PlayerState.Preparing, is PlayerState.Error, is PlayerState.Ended -> true
        is PlayerState.Ready -> playerState.isBuffering || !playerState.isPlaying
        else -> false
    }

    var interactionTick by remember { mutableIntStateOf(0) }
    val resetHide: () -> Unit = { interactionTick++ }
    val gestureHud = remember { mutableStateOf<GestureHud?>(null) }
    val dragPreview = remember { mutableStateOf<SeekPreview?>(null) }
    var volume by remember { mutableFloatStateOf(1f) }
    var menuOpen by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(inputMode) {
        if (inputMode == InputMode.Keyboard) {
            withFrameNanos { }
            try {
                focusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // 目标尚未挂载或已离开组合，忽略本次请求。
            }
        }
    }

    val currentActions by rememberUpdatedState(actions)
    val currentControlsVisible by rememberUpdatedState(controlsVisible)
    val currentOnControlsVisibleChange by rememberUpdatedState(onControlsVisibleChange)
    val currentLocked by rememberUpdatedState(locked)
    val currentPlayerState by rememberUpdatedState(playerState)
    val currentResetHide by rememberUpdatedState(resetHide)
    val currentOnLockedChange by rememberUpdatedState(onLockedChange)
    val currentOnToggleFullscreen by rememberUpdatedState(onToggleFullscreen)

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
        if (event.type != KeyEventType.KeyDown || currentLocked || inPip || menuOpen || showSpeedSheet) {
            false
        } else {
            val code = event.key.toPlaybackKeyCode()
            val action = code?.let {
                playbackKeyAction(it, isRepeat = event.nativeKeyEvent.repeatCount > 0)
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

    LaunchedEffect(
        controlsVisible,
        locked,
        keepControlsVisible,
        interactionTick,
        inPip,
        menuOpen,
        showSpeedSheet,
    ) {
        if (inPip) {
            if (controlsVisible) onControlsVisibleChange(false)
            return@LaunchedEffect
        }
        if (!controlsVisible || locked || keepControlsVisible || menuOpen || showSpeedSheet) return@LaunchedEffect
        delay(CONTROLS_AUTO_HIDE_MS)
        onControlsVisibleChange(false)
    }

    val frameModifier = if (isFullscreen) {
        Modifier.fillMaxSize()
    } else {
        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
    }

    Box(
        modifier = modifier
            .then(frameModifier)
            .background(Color.Black)
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event -> handlePlaybackKey(event) }
            .focusable(),
    ) {
        BilumeVideoSurface(
            engine = engine,
            modifier = Modifier.matchParentSize(),
        )

        if (!inPip) {
            if (danmakuConfig.enabled) {
                val reserve = if (subtitleState.enabled) with(density) { 72.dp.toPx() } else 0f
                DanmakuOverlay(
                    session = session,
                    clock = danmakuClock,
                    config = danmakuConfig,
                    modifier = Modifier.matchParentSize(),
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

            // 手势层位于控制层下方。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (uiState.gesturesEnabled && !locked) {
                            Modifier
                                .pointerInput(Unit) {
                                    var longPressActive = false
                                    detectTapGestures(
                                        onDoubleTap = { offset ->
                                            if (currentLocked) return@detectTapGestures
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
                                            if (!currentLocked) {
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
                                .pointerInput(Unit) {
                                    var startPosition = 0L
                                    var totalDrag = 0f
                                    var previewTarget: Long? = null
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            startPosition = engine.currentPositionMs().coerceAtLeast(0L)
                                            totalDrag = 0f
                                            previewTarget = startPosition
                                            currentResetHide()
                                            dragPreview.value = SeekPreview(
                                                targetMs = startPosition,
                                                durationMs = currentPlayerState.durationOrZero(engine.durationMs),
                                            )
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            totalDrag += dragAmount
                                            val width = size.width.coerceAtLeast(1).toFloat()
                                            val duration = currentPlayerState.durationOrZero(engine.durationMs)
                                            val delta = (totalDrag / width * SEEK_DRAG_WINDOW_MS).toLong()
                                            val target = (startPosition + delta).coerceIn(0L, max(0L, duration))
                                            previewTarget = target
                                            dragPreview.value = SeekPreview(target, duration)
                                        },
                                        onDragEnd = {
                                            previewTarget?.let { currentActions.onSeek(it) }
                                            previewTarget = null
                                            dragPreview.value = null
                                            currentResetHide()
                                        },
                                        onDragCancel = {
                                            previewTarget = null
                                            dragPreview.value = null
                                        },
                                    )
                                }
                                .pointerInput(Unit) {
                                    val window = activity?.window
                                    var mode = 0
                                    var startValue = 0.5f
                                    var totalDrag = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = { offset ->
                                            val width = size.width.coerceAtLeast(1)
                                            if (offset.x < width / 2f) {
                                                mode = 1
                                                startValue = window?.attributes?.screenBrightness
                                                    ?.takeIf { it >= 0f } ?: 0.5f
                                            } else {
                                                mode = 2
                                                startValue = volume
                                            }
                                            totalDrag = 0f
                                            currentResetHide()
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            totalDrag += dragAmount
                                            val height = size.height.coerceAtLeast(1).toFloat()
                                            val value = (startValue - totalDrag / height).coerceIn(0f, 1f)
                                            if (mode == 1) {
                                                try {
                                                    val attrs = window?.attributes
                                                    if (attrs != null) {
                                                        attrs.screenBrightness = value
                                                        window.attributes = attrs
                                                    }
                                                } catch (_: Throwable) {
                                                    // 窗口亮度不可用时保持静默，不影响手势。
                                                }
                                                gestureHud.value = GestureHud.Brightness(value)
                                            } else if (mode == 2) {
                                                volume = value
                                                engine.setVolume(value)
                                                gestureHud.value = GestureHud.Volume(value)
                                            }
                                        },
                                        onDragEnd = {
                                            gestureHud.value = null
                                            currentResetHide()
                                        },
                                        onDragCancel = { gestureHud.value = null },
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

            if (playerState is PlayerState.Error) {
                PlayerErrorOverlay(
                    state = playerState,
                    actions = actions,
                    modifier = Modifier.align(Alignment.Center),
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
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.24f),
                )
            }

            if (locked) {
                if (playerState !is PlayerState.Error && playerState !is PlayerState.Ended && !isBuffering) {
                    PlayerPillButton(
                        text = "解锁",
                        onClick = { onLockedChange(false) },
                        icon = BilumeIcons.Lock,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(8.dp),
                    )
                }
            } else {
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = if (reduceMotion) {
                        fadeIn(tween(BilumeMotion.ReducedMotionFadeMillis))
                    } else {
                        fadeIn()
                    },
                    exit = if (reduceMotion) {
                        fadeOut(tween(BilumeMotion.ReducedMotionFadeMillis))
                    } else {
                        fadeOut()
                    },
                    modifier = Modifier.matchParentSize(),
                ) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) {
                        Box(Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(120.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            0f to PlayerScrimTop,
                                            1f to Color.Transparent,
                                        ),
                                    ),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(184.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            1f to PlayerScrimBottom,
                                        ),
                                    ),
                            )
                            PlayerTopBar(
                                title = playerTitle(uiState),
                                danmakuEnabled = uiState.danmakuEnabled,
                                marksAvailable = uiState.timelineMarks.isNotEmpty(),
                                isFullscreen = isFullscreen,
                                actions = actions,
                                onToggleDanmaku = {
                                    resetHide()
                                    actions.onToggleDanmaku()
                                },
                                onLock = {
                                    resetHide()
                                    onLockedChange(true)
                                },
                                onResetHide = resetHide,
                                onMenuOpenChange = { menuOpen = it },
                                modifier = Modifier.align(Alignment.TopCenter),
                            )

                            if (!isBuffering && playerState !is PlayerState.Error && playerState !is PlayerState.Ended) {
                                FilledIconButton(
                                    onClick = {
                                        resetHide()
                                        actions.onTogglePlayPause()
                                    },
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(64.dp),
                                    shapes = IconButtonDefaults.shapes(),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = PlayerControlContainer,
                                        contentColor = Color.White,
                                    ),
                                ) {
                                    BilumeIcon(
                                        icon = if (isPlaying) BilumeIcons.Pause else BilumeIcons.PlayArrow,
                                        contentDescription = if (isPlaying) "暂停" else "播放",
                                        size = 36.dp,
                                        tint = Color.White,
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
                                quality = uiState.selectedQuality,
                                codec = uiState.codecPreference,
                                subtitlesEnabled = uiState.subtitlesEnabled,
                                subtitleTracks = uiState.subtitleTracks,
                                selectedSubtitleLan = uiState.selectedSubtitleLan,
                                danmakuEnabled = uiState.danmakuEnabled,
                                isLoggedIn = uiState.isLoggedIn,
                                isFullscreen = isFullscreen,
                                actions = actions,
                                onToggleFullscreen = {
                                    resetHide()
                                    onToggleFullscreen()
                                },
                                onOpenSpeedSheet = {
                                    resetHide()
                                    showSpeedSheet = true
                                },
                                onMenuOpenChange = { menuOpen = it },
                                onResetHide = resetHide,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }

            if (skippableMark != null && !locked) {
                PlayerPillButton(
                    text = "跳过 ${skippableMark.label.ifBlank { "片段" }}",
                    onClick = { actions.onSkipMark(skippableMark) },
                    icon = BilumeIcons.SkipNext,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = if (controlsVisible) 112.dp else 16.dp)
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
        )
    }
}

private fun playerTitle(uiState: VideoUiState): String {
    val detail = uiState.detail ?: return uiState.bvid
    val page = detail.pages.firstOrNull { it.cid == uiState.selectedCid }
    return if (detail.pages.size > 1 && page != null) "${detail.title} P${page.page}" else detail.title
}

@Composable
private fun PlayerTopBar(
    title: String,
    danmakuEnabled: Boolean,
    marksAvailable: Boolean,
    isFullscreen: Boolean,
    actions: PlayerActions,
    onToggleDanmaku: () -> Unit,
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
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp),
        )
        PlayerIconButton(
            icon = BilumeIcons.Chat,
            contentDescription = if (danmakuEnabled) "关闭弹幕" else "开启弹幕",
            onClick = onToggleDanmaku,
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
            )
            DropdownMenu(
                expanded = moreExpanded,
                onDismissRequest = closeMenu,
            ) {
                DropdownMenuItem(
                    text = { Text("弹幕设置") },
                    leadingIcon = { BilumeIcon(BilumeIcons.Tune, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        actions.onOpenDanmakuSettings()
                    },
                )
                DropdownMenuItem(
                    text = { Text("发送弹幕") },
                    leadingIcon = { BilumeIcon(BilumeIcons.Send, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        actions.onOpenDanmakuSend()
                    },
                )
                if (marksAvailable) {
                    DropdownMenuItem(
                        text = { Text("章节与空降") },
                        leadingIcon = { BilumeIcon(BilumeIcons.History, contentDescription = null) },
                        onClick = {
                            closeMenu()
                            actions.onOpenChapters()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("画中画") },
                    leadingIcon = { BilumeIcon(BilumeIcons.PictureInPicture, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        actions.onEnterPip()
                    },
                )
                DropdownMenuItem(
                    text = { Text("锁定屏幕") },
                    leadingIcon = { BilumeIcon(BilumeIcons.Lock, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        onLock()
                    },
                )
            }
        }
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
    quality: VideoQuality,
    codec: CodecPreference,
    subtitlesEnabled: Boolean,
    subtitleTracks: List<app.bilume.core.player.SubtitleTrack>,
    selectedSubtitleLan: String?,
    danmakuEnabled: Boolean,
    isLoggedIn: Boolean,
    isFullscreen: Boolean,
    actions: PlayerActions,
    onToggleFullscreen: () -> Unit,
    onOpenSpeedSheet: () -> Unit,
    onMenuOpenChange: (Boolean) -> Unit,
    onResetHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dragValue = remember { mutableStateOf<Float?>(null) }
    val isPlaying = playerState.isPlayingState()
    // SliderDefaults.colors 在 Material3 1.5 中是 @Composable，无法放进 remember；
    // 放在父级只在非位置参数变化时重建，位置每 100ms 更新不会触发这里。
    val sliderColors = SliderDefaults.colors(
        thumbColor = Color.White,
        activeTrackColor = Color.White,
        inactiveTrackColor = Color.White.copy(alpha = 0.32f),
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isFullscreen) Modifier.navigationBarsPadding() else Modifier)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PositionText(
                positionMs = positionMs,
                dragValue = dragValue,
                modifier = Modifier.defaultMinSize(minWidth = 40.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                TimelineMarksTrack(
                    marks = marks,
                    durationMs = durationMs,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .height(4.dp),
                )
                PositionSlider(
                    positionMs = positionMs,
                    dragValue = dragValue,
                    durationMs = durationMs,
                    colors = sliderColors,
                    onSeek = actions.onSeek,
                    onResetHide = onResetHide,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                text = formatPlaybackDuration(durationMs),
                style = MaterialTheme.typography.labelMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                color = Color.White,
                modifier = Modifier.defaultMinSize(minWidth = 40.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PlayerIconButton(
                icon = if (isPlaying) BilumeIcons.Pause else BilumeIcons.PlayArrow,
                contentDescription = if (isPlaying) "暂停" else "播放",
                onClick = {
                    onResetHide()
                    actions.onTogglePlayPause()
                },
            )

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
                    PlayerControlContainer
                },
                contentColor = if (temporarySpeed) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    Color.White
                },
            )

            Box {
                var expanded by remember { mutableStateOf(false) }
                val close = {
                    expanded = false
                    onMenuOpenChange(false)
                }
                PlayerTextButton(
                    text = qualityLabel(quality),
                    description = "清晰度 ${qualityLabel(quality)}",
                    onClick = {
                        onResetHide()
                        expanded = true
                        onMenuOpenChange(true)
                    },
                )
                DropdownMenu(expanded = expanded, onDismissRequest = close) {
                    qualityOptions.forEach { option ->
                        val locked = option.requiresLogin && !isLoggedIn
                        DropdownMenuItem(
                            text = { Text(if (locked) "${option.label}（登录）" else option.label) },
                            leadingIcon = {
                                if (option.quality == quality) BilumeIcon(BilumeIcons.Check, contentDescription = null)
                            },
                            enabled = !locked,
                            onClick = {
                                close()
                                onResetHide()
                                actions.onSelectQuality(option.quality)
                            },
                        )
                    }
                }
            }

            Box {
                var expanded by remember { mutableStateOf(false) }
                val close = {
                    expanded = false
                    onMenuOpenChange(false)
                }
                PlayerTextButton(
                    text = codecLabel(codec),
                    description = "编码 ${codecLabel(codec)}",
                    onClick = {
                        onResetHide()
                        expanded = true
                        onMenuOpenChange(true)
                    },
                )
                DropdownMenu(expanded = expanded, onDismissRequest = close) {
                    CodecPreference.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(codecLabel(option)) },
                            leadingIcon = {
                                if (option == codec) BilumeIcon(BilumeIcons.Check, contentDescription = null)
                            },
                            onClick = {
                                close()
                                onResetHide()
                                actions.onSelectCodec(option)
                            },
                        )
                    }
                }
            }

            Box {
                var expanded by remember { mutableStateOf(false) }
                val close = {
                    expanded = false
                    onMenuOpenChange(false)
                }
                PlayerIconButton(
                    icon = BilumeIcons.Subtitles,
                    contentDescription = if (subtitlesEnabled) "关闭字幕" else "字幕",
                    onClick = {
                        onResetHide()
                        expanded = true
                        onMenuOpenChange(true)
                    },
                )
                DropdownMenu(expanded = expanded, onDismissRequest = close) {
                    if (subtitleTracks.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("暂无字幕") },
                            enabled = false,
                            onClick = {},
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("关闭字幕") },
                            leadingIcon = {
                                if (!subtitlesEnabled) BilumeIcon(BilumeIcons.Check, contentDescription = null)
                            },
                            onClick = {
                                close()
                                onResetHide()
                                actions.onSelectSubtitle(null)
                            },
                        )
                        subtitleTracks.forEach { track ->
                            val label = track.lanDoc.ifBlank { track.lan }
                            DropdownMenuItem(
                                text = { Text(label) },
                                leadingIcon = {
                                    if (subtitlesEnabled && selectedSubtitleLan == track.lan) {
                                        BilumeIcon(BilumeIcons.Check, contentDescription = null)
                                    }
                                },
                                onClick = {
                                    close()
                                    onResetHide()
                                    actions.onSelectSubtitle(track.lan)
                                },
                            )
                        }
                    }
                }
            }

            PlayerIconButton(
                icon = BilumeIcons.Chat,
                contentDescription = if (danmakuEnabled) "关闭弹幕" else "开启弹幕",
                onClick = {
                    onResetHide()
                    actions.onToggleDanmaku()
                },
            )
            PlayerIconButton(
                icon = BilumeIcons.Send,
                contentDescription = "发送弹幕",
                onClick = {
                    onResetHide()
                    actions.onOpenDanmakuSend()
                },
            )
            PlayerIconButton(
                icon = if (isFullscreen) BilumeIcons.FullscreenExit else BilumeIcons.Fullscreen,
                contentDescription = if (isFullscreen) "退出全屏" else "全屏",
                onClick = onToggleFullscreen,
            )
        }
    }
}

@Composable
private fun PositionText(
    positionMs: StateFlow<Long>,
    dragValue: State<Float?>,
    modifier: Modifier = Modifier,
) {
    val position by positionMs.collectAsStateWithLifecycle()
    val shownPosition = dragValue.value?.toLong() ?: position
    Text(
        text = formatPlaybackTime(shownPosition),
        style = MaterialTheme.typography.labelMediumEmphasized.copy(fontFeatureSettings = "tnum"),
        color = Color.White,
        modifier = modifier,
    )
}

@Composable
private fun PositionSlider(
    positionMs: StateFlow<Long>,
    dragValue: MutableState<Float?>,
    durationMs: Long,
    colors: SliderColors,
    onSeek: (Long) -> Unit,
    onResetHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val position by positionMs.collectAsStateWithLifecycle()
    val shownPosition = dragValue.value?.toLong() ?: position
    val duration = durationMs.coerceAtLeast(1L)
    Slider(
        value = shownPosition.toFloat().coerceIn(0f, duration.toFloat()),
        onValueChange = {
            dragValue.value = it
            onResetHide()
        },
        onValueChangeFinished = {
            dragValue.value?.let { onSeek(it.toLong()) }
            dragValue.value = null
            onResetHide()
        },
        valueRange = 0f..duration.toFloat(),
        enabled = durationMs > 0L,
        colors = colors,
        modifier = modifier.semantics { contentDescription = "播放进度" },
    )
}

@Composable
private fun PlayerTextButton(
    text: String,
    description: String,
    onClick: () -> Unit,
    containerColor: Color = PlayerControlContainer,
    contentColor: Color = Color.White,
) {
    PlayerPillButton(
        text = text,
        onClick = onClick,
        contentDescription = description,
        containerColor = containerColor,
        contentColor = contentColor,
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
    containerColor: Color = PlayerControlContainer,
    contentColor: Color = Color.White,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 48.dp)
            .defaultMinSize(minWidth = 48.dp)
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        if (icon != null) {
            BilumeIcon(
                icon = icon,
                contentDescription = null,
                size = 18.dp,
                tint = contentColor,
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLargeEmphasized,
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
) {
    FilledIconButton(
        onClick = onClick,
        modifier = modifier,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = PlayerControlContainer,
            contentColor = Color.White,
        ),
    ) {
        BilumeIcon(
            icon = icon,
            contentDescription = contentDescription,
            size = 22.dp,
            tint = Color.White,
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
    Column(
        modifier = modifier
            .padding(16.dp)
            .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message.title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = Color.White,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = message.description,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
        if (message.nextAction == UiNextAction.Login || state.error.isLoginRelated() || message.canRetry) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message.nextAction == UiNextAction.Login || state.error.isLoginRelated()) {
                    PlayerPillButton(text = "登录", onClick = actions.onLogin)
                }
                if (message.canRetry) {
                    PlayerPillButton(text = "重试", onClick = actions.onRetry)
                }
            }
        }
    }
}

@Composable
private fun PlayerEndedOverlay(
    actions: PlayerActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(16.dp)
            .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "播放结束",
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = Color.White,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayerPillButton(text = "重播", onClick = actions.onReplay)
            PlayerPillButton(text = "下一个", onClick = actions.onNext)
        }
    }
}

@Composable
private fun GestureFeedback(
    hud: androidx.compose.runtime.State<GestureHud?>,
    preview: androidx.compose.runtime.State<SeekPreview?>,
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
        color = Color.Black.copy(alpha = 0.65f),
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
            color = Color.White,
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
        // 暂停 seek 或暂停切轨时也要按当前位置更新；不依赖播放状态，也不使用每帧轮询。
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
