package app.bilume.feature.video

import android.app.Activity
import android.app.PictureInPictureParams
import androidx.activity.ComponentActivity
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.View
import android.util.Rational
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import app.bilume.core.player.PlayerState
import app.bilume.core.player.media3.DevicePlaybackCapabilities
import app.bilume.core.player.media3.PlayerKeepScreenOn
import app.bilume.core.player.media3.PlayerStatusBarIcons
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMediaTheme
import app.bilume.core.designsystem.BilumeInlineStateMessage
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumePointerSource
import app.bilume.core.designsystem.LocalPointerSource
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeSharedBounds
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.ui.videoCardBoundsKey
import app.bilume.core.designsystem.rememberBilumeWidthClass
import app.bilume.core.navigation.VideoRoute
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val VIDEO_TAB_INFO = 0
private const val VIDEO_TAB_COMMENTS = 1
private const val VIDEO_TAB_RELATED = 2
private const val VIDEO_TAB_COUNT = 3

private enum class VideoNormalLayoutMode { SinglePane, TwoPane }

private data class IntRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

/** Scroll owners are hoisted so pager pages can leave composition without losing position. */
private class VideoPagerScrollController(
    val infoScrollState: androidx.compose.foundation.ScrollState,
    val commentsListState: LazyListState,
    val relatedListState: LazyListState,
) {
    var activePage by mutableIntStateOf(VIDEO_TAB_INFO)

    fun scrollActivePage(dragDeltaY: Float): Boolean {
        val delta = -dragDeltaY
        val consumed = when (activePage) {
            VIDEO_TAB_INFO -> infoScrollState.dispatchRawDelta(delta)
            VIDEO_TAB_COMMENTS -> commentsListState.dispatchRawDelta(delta)
            else -> relatedListState.dispatchRawDelta(delta)
        }
        return abs(consumed) > 0.01f
    }
}

/**
 * Video detail and playback page.
 *
 * The player is always the third child of one fixed [Layout]. Normal, two-pane, fullscreen, and PiP
 * presentations only remeasure and reposition that child, so the media3 surface and danmaku session
 * are not remounted when fullscreen or the width breakpoint changes.
 */
@Composable
fun VideoScreen(
    route: VideoRoute,
    viewModel: VideoViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onLogin: () -> Unit = {},
    onUserClick: (Long) -> Unit = {},
    onOpenComments: (() -> Unit)? = null,
    onTwoPaneChange: (Boolean) -> Unit = {},
    onOpenVideo: ((String) -> Unit)? = null,
    onPlayOfflineVideo: ((String, Long) -> Unit)? = null,
    isActive: Boolean = true,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // 高频播放/弹幕/评论/下载状态在各自消费的子组合中收集，避免细粒度变化重组整棵视频页。
    val commentSheetVisible by remember(viewModel) {
        viewModel.commentSheet.map { it.visible }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.commentSheet.value.visible)

    val context = LocalContext.current
    val activity = LocalActivity.current
    val configuration = LocalConfiguration.current
    val twoPane = useTwoPaneMediaLayout(
        widthDp = currentBilumeContentWidth.value,
        heightDp = configuration.screenHeightDp.toFloat(),
    )

    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var inPip by remember { mutableStateOf(false) }
    var pipEntering by remember { mutableStateOf(false) }
    var playerBounds by remember { mutableStateOf<VideoPipRect?>(null) }
    var showDanmakuSettings by rememberSaveable { mutableStateOf(false) }
    var showTimeline by rememberSaveable { mutableStateOf(false) }
    var showDownloadSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(route) { viewModel.syncRoute(route) }
    val currentOnTwoPaneChange by rememberUpdatedState(onTwoPaneChange)
    LaunchedEffect(twoPane) { currentOnTwoPaneChange(twoPane) }
    DisposableEffect(Unit) {
        onDispose { currentOnTwoPaneChange(false) }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val showPipFailure: () -> Unit = {
        coroutineScope.launch {
            snackbarHostState.showSnackbar("无法进入画中画，已停留在当前页")
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is VideoEvent.Message -> snackbarHostState.showSnackbar(event.text)
                VideoEvent.RequestLogin -> {
                    snackbarHostState.showSnackbar("请先登录")
                    onLogin()
                }
            }
        }
    }

    val buildPipParams: (Boolean) -> PictureInPictureParams = { autoEnter ->
        val ready = viewModel.playerState.value as? PlayerState.Ready
        val params = VideoPipPolicy.params(
            videoWidth = ready?.videoWidth ?: 0,
            videoHeight = ready?.videoHeight ?: 0,
            sourceRectHint = playerBounds,
            autoEnter = autoEnter,
            sdkInt = Build.VERSION.SDK_INT,
        )
        PictureInPictureParams.Builder()
            .setAspectRatio(Rational(params.aspect.width, params.aspect.height))
            .apply {
                params.sourceRect?.let { rect ->
                    setSourceRectHint(android.graphics.Rect(rect.left, rect.top, rect.right, rect.bottom))
                }
                val auto = params.autoEnter
                if (auto != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(auto)
                }
            }
            .build()
    }
    val enterPip: () -> Boolean = {
        val component = activity as? ComponentActivity
        val result = if (component == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            false
        } else {
            try {
                component.enterPictureInPictureMode(buildPipParams(false))
            } catch (_: Throwable) {
                false
            }
        }
        if (result) pipEntering = true
        result
    }

    VideoPipAutoEnterEffect(
        viewModel = viewModel,
        activity = activity,
        inPip = inPip,
        isActive = isActive,
        sourceRectHint = VideoPipPolicy.sourceRectHint(playerBounds),
        buildParams = buildPipParams,
    )

    // Automatic PiP is tied to the user-leave hint, not every ON_PAUSE. Back navigation inside
    // Bilume therefore leaves the page normally instead of unexpectedly converting it to PiP.
    // Android 12+ uses auto-enter params maintained by VideoPipAutoEnterEffect.
    DisposableEffect(activity, viewModel) {
        val component = activity as? ComponentActivity
            ?: return@DisposableEffect onDispose {}
        val listener = Runnable {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return@Runnable
            val state = viewModel.uiState.value
            val playing = viewModel.playerState.value.isPlayingState()
            if (!component.isChangingConfigurations && state.pipAutoEnter && playing) {
                if (enterPip()) {
                    inPip = true
                } else {
                    showPipFailure()
                }
            }
        }
        component.addOnUserLeaveHintListener(listener)
        onDispose { component.removeOnUserLeaveHintListener(listener) }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    if (activity?.isChangingConfigurations == true) {
                        return@LifecycleEventObserver
                    }
                    if (pipEntering || activity?.isInPictureInPictureMode == true) {
                        inPip = true
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (activity?.isChangingConfigurations == true) {
                        return@LifecycleEventObserver
                    }
                    if (pipEntering || activity?.isInPictureInPictureMode == true) {
                        inPip = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    pipEntering = false
                    val pip = activity?.isInPictureInPictureMode == true
                    inPip = pip
                    if (!pip) viewModel.onEnter()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val screenActive by rememberUpdatedState(isActive)
    val holdPlayback = !isActive && !inPip && !pipEntering
    LaunchedEffect(viewModel, isActive, holdPlayback) {
        if (isActive) {
            viewModel.onEnter()
        } else if (holdPlayback) {
            viewModel.onLeave()
        }
    }
    DisposableEffect(viewModel, activity, lifecycleOwner) {
        onDispose {
            if (screenActive &&
                activity?.isChangingConfigurations != true &&
                lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) {
                viewModel.onLeave()
            }
        }
    }

    val immersive = inPip || isFullscreen
    val window = (activity as? androidx.activity.ComponentActivity)?.window
    DisposableEffect(window, immersive) {
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (immersive) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (window != null && immersive) {
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 进入视频页时在支持 HDR 的显示器上申请 HDR 窗口色彩模式；离开页面/退到后台时恢复。
    // 不强制刷新率、不改系统全局，系统栏与 edge-to-edge 仍由上面的窗口效果维护。
    DisposableEffect(window, isActive) {
        val activityWindow = window
        if (activityWindow == null || !isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            !DevicePlaybackCapabilities.resolve(activityWindow.context).hdrSupported
        ) {
            return@DisposableEffect onDispose {}
        }
        val previousColorMode = activityWindow.colorMode
        val changed = runCatching {
            if (previousColorMode != ActivityInfo.COLOR_MODE_HDR) {
                activityWindow.colorMode = ActivityInfo.COLOR_MODE_HDR
            }
        }.isSuccess
        onDispose {
            if (changed) {
                runCatching { activityWindow.colorMode = previousColorMode }
            }
        }
    }

    val view = LocalView.current
    VideoKeepScreenOnEffect(viewModel = viewModel, view = view, isActive = isActive)
    val statusBarOwner = remember { Any() }
    DisposableEffect(window, isActive) {
        val activeWindow = window
        if (activeWindow != null && isActive) {
            PlayerStatusBarIcons.setWhiteIcons(activeWindow, statusBarOwner, whiteIcons = true)
        }
        onDispose {
            if (activeWindow != null) {
                PlayerStatusBarIcons.setWhiteIcons(activeWindow, statusBarOwner, whiteIcons = false)
            }
        }
    }

    // Only a real overlay state enables interception. When none exists the platform owns back and
    // can show/cancel the predictive page preview.
    PredictiveBackHandler(enabled = !inPip && (locked || isFullscreen)) { progress ->
        progress.collect { }
        if (locked) {
            locked = false
        } else {
            isFullscreen = false
        }
    }

    val openVideoAction: (String) -> Unit = { bvid ->
        if (onOpenVideo != null) onOpenVideo(bvid) else viewModel.openVideo(bvid)
    }
    val playerActions = PlayerActions(
        onBack = {
            if (isFullscreen) {
                isFullscreen = false
            } else {
                viewModel.onLeave()
                onBack()
            }
        },
        onLogin = onLogin,
        onTogglePlayPause = { viewModel.togglePlayPause() },
        onSeek = { positionMs -> viewModel.seekTo(positionMs) },
        onSelectQuality = { quality -> viewModel.selectQuality(quality) },
        onSelectCodec = { codec -> viewModel.setCodecPreference(codec) },
        onSelectSpeed = { speed -> viewModel.setSpeed(speed) },
        onBeginTemporarySpeed = { viewModel.beginTemporarySpeed() },
        onEndTemporarySpeed = { viewModel.endTemporarySpeed() },
        onToggleSubtitles = { viewModel.toggleSubtitles() },
        onSelectSubtitle = { lan -> viewModel.selectSubtitle(lan) },
        onSubtitleFontScaleChange = { scale -> viewModel.setSubtitleFontScale(scale) },
        onSubtitlePositionChange = { atTop -> viewModel.setSubtitleAtTop(atTop) },
        onToggleDanmaku = { viewModel.toggleDanmaku() },
        onOpenDanmakuSettings = { showDanmakuSettings = true },
        onEnterPip = { if (!enterPip()) showPipFailure() },
        onRetry = { viewModel.retry() },
        onReplay = { viewModel.replay() },
        onNext = { viewModel.playNext() },
        onSkipMark = { mark -> viewModel.skipMark(mark) },
        onOpenChapters = { showTimeline = true },
    )

    val infoScrollState = rememberScrollState()
    val commentsListState = rememberLazyListState()
    val relatedListState = rememberLazyListState()
    val pagerScrollController = remember(infoScrollState, commentsListState, relatedListState) {
        VideoPagerScrollController(
            infoScrollState = infoScrollState,
            commentsListState = commentsListState,
            relatedListState = relatedListState,
        )
    }
    val fullscreenProgress = animateFloatAsState(
        targetValue = if (immersive) 1f else 0f,
        animationSpec = BilumeMotion.spatialDefault(),
        label = "videoFullscreenProgress",
    )
    // 仅在进度抵达端点时切换布局基座，避免过渡期间每帧重测 Surface 尺寸。
    val panelContentVisible by remember(immersive, fullscreenProgress) {
        derivedStateOf { !immersive || fullscreenProgress.value < 1f }
    }
    val externalPanelOpen = showDanmakuSettings || showTimeline || commentSheetVisible

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        // 非全屏时状态栏位于播放器上沿之外，铺一层与视频舞台同色的底，避免浅色主题露出白条。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
        )
        VideoPlayerHostLayout(
            normalMode = if (twoPane) VideoNormalLayoutMode.TwoPane else VideoNormalLayoutMode.SinglePane,
            immersive = immersive,
            fullscreenProgress = fullscreenProgress,
            modifier = Modifier.fillMaxSize(),
            stage = {
                Box(
                    modifier = Modifier.graphicsLayer {
                        alpha = 1f - fullscreenProgress.value
                    },
                ) {
                    val boundsKey = videoCardBoundsKey(route.bvid)
                    VideoStageBackdrop(
                        modifier = if (boundsKey != null) {
                            Modifier.bilumeSharedBounds(boundsKey)
                        } else {
                            Modifier
                        },
                    )
                }
            },
            panel = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 1f - fullscreenProgress.value }
                        .then(
                            if (immersive) {
                                Modifier
                                    .focusProperties { canFocus = false }
                                    .semantics { invisibleToUser() }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    // Keep the outgoing panel only for the continuity fade. At the resting
                    // fullscreen/PiP state it leaves composition, so no hidden control can retain
                    // keyboard focus; scroll owners and drafts are hoisted in the ViewModel/host.
                    if (panelContentVisible) {
                        VideoTabbedPanel(
                            viewModel = viewModel,
                            uiState = uiState,
                            scrollController = pagerScrollController,
                            twoPane = twoPane,
                            isLoggedIn = uiState.isLoggedIn,
                            onOpenVideo = openVideoAction,
                            onLogin = onLogin,
                            onUserClick = onUserClick,
                            onOpenDownload = {
                                viewModel.refreshDownloads()
                                showDownloadSheet = true
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            },
            player = {
                VideoPlayerSlot(
                    viewModel = viewModel,
                    uiState = uiState,
                    controlsVisible = controlsVisible,
                    onControlsVisibleChange = { controlsVisible = it },
                    locked = locked,
                    onLockedChange = { locked = it },
                    isFullscreen = isFullscreen,
                    onToggleFullscreen = { isFullscreen = !isFullscreen },
                    inPip = inPip,
                    actions = playerActions,
                    externalControlsHold = externalPanelOpen,
                    panelsWide = twoPane,
                    onVerticalPageScroll = if (!twoPane && !isFullscreen) {
                        { deltaY -> pagerScrollController.scrollActivePage(deltaY) }
                    } else {
                        null
                    },
                    onBoundsChanged = { rect ->
                        if (rect != playerBounds) playerBounds = rect
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            },
        )

        BilumeSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
        )

        if (showDanmakuSettings) {
            VideoDanmakuSettingsHost(
                viewModel = viewModel,
                onDismiss = { showDanmakuSettings = false },
                isWide = twoPane,
            )
        }
        if (showTimeline) {
            VideoTimelineSheet(
                marks = uiState.timelineMarks,
                onSeek = { positionMs -> viewModel.seekTo(positionMs) },
                onDismiss = { showTimeline = false },
                isWide = twoPane,
            )
        }
        VideoCommentOverlayHost(
            viewModel = viewModel,
            uiState = uiState,
            onLogin = onLogin,
            isWide = twoPane,
            enabled = onOpenComments == null,
        )
        if (showDownloadSheet) {
            VideoDownloadSheetHost(
                viewModel = viewModel,
                uiState = uiState,
                isWide = twoPane,
                onDismiss = { showDownloadSheet = false },
                onPlayVideo = { bvid, cid ->
                    showDownloadSheet = false
                    val target = onPlayOfflineVideo
                    if (target != null) {
                        target(bvid, cid)
                    } else if (onOpenVideo != null) {
                        onOpenVideo(bvid)
                    } else {
                        viewModel.openVideo(bvid)
                    }
                },
            )
        }
    }
}

/** Creates the ViewModel through the dependency factory; dependencies are assembled by app. */
@Composable
fun VideoScreen(
    route: VideoRoute,
    dependencies: VideoDependencies,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onLogin: () -> Unit = {},
    onUserClick: (Long) -> Unit = {},
    onOpenComments: (() -> Unit)? = null,
    onTwoPaneChange: (Boolean) -> Unit = {},
    onOpenVideo: ((String) -> Unit)? = null,
    onPlayOfflineVideo: ((String, Long) -> Unit)? = null,
    isActive: Boolean = true,
) {
    val viewModel: VideoViewModel = viewModel(
        key = "video:${route.bvid}:${route.cid ?: 0L}:${route.page}",
        factory = VideoViewModel.factory(route, dependencies, initialActive = isActive),
    )
    VideoScreen(
        route = route,
        viewModel = viewModel,
        onBack = onBack,
        modifier = modifier,
        onLogin = onLogin,
        onUserClick = onUserClick,
        onOpenComments = onOpenComments,
        onTwoPaneChange = onTwoPaneChange,
        onOpenVideo = onOpenVideo,
        onPlayOfflineVideo = onPlayOfflineVideo,
        isActive = isActive,
    )
}

@Composable
private fun VideoPlayerHostLayout(
    normalMode: VideoNormalLayoutMode,
    immersive: Boolean,
    fullscreenProgress: State<Float>,
    modifier: Modifier = Modifier,
    stage: @Composable () -> Unit,
    panel: @Composable () -> Unit,
    player: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val topInsetPx = WindowInsets.statusBars.getTop(density)
    val bottomInsetPx = WindowInsets.navigationBars.getBottom(density)
    // 只在动画到达端点时切换测量基座：进入时保持常规布局直到全屏完成，退出时保持全屏
    // 布局直到回到常规位置。过渡中的视觉几何全部由 placement 的 layer 变换完成。
    val baseFullscreen by remember(immersive, fullscreenProgress) {
        derivedStateOf {
            if (immersive) fullscreenProgress.value >= 1f else fullscreenProgress.value > 0f
        }
    }
    Layout(
        modifier = modifier,
        content = {
            Box { stage() }
            Box { panel() }
            Box { player() }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val geometry = calculateVideoGeometry(
            mode = normalMode,
            width = width,
            height = height,
            topInset = topInsetPx,
            bottomInset = bottomInsetPx,
            density = this,
        )
        val normalPlayer = geometry.playerRect
        val fullPlayer = IntRect(0, 0, width, height)
        val baseRect = if (baseFullscreen) fullPlayer else normalPlayer
        val stagePlaceable = if (normalMode == VideoNormalLayoutMode.TwoPane) {
            measurables[0].measure(fixedConstraints(geometry.stageRect))
        } else {
            measurables[0].measure(Constraints.fixed(0, 0))
        }
        val panelPlaceable = measurables[1].measure(fixedConstraints(geometry.panelRect))
        val playerPlaceable = measurables[2].measure(fixedConstraints(baseRect))
        layout(width, height) {
            if (normalMode == VideoNormalLayoutMode.TwoPane) {
                stagePlaceable.place(geometry.stageRect.x, geometry.stageRect.y)
            }
            panelPlaceable.place(geometry.panelRect.x, geometry.panelRect.y)
            playerPlaceable.placeWithLayer(baseRect.x, baseRect.y) {
                val progress = fullscreenProgress.value.coerceIn(0f, 1f)
                val visual = IntRect(
                    x = lerpInt(normalPlayer.x, fullPlayer.x, progress),
                    y = lerpInt(normalPlayer.y, fullPlayer.y, progress),
                    width = lerpInt(normalPlayer.width, fullPlayer.width, progress),
                    height = lerpInt(normalPlayer.height, fullPlayer.height, progress),
                )
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = (visual.x - baseRect.x).toFloat()
                translationY = (visual.y - baseRect.y).toFloat()
                scaleX = if (baseRect.width > 0) {
                    visual.width.toFloat() / baseRect.width
                } else {
                    1f
                }
                scaleY = if (baseRect.height > 0) {
                    visual.height.toFloat() / baseRect.height
                } else {
                    1f
                }
            }
        }
    }
}

private data class VideoGeometry(
    val playerRect: IntRect,
    val stageRect: IntRect,
    val panelRect: IntRect,
)

private fun fixedConstraints(rect: IntRect): Constraints = Constraints.fixed(
    width = rect.width.coerceAtLeast(0),
    height = rect.height.coerceAtLeast(0),
)

private fun lerpInt(start: Int, end: Int, fraction: Float): Int =
    (start + (end - start) * fraction).roundToInt()

private fun calculateVideoGeometry(
    mode: VideoNormalLayoutMode,
    width: Int,
    height: Int,
    topInset: Int,
    bottomInset: Int,
    density: androidx.compose.ui.unit.Density,
): VideoGeometry {
    val availableHeight = (height - topInset - bottomInset).coerceAtLeast(0)
    return when (mode) {
        VideoNormalLayoutMode.SinglePane -> {
            var playerWidth = width.coerceAtLeast(0)
            var playerHeight = (playerWidth * 9f / 16f).roundToInt()
            if (availableHeight > 0 && playerHeight > availableHeight) {
                playerHeight = availableHeight
                playerWidth = (playerHeight * 16f / 9f).roundToInt().coerceAtMost(width)
            }
            val playerX = ((width - playerWidth) / 2).coerceAtLeast(0)
            val player = IntRect(playerX, topInset, playerWidth, playerHeight)
            VideoGeometry(
                playerRect = player,
                stageRect = IntRect(0, 0, 0, 0),
                panelRect = IntRect(
                    x = 0,
                    y = topInset + playerHeight,
                    width = width,
                    height = (availableHeight - playerHeight).coerceAtLeast(0),
                ),
            )
        }
        VideoNormalLayoutMode.TwoPane -> {
            // Right-panel contract: clamp(360dp, 34%, 460dp).
            val rightWidth = with(density) {
                (width * 0.34f).roundToInt().coerceIn(360.dp.roundToPx(), 460.dp.roundToPx())
            }.coerceAtMost(width)
            val leftWidth = (width - rightWidth).coerceAtLeast(0)
            val margin = with(density) { 24.dp.roundToPx() }
            val innerPadding = with(density) { 16.dp.roundToPx() }
            val stageX = margin
            val stageY = topInset + margin
            val stageWidth = (leftWidth - margin * 2).coerceAtLeast(0)
            val stageHeight = (availableHeight - margin * 2).coerceAtLeast(0)
            val maxPlayerWidth = (stageWidth - innerPadding * 2).coerceAtLeast(0)
            val maxPlayerHeight = (stageHeight - innerPadding * 2).coerceAtLeast(0)
            var playerWidth = maxPlayerWidth
            var playerHeight = (playerWidth * 9f / 16f).roundToInt()
            if (maxPlayerHeight > 0 && playerHeight > maxPlayerHeight) {
                playerHeight = maxPlayerHeight
                playerWidth = (playerHeight * 16f / 9f).roundToInt().coerceAtMost(maxPlayerWidth)
            }
            val playerX = stageX + ((stageWidth - playerWidth) / 2).coerceAtLeast(0)
            val playerY = stageY + ((stageHeight - playerHeight) / 2).coerceAtLeast(0)
            VideoGeometry(
                playerRect = IntRect(playerX, playerY, playerWidth, playerHeight),
                stageRect = IntRect(stageX, stageY, stageWidth, stageHeight),
                panelRect = IntRect(
                    x = leftWidth,
                    y = topInset,
                    width = rightWidth,
                    height = availableHeight,
                ),
            )
        }
    }
}

@Composable
private fun VideoPlayerSlot(
    viewModel: VideoViewModel,
    uiState: VideoUiState,
    controlsVisible: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    locked: Boolean,
    onLockedChange: (Boolean) -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    inPip: Boolean,
    actions: PlayerActions,
    externalControlsHold: Boolean,
    panelsWide: Boolean,
    onVerticalPageScroll: ((Float) -> Boolean)?,
    onBoundsChanged: (VideoPipRect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val subtitleState by viewModel.subtitleState.collectAsStateWithLifecycle()
    val danmakuConfig by viewModel.danmakuConfig.collectAsStateWithLifecycle()
    val danmakuSegments by viewModel.danmakuSegments.collectAsStateWithLifecycle()
    val currentDanmakuSegment by viewModel.currentDanmakuSegment.collectAsStateWithLifecycle()
    val skippableMark by viewModel.skippableMark.collectAsStateWithLifecycle()
    Box(
        modifier = modifier.onGloballyPositioned { coordinates ->
            val bounds = coordinates.boundsInWindow()
            onBoundsChanged(
                VideoPipRect(
                    left = bounds.left.roundToInt(),
                    top = bounds.top.roundToInt(),
                    right = bounds.right.roundToInt(),
                    bottom = bounds.bottom.roundToInt(),
                ),
            )
        },
    ) {
        BilumeMediaTheme {
        VideoPlayerPane(
            engine = viewModel.playerEngine,
            playerState = playerState,
            positionMs = viewModel.positionMs,
            uiState = uiState,
            subtitleState = subtitleState,
            danmakuConfig = danmakuConfig,
            danmakuSegments = danmakuSegments,
            currentDanmakuSegment = currentDanmakuSegment,
            skippableMark = skippableMark,
            controlsVisible = controlsVisible,
            onControlsVisibleChange = onControlsVisibleChange,
            locked = locked,
            onLockedChange = onLockedChange,
            isFullscreen = isFullscreen,
            onToggleFullscreen = onToggleFullscreen,
            inPip = inPip,
            actions = actions,
            modifier = Modifier.fillMaxSize(),
            externalControlsHold = externalControlsHold,
            panelsWide = panelsWide,
            onVerticalPageScroll = onVerticalPageScroll,
            coverUrl = uiState.detail?.coverUrl,
        )
        }
    }
}

@Composable
private fun VideoKeepScreenOnEffect(
    viewModel: VideoViewModel,
    view: View,
    isActive: Boolean,
) {
    val playing by remember(viewModel) {
        viewModel.playerState.map { it.isPlayingState() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.playerState.value.isPlayingState())
    val owner = remember { Any() }
    DisposableEffect(view, isActive, playing) {
        PlayerKeepScreenOn.update(view, owner, isActive && playing)
        onDispose { PlayerKeepScreenOn.update(view, owner, false) }
    }
}

private data class VideoPipAutoEnterState(
    val autoEnter: Boolean,
    val playing: Boolean,
    val videoWidth: Int,
    val videoHeight: Int,
)

@Composable
private fun VideoPipAutoEnterEffect(
    viewModel: VideoViewModel,
    activity: Activity?,
    inPip: Boolean,
    isActive: Boolean,
    sourceRectHint: VideoPipRect?,
    buildParams: (Boolean) -> PictureInPictureParams,
) {
    val component = activity as? ComponentActivity ?: return
    if (!VideoPipPolicy.supportsAutoEnter(Build.VERSION.SDK_INT)) return
    val state by remember(viewModel) {
        combine(
            viewModel.uiState.map { it.pipAutoEnter }.distinctUntilChanged(),
            viewModel.playerState.map { playerState ->
                val ready = playerState as? PlayerState.Ready
                Triple(
                    playerState.isPlayingState(),
                    ready?.videoWidth ?: 0,
                    ready?.videoHeight ?: 0,
                )
            }.distinctUntilChanged(),
        ) { autoEnter, playback ->
            VideoPipAutoEnterState(
                autoEnter = autoEnter,
                playing = playback.first,
                videoWidth = playback.second,
                videoHeight = playback.third,
            )
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = VideoPipAutoEnterState(false, false, 0, 0))
    val enabled = VideoPipPolicy.shouldAutoEnter(
        autoEnterEnabled = state.autoEnter,
        isPlaying = state.playing,
        isActive = isActive,
        inPip = inPip,
        sdkInt = Build.VERSION.SDK_INT,
    )
    val latestBuildParams by rememberUpdatedState(buildParams)
    val effectiveSourceRect = remember(sourceRectHint) { VideoPipPolicy.sourceRectHint(sourceRectHint) }
    DisposableEffect(component, enabled, state.videoWidth, state.videoHeight, effectiveSourceRect) {
        runCatching { component.setPictureInPictureParams(latestBuildParams(enabled)) }
        onDispose {
            if (enabled) {
                runCatching { component.setPictureInPictureParams(latestBuildParams(false)) }
            }
        }
    }
}

@Composable
private fun VideoDanmakuSettingsHost(
    viewModel: VideoViewModel,
    onDismiss: () -> Unit,
    isWide: Boolean,
) {
    val prefs by viewModel.danmakuPreferences.collectAsStateWithLifecycle()
    VideoDanmakuSettingsSheet(
        prefs = prefs,
        onUpdate = { transform -> viewModel.updateDanmaku(transform) },
        onDismiss = onDismiss,
        isWide = isWide,
    )
}

@Composable
private fun VideoCommentOverlayHost(
    viewModel: VideoViewModel,
    uiState: VideoUiState,
    onLogin: () -> Unit,
    isWide: Boolean,
    enabled: Boolean,
) {
    val commentSheet by viewModel.commentSheet.collectAsStateWithLifecycle()
    if (enabled && commentSheet.visible) {
        VideoCommentSheet(
            state = commentSheet,
            isLoggedIn = uiState.isLoggedIn,
            onDismiss = { viewModel.closeComments() },
            onSortChange = { sort -> viewModel.setCommentSort(sort) },
            onRefresh = { viewModel.refreshComments() },
            onLoadMore = { viewModel.loadMoreComments() },
            onDraftChange = { text -> viewModel.setCommentDraft(text) },
            onSend = { viewModel.sendComment() },
            onLike = { comment -> viewModel.toggleCommentLike(comment) },
            onDislike = { comment -> viewModel.toggleCommentDislike(comment) },
            onReplyTarget = { comment -> viewModel.setReplyTarget(comment) },
            onLogin = onLogin,
            upAuthorMid = uiState.detail?.up?.mid,
            isWide = isWide,
            onOpenReplies = { comment -> viewModel.openCommentReplies(comment) },
        )
    }
    commentSheet.replyThread?.let { thread ->
        VideoReplyThreadSheet(
            state = thread,
            isLoggedIn = uiState.isLoggedIn,
            onDismiss = { viewModel.closeCommentReplies() },
            onRefresh = { viewModel.refreshCommentReplies() },
            onLoadMore = { viewModel.loadMoreCommentReplies() },
            onDraftChange = { text -> viewModel.setReplyDraft(text) },
            onSend = { viewModel.sendReply() },
            onLike = { reply -> viewModel.toggleReplyLike(reply) },
            onDislike = { reply -> viewModel.toggleReplyDislike(reply) },
            onReplyTarget = { reply -> viewModel.setReplyTargetReply(reply) },
            onRootLike = { comment -> viewModel.toggleCommentLike(comment) },
            onRootDislike = { comment -> viewModel.toggleCommentDislike(comment) },
            onLogin = onLogin,
            upAuthorMid = uiState.detail?.up?.mid,
            isWide = isWide,
        )
    }
}

@Composable
private fun VideoDownloadSheetHost(
    viewModel: VideoViewModel,
    uiState: VideoUiState,
    isWide: Boolean,
    onDismiss: () -> Unit,
    onPlayVideo: (String, Long) -> Unit,
) {
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
    val pages = uiState.detail?.pages.orEmpty()
    val currentPage = pages.firstOrNull { it.cid == uiState.selectedCid } ?: pages.firstOrNull()
    VideoDownloadSheet(
        isWide = isWide,
        detail = uiState.detail,
        initialPage = currentPage,
        initialQuality = uiState.selectedQuality,
        isLoggedIn = uiState.isLoggedIn,
        downloadState = downloadState,
        onDismiss = onDismiss,
        onDownload = { page, quality -> viewModel.downloadPage(page, quality) },
        onPause = viewModel::pauseDownload,
        onResume = viewModel::resumeDownload,
        onRetry = viewModel::retryDownload,
        onRemove = viewModel::removeDownload,
        onPlayVideo = onPlayVideo,
    )
}

@Composable
private fun VideoStageBackdrop(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
    )
}

@Composable
private fun VideoTabbedPanel(
    viewModel: VideoViewModel,
    uiState: VideoUiState,
    scrollController: VideoPagerScrollController,
    twoPane: Boolean,
    isLoggedIn: Boolean,
    onOpenVideo: (String) -> Unit,
    onLogin: () -> Unit,
    onUserClick: (Long) -> Unit,
    onOpenDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val initialPage = viewModel.selectedVideoTab.collectAsStateWithLifecycle().value
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, VIDEO_TAB_COUNT - 1),
        pageCount = { VIDEO_TAB_COUNT },
    )
    val coroutineScope = rememberCoroutineScope()
    val tabFocusRequesters = remember { List(VIDEO_TAB_COUNT) { FocusRequester() } }
    val selectPage: (Int) -> Unit = { page ->
        coroutineScope.launch {
            pagerState.animateScrollToPage(page.coerceIn(0, VIDEO_TAB_COUNT - 1))
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        scrollController.activePage = pagerState.currentPage
        viewModel.selectVideoTab(pagerState.currentPage)
        if (pagerState.currentPage == VIDEO_TAB_COMMENTS) {
            viewModel.ensureCommentsLoaded()
        }
    }

    val reduceMotion = rememberReduceMotion()
    val pointerSource = LocalPointerSource.current

    Column(modifier = modifier.background(MaterialTheme.colorScheme.surface)) {
        SecondaryTabRow(
            selectedTabIndex = pagerState.currentPage,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            indicator = {
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorLayout { measurable, constraints, tabPositions ->
                        if (tabPositions.isEmpty()) {
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) {
                                placeable.placeRelative(0, 0)
                            }
                        } else {
                            val lastIndex = tabPositions.lastIndex
                            val offset = pagerState.currentPageOffsetFraction
                                .takeIf { it.isFinite() }
                                ?: 0f
                            val pos = (pagerState.currentPage + offset)
                                .coerceIn(0f, lastIndex.toFloat())
                            val lowIndex = pos.toInt().coerceIn(0, lastIndex)
                            val highIndex = (lowIndex + 1).coerceAtMost(lastIndex)
                            val t = (pos - lowIndex).coerceIn(0f, 1f)
                            // Trailing edge catches up quadratically while the leading edge tracks the
                            // finger; the indicator stretches mid-swipe and settles exactly on the tab.
                            val leadT = t
                            val trailT = if (reduceMotion) t else t * t
                            val leftT = trailT
                            val rightT = leadT
                            val lowTab = tabPositions[lowIndex]
                            val highTab = tabPositions[highIndex]
                            val lowLeft = lowTab.left.toPx()
                            val lowRight = lowLeft + lowTab.width.toPx()
                            val highLeft = highTab.left.toPx()
                            val highRight = highLeft + highTab.width.toPx()
                            val leftPx = lowLeft + (highLeft - lowLeft) * leftT
                            val rightPx = lowRight + (highRight - lowRight) * rightT
                            val indicatorWidth = (rightPx - leftPx).roundToInt().coerceAtLeast(1)
                            val placeable = measurable.measure(
                                constraints.copy(
                                    minWidth = indicatorWidth,
                                    maxWidth = indicatorWidth,
                                ),
                            )
                            layout(constraints.maxWidth, placeable.height) {
                                placeable.placeRelative(leftPx.roundToInt(), 0)
                            }
                        }
                    },
                    height = 3.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            },
            divider = {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            },
        ) {
            VideoTab(
                text = "简介",
                pageIndex = VIDEO_TAB_INFO,
                selected = pagerState.currentPage == VIDEO_TAB_INFO,
                onClick = { selectPage(VIDEO_TAB_INFO) },
                onKeyboardSelect = selectPage,
                focusRequester = tabFocusRequesters[VIDEO_TAB_INFO],
                onKeyboardFocusTarget = { target -> tabFocusRequesters[target].requestFocus() },
            )
            VideoTab(
                text = "评论",
                pageIndex = VIDEO_TAB_COMMENTS,
                selected = pagerState.currentPage == VIDEO_TAB_COMMENTS,
                onClick = { selectPage(VIDEO_TAB_COMMENTS) },
                onKeyboardSelect = selectPage,
                focusRequester = tabFocusRequesters[VIDEO_TAB_COMMENTS],
                onKeyboardFocusTarget = { target -> tabFocusRequesters[target].requestFocus() },
            )
            VideoTab(
                text = "推荐",
                pageIndex = VIDEO_TAB_RELATED,
                selected = pagerState.currentPage == VIDEO_TAB_RELATED,
                onClick = { selectPage(VIDEO_TAB_RELATED) },
                onKeyboardSelect = selectPage,
                focusRequester = tabFocusRequesters[VIDEO_TAB_RELATED],
                onKeyboardFocusTarget = { target -> tabFocusRequesters[target].requestFocus() },
            )
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .blockMousePagerDrag(shouldBlockPagerMouseDrag(pointerSource, twoPane)),
            key = { it },
        ) { page ->
            val active = page == pagerState.currentPage
            // Inactive pages leave composition after the page transition. Their scroll owners are
            // hoisted above the pager, so this keeps hidden controls out of both accessibility and
            // keyboard traversal without losing each page's scroll position.
            val contentVisible = active || pagerState.isScrollInProgress
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (active) {
                            Modifier
                        } else {
                            Modifier
                                .focusProperties { canFocus = false }
                                .semantics { invisibleToUser() }
                        },
                    ),
            ) {
                if (contentVisible) {
                    when (page) {
                        VIDEO_TAB_INFO -> VideoInfoPage(
                            viewModel = viewModel,
                            uiState = uiState,
                            onLogin = onLogin,
                            onUserClick = onUserClick,
                            onOpenDownload = onOpenDownload,
                            scrollState = scrollController.infoScrollState,
                        )
                        VIDEO_TAB_COMMENTS -> {
                            val commentSheet by viewModel.commentSheet.collectAsStateWithLifecycle()
                            VideoCommentsPage(
                            state = commentSheet,
                            isLoggedIn = isLoggedIn,
                            upAuthorMid = uiState.detail?.up?.mid,
                            onSortChange = { sort -> viewModel.setCommentSort(sort) },
                            onRefresh = { viewModel.refreshComments() },
                            onLoadMore = { viewModel.loadMoreComments() },
                            onDraftChange = { text -> viewModel.setCommentDraft(text) },
                            onSend = { viewModel.sendComment() },
                            onLike = { comment -> viewModel.toggleCommentLike(comment) },
                            onDislike = { comment -> viewModel.toggleCommentDislike(comment) },
                            onReplyTarget = { comment -> viewModel.setReplyTarget(comment) },
                            onLogin = onLogin,
                            listState = scrollController.commentsListState,
                            modifier = Modifier.fillMaxSize(),
                            onOpenReplies = { comment -> viewModel.openCommentReplies(comment) },
                            )
                        }
                        else -> VideoRelatedPage(
                            viewModel = viewModel,
                            uiState = uiState,
                            onOpenVideo = onOpenVideo,
                            onLogin = onLogin,
                            listState = scrollController.relatedListState,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoTab(
    text: String,
    pageIndex: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onKeyboardSelect: (Int) -> Unit,
    focusRequester: FocusRequester,
    onKeyboardFocusTarget: (Int) -> Unit,
) {
    Tab(
        selected = selected,
        onClick = onClick,
        modifier = Modifier
            .focusRequester(focusRequester)
            .bilumeFocusBorder(MaterialTheme.shapes.small)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val target = when (event.key) {
                    Key.DirectionLeft -> (pageIndex - 1 + VIDEO_TAB_COUNT) % VIDEO_TAB_COUNT
                    Key.DirectionRight -> (pageIndex + 1) % VIDEO_TAB_COUNT
                    Key.MoveHome -> 0
                    Key.MoveEnd -> VIDEO_TAB_COUNT - 1
                    else -> return@onPreviewKeyEvent false
                }
                onKeyboardSelect(target)
                onKeyboardFocusTarget(target)
                true
            },
        selectedContentColor = MaterialTheme.colorScheme.onSurface,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        text = {
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
            )
        },
    )
}

@Composable
private fun VideoInfoPage(
    viewModel: VideoViewModel,
    uiState: VideoUiState,
    onLogin: () -> Unit,
    onUserClick: (Long) -> Unit,
    onOpenDownload: () -> Unit,
    scrollState: androidx.compose.foundation.ScrollState,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(bottom = 24.dp),
    ) {
        val detail = uiState.detail
        when {
            detail == null && uiState.detailError != null -> {
                PanelStateContainer {
                    BilumeStateMessage(
                        state = uiState.detailError.toBilumeState(canRetry = true),
                        onRetry = if (uiState.detailError.nextAction == app.bilume.core.ui.UiNextAction.Login) {
                            onLogin
                        } else {
                            { viewModel.retryDetail() }
                        },
                        retryLabel = if (uiState.detailError.nextAction == app.bilume.core.ui.UiNextAction.Login) {
                            "登录"
                        } else {
                            "重试"
                        },
                    )
                }
            }
            detail == null -> {
                PanelStateContainer {
                    BilumeStateMessage(state = BilumeState.Loading)
                }
            }
            else -> {
                VideoInfoSection(
                    uiState = uiState,
                    onPageSelected = { page -> viewModel.selectPage(page) },
                    onUserClick = onUserClick,
                    onToggleLike = { viewModel.toggleLike() },
                    onAddCoin = { viewModel.addCoin() },
                    onToggleFavorite = { viewModel.toggleFavorite() },
                    onForward = { viewModel.addToWatchLater() },
                    onShare = { shareVideo(context, detail) },
                    onToggleFollow = { viewModel.toggleFollow() },
                    onDownload = onOpenDownload,
                )
            }
        }
    }
}

@Composable
private fun VideoRelatedPage(
    viewModel: VideoViewModel,
    uiState: VideoUiState,
    onOpenVideo: (String) -> Unit,
    onLogin: () -> Unit,
    listState: LazyListState,
) {
    val relatedError = uiState.relatedError
    when {
        uiState.detail == null && uiState.detailError != null -> {
            BilumeStateMessage(
                state = uiState.detailError.toBilumeState(canRetry = true),
                onRetry = if (uiState.detailError.nextAction == app.bilume.core.ui.UiNextAction.Login) {
                    onLogin
                } else {
                    { viewModel.retryDetail() }
                },
                retryLabel = if (uiState.detailError.nextAction == app.bilume.core.ui.UiNextAction.Login) {
                    "登录"
                } else {
                    "重试"
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        uiState.detail == null -> {
            BilumeStateMessage(
                state = BilumeState.Loading,
                modifier = Modifier.fillMaxSize(),
            )
        }
        uiState.relatedLoading && uiState.related.isEmpty() -> {
            RelatedLoadingIndicator(
                text = "正在加载相关推荐",
                modifier = Modifier.fillMaxSize(),
            )
        }
        uiState.related.isEmpty() && relatedError != null -> {
            BilumeStateMessage(
                state = relatedError.toBilumeState(canRetry = true),
                onRetry = { viewModel.refreshRelated() },
                retryLabel = "刷新",
                modifier = Modifier.fillMaxSize(),
            )
        }
        uiState.related.isEmpty() -> {
            BilumeStateMessage(
                state = BilumeState.Empty(
                    title = "暂无相关推荐",
                    description = "稍后再来看看",
                    icon = BilumeIcons.OndemandVideo,
                    actionLabel = "刷新",
                ),
                onRetry = { viewModel.refreshRelated() },
                modifier = Modifier.fillMaxSize(),
            )
        }
        else -> {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (uiState.relatedLoading) {
                    item(key = "related-refreshing", contentType = "status") {
                        RelatedLoadingIndicator(
                            text = "正在刷新相关推荐",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                        )
                    }
                } else if (relatedError != null) {
                    item(key = "related-error", contentType = "error") {
                        BilumeInlineStateMessage(
                            state = relatedError.toBilumeState(canRetry = true),
                            onRetry = { viewModel.refreshRelated() },
                        )
                    }
                }
                items(
                    items = uiState.related,
                    key = { it.bvid },
                    contentType = { "related" },
                ) { summary ->
                    VideoRelatedItem(
                        summary = summary,
                        onClick = onOpenVideo,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun RelatedLoadingIndicator(
    text: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BilumeLoading()
        Text(
            text = text,
            modifier = Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PanelStateContainer(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 320.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** 双栏布局下仅鼠标拖动不翻页；触控、笔、键盘和无障碍动作保持原样。 */
internal fun shouldBlockPagerMouseDrag(
    pointerSource: BilumePointerSource,
    twoPane: Boolean,
): Boolean = twoPane && pointerSource == BilumePointerSource.Mouse

/**
 * 在 Initial 阶段吃掉鼠标按下后的水平拖动，避免 pager 的 scrollable 进入拖动状态。
 * 只拦截鼠标且只拦截水平拖动，不改 `userScrollEnabled`，所以键盘与无障碍滚动动作不受影响。
 */
private fun Modifier.blockMousePagerDrag(enabled: Boolean): Modifier =
    if (enabled) {
        pointerInput(Unit) {
            awaitPointerEventScope {
                var pressed = false
                var horizontalDrag = false
                var startX = 0f
                var startY = 0f
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.type == PointerType.Mouse }
                    if (change == null || !change.pressed) {
                        pressed = false
                        horizontalDrag = false
                        continue
                    }
                    if (!pressed) {
                        pressed = true
                        startX = change.position.x
                        startY = change.position.y
                    }
                    val dx = change.position.x - startX
                    val dy = change.position.y - startY
                    if (!horizontalDrag &&
                        abs(dx) > viewConfiguration.touchSlop &&
                        abs(dx) >= abs(dy)
                    ) {
                        horizontalDrag = true
                    }
                    if (horizontalDrag) {
                        event.changes
                            .filter { it.type == PointerType.Mouse }
                            .forEach { it.consume() }
                    }
                }
            }
        }
    } else {
        this
    }
