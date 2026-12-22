package app.bilume.feature.video

import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.util.Rational
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.rememberBilumeWidthClass
import app.bilume.core.navigation.VideoRoute
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage

/**
 * 视频详情与播放页（T09/T13 消费端）。
 *
 * 依赖由调用方通过 [VideoViewModel] 或 [VideoDependencies] 注入；页面不直接访问网络或数据库。
 * 双栏布局判定通过 [useTwoPaneMediaLayout] 完成，结果经 [onTwoPaneChange] 通知外层壳。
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
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val subtitleState by viewModel.subtitleState.collectAsStateWithLifecycle()
    val danmakuConfig by viewModel.danmakuConfig.collectAsStateWithLifecycle()
    val danmakuSegments by viewModel.danmakuSegments.collectAsStateWithLifecycle()
    val currentDanmakuSegment by viewModel.currentDanmakuSegment.collectAsStateWithLifecycle()
    val skippableMark by viewModel.skippableMark.collectAsStateWithLifecycle()
    val danmakuPrefs by viewModel.danmakuPreferences.collectAsStateWithLifecycle()
    val danmakuSendState by viewModel.danmakuSendState.collectAsStateWithLifecycle()
    val commentSheet by viewModel.commentSheet.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val activity = LocalActivity.current
    val configuration = LocalConfiguration.current
    val widthClass = rememberBilumeWidthClass()
    val twoPane = useTwoPaneMediaLayout(
        widthDp = configuration.screenWidthDp.toFloat(),
        heightDp = configuration.screenHeightDp.toFloat(),
    )
    val horizontalPadding = widthClass.horizontalPadding

    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var inPip by remember { mutableStateOf(false) }
    var pipEntering by remember { mutableStateOf(false) }
    var showDanmakuSettings by rememberSaveable { mutableStateOf(false) }
    var showDanmakuSend by rememberSaveable { mutableStateOf(false) }
    var showTimeline by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(route) { viewModel.syncRoute(route) }
    val currentOnTwoPaneChange by rememberUpdatedState(onTwoPaneChange)
    LaunchedEffect(twoPane) { currentOnTwoPaneChange(twoPane) }
    DisposableEffect(Unit) {
        onDispose { currentOnTwoPaneChange(false) }
    }

    val snackbarHostState = remember { SnackbarHostState() }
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

    val enterPip: () -> Boolean = {
        val component = activity as? androidx.activity.ComponentActivity
        val result = if (component == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            false
        } else {
            try {
                component.enterPictureInPictureMode(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build(),
                )
            } catch (_: Throwable) {
                false
            }
        }
        if (result) pipEntering = true
        result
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
                        return@LifecycleEventObserver
                    }
                    val state = viewModel.uiState.value
                    val playing = viewModel.playerState.value.isPlayingState()
                    if (state.pipAutoEnter && playing) {
                        if (enterPip()) {
                            inPip = true
                        } else {
                            viewModel.onLeave()
                        }
                    } else {
                        viewModel.onLeave()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    pipEntering = false
                    inPip = activity?.isInPictureInPictureMode == true
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val window = (activity as? androidx.activity.ComponentActivity)?.window
    val immersive = isFullscreen && !inPip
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

    val playing = playerState.isPlayingState()
    DisposableEffect(window, playing) {
        if (window != null) {
            if (playing) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            if (window != null && playing) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    BackHandler(enabled = !inPip) {
        when {
            locked -> locked = false
            isFullscreen -> isFullscreen = false
            controlsVisible -> controlsVisible = false
            else -> {
                viewModel.onLeave()
                onBack()
            }
        }
    }

    val openCommentsAction: () -> Unit = {
        if (onOpenComments != null) onOpenComments() else viewModel.openComments()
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
        onToggleDanmaku = { viewModel.toggleDanmaku() },
        onOpenDanmakuSettings = { showDanmakuSettings = true },
        onOpenDanmakuSend = { showDanmakuSend = true },
        onEnterPip = { if (enterPip()) Unit },
        onRetry = { viewModel.retry() },
        onReplay = { viewModel.replay() },
        onNext = { viewModel.playNext() },
        onSkipMark = { mark -> viewModel.skipMark(mark) },
        onOpenChapters = { showTimeline = true },
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        when {
            inPip || isFullscreen -> {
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
                    onControlsVisibleChange = { controlsVisible = it },
                    locked = locked,
                    onLockedChange = { locked = it },
                    isFullscreen = isFullscreen,
                    onToggleFullscreen = { isFullscreen = !isFullscreen },
                    inPip = inPip,
                    actions = playerActions,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    if (twoPane) {
                        TwoPaneVideoContent(
                            viewModel = viewModel,
                            uiState = uiState,
                            playerState = playerState,
                            subtitleState = subtitleState,
                            danmakuConfig = danmakuConfig,
                            danmakuSegments = danmakuSegments,
                            currentDanmakuSegment = currentDanmakuSegment,
                            skippableMark = skippableMark,
                            controlsVisible = controlsVisible,
                            onControlsVisibleChange = { controlsVisible = it },
                            locked = locked,
                            onLockedChange = { locked = it },
                            isFullscreen = isFullscreen,
                            onToggleFullscreen = { isFullscreen = !isFullscreen },
                            playerActions = playerActions,
                            horizontalPadding = horizontalPadding,
                            openCommentsAction = openCommentsAction,
                            openVideoAction = openVideoAction,
                            onLogin = onLogin,
                            onUserClick = onUserClick,
                        )
                    } else {
                        SinglePaneVideoContent(
                            viewModel = viewModel,
                            uiState = uiState,
                            playerState = playerState,
                            subtitleState = subtitleState,
                            danmakuConfig = danmakuConfig,
                            danmakuSegments = danmakuSegments,
                            currentDanmakuSegment = currentDanmakuSegment,
                            skippableMark = skippableMark,
                            controlsVisible = controlsVisible,
                            onControlsVisibleChange = { controlsVisible = it },
                            locked = locked,
                            onLockedChange = { locked = it },
                            isFullscreen = isFullscreen,
                            onToggleFullscreen = { isFullscreen = !isFullscreen },
                            playerActions = playerActions,
                            horizontalPadding = horizontalPadding,
                            openCommentsAction = openCommentsAction,
                            openVideoAction = openVideoAction,
                            onLogin = onLogin,
                            onUserClick = onUserClick,
                        )
                    }
                }
            }
        }

        BilumeSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
        )

        if (showDanmakuSettings) {
            VideoDanmakuSettingsSheet(
                prefs = danmakuPrefs,
                onUpdate = { transform -> viewModel.updateDanmaku(transform) },
                onDismiss = { showDanmakuSettings = false },
            )
        }
        if (showDanmakuSend) {
            VideoDanmakuSendSheet(
                cid = uiState.selectedCid,
                state = danmakuSendState,
                isLoggedIn = uiState.isLoggedIn,
                onDraftChange = { content, mode -> viewModel.updateDanmakuDraft(content, mode) },
                onClearDraft = { viewModel.clearDanmakuDraft() },
                onSend = { content, mode -> viewModel.sendDanmaku(content, mode) },
                onDismiss = { showDanmakuSend = false },
                onLogin = onLogin,
            )
        }
        if (showTimeline) {
            VideoTimelineSheet(
                marks = uiState.timelineMarks,
                onSeek = { positionMs -> viewModel.seekTo(positionMs) },
                onDismiss = { showTimeline = false },
            )
        }
        if (commentSheet.visible && onOpenComments == null) {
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
                onReplyTarget = { comment -> viewModel.setReplyTarget(comment) },
                onLogin = onLogin,
            )
        }
    }
}

/** 通过工厂创建 ViewModel 的便捷重载；依赖由 app 组装后传入。 */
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
) {
    val viewModel: VideoViewModel = viewModel(
        key = "video:${route.bvid}:${route.cid ?: 0L}:${route.page}",
        factory = VideoViewModel.factory(route, dependencies),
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
    )
}

@Composable
private fun SinglePaneVideoContent(
    viewModel: VideoViewModel,
    uiState: VideoUiState,
    playerState: app.bilume.core.player.PlayerState,
    subtitleState: app.bilume.core.player.SubtitleState,
    danmakuConfig: app.bilume.core.danmaku.DanmakuConfig,
    danmakuSegments: Map<Int, List<app.bilume.core.danmaku.Danmaku>>,
    currentDanmakuSegment: Int,
    skippableMark: app.bilume.core.player.TimelineMark?,
    controlsVisible: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    locked: Boolean,
    onLockedChange: (Boolean) -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    playerActions: PlayerActions,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    openCommentsAction: () -> Unit,
    openVideoAction: (String) -> Unit,
    onLogin: () -> Unit,
    onUserClick: (Long) -> Unit,
) {
    val context = LocalContext.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "player", contentType = "player") {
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
                inPip = false,
                actions = playerActions,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
            )
        }
        val detail = uiState.detail
        when {
            detail == null && uiState.detailError != null -> {
                item(key = "detail-error", contentType = "state") {
                    VideoDetailError(
                        error = uiState.detailError,
                        onRetry = { viewModel.retryDetail() },
                        onLogin = onLogin,
                        horizontalPadding = horizontalPadding,
                    )
                }
            }
            detail == null -> {
                item(key = "detail-loading", contentType = "state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BilumeLoading()
                    }
                }
            }
            else -> {
                item(key = "info", contentType = "info") {
                    VideoInfoSection(
                        uiState = uiState,
                        onPageSelected = { page -> viewModel.selectPage(page) },
                        onUserClick = onUserClick,
                        onToggleLike = { viewModel.toggleLike() },
                        onAddCoin = { viewModel.addCoin() },
                        onToggleFavorite = { viewModel.toggleFavorite() },
                        onForward = { viewModel.forwardVideo() },
                        onShare = { shareVideo(context, detail) },
                        onToggleFollow = { viewModel.toggleFollow() },
                    )
                }
                item(key = "comments-preview", contentType = "comments") {
                    VideoCommentsPreviewSection(
                        uiState = uiState,
                        onOpenComments = openCommentsAction,
                        onRetry = { viewModel.refreshCommentsPreview() },
                        onLike = { comment -> viewModel.toggleCommentLike(comment) },
                    )
                }
                item(key = "related-header", contentType = "header") {
                    Text(
                        text = "相关推荐",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(
                            start = horizontalPadding,
                            end = horizontalPadding,
                            top = 12.dp,
                            bottom = 8.dp,
                        ),
                    )
                }
                if (uiState.related.isEmpty()) {
                    item(key = "related-empty", contentType = "state") {
                        Text(
                            text = "暂无相关推荐",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 12.dp),
                        )
                    }
                } else {
                    items(
                        items = uiState.related,
                        key = { "related:${it.bvid}" },
                        contentType = { "related" },
                    ) { summary ->
                        VideoRelatedItem(
                            summary = summary,
                            onClick = openVideoAction,
                            modifier = Modifier.padding(
                                horizontal = horizontalPadding,
                                vertical = 4.dp,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TwoPaneVideoContent(
    viewModel: VideoViewModel,
    uiState: VideoUiState,
    playerState: app.bilume.core.player.PlayerState,
    subtitleState: app.bilume.core.player.SubtitleState,
    danmakuConfig: app.bilume.core.danmaku.DanmakuConfig,
    danmakuSegments: Map<Int, List<app.bilume.core.danmaku.Danmaku>>,
    currentDanmakuSegment: Int,
    skippableMark: app.bilume.core.player.TimelineMark?,
    controlsVisible: Boolean,
    onControlsVisibleChange: (Boolean) -> Unit,
    locked: Boolean,
    onLockedChange: (Boolean) -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    playerActions: PlayerActions,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    openCommentsAction: () -> Unit,
    openVideoAction: (String) -> Unit,
    onLogin: () -> Unit,
    onUserClick: (Long) -> Unit,
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(3f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
        ) {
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
                inPip = false,
                actions = playerActions,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
            )
            val detail = uiState.detail
            when {
                detail == null && uiState.detailError != null -> {
                    VideoDetailError(
                        error = uiState.detailError,
                        onRetry = { viewModel.retryDetail() },
                        onLogin = onLogin,
                        horizontalPadding = horizontalPadding,
                    )
                }
                detail == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BilumeLoading()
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
                        onForward = { viewModel.forwardVideo() },
                        onShare = { shareVideo(context, detail) },
                        onToggleFollow = { viewModel.toggleFollow() },
                        modifier = Modifier.padding(bottom = 24.dp),
                    )
                }
            }
        }
        LazyColumn(
            modifier = Modifier
                .weight(2f)
                .fillMaxHeight(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            val detail = uiState.detail
            if (detail != null) {
                item(key = "comments-preview", contentType = "comments") {
                    VideoCommentsPreviewSection(
                        uiState = uiState,
                        onOpenComments = openCommentsAction,
                        onRetry = { viewModel.refreshCommentsPreview() },
                        onLike = { comment -> viewModel.toggleCommentLike(comment) },
                    )
                }
                item(key = "related-header", contentType = "header") {
                    Text(
                        text = "相关推荐",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(
                            start = horizontalPadding,
                            end = horizontalPadding,
                            top = 12.dp,
                            bottom = 8.dp,
                        ),
                    )
                }
                if (uiState.related.isEmpty()) {
                    item(key = "related-empty", contentType = "state") {
                        Text(
                            text = "暂无相关推荐",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 12.dp),
                        )
                    }
                } else {
                    items(
                        items = uiState.related,
                        key = { "related:${it.bvid}" },
                        contentType = { "related" },
                    ) { summary ->
                        VideoRelatedItem(
                            summary = summary,
                            onClick = openVideoAction,
                            modifier = Modifier.padding(
                                horizontal = horizontalPadding,
                                vertical = 4.dp,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoDetailError(
    error: UiMessage,
    onRetry: () -> Unit,
    onLogin: () -> Unit,
    horizontalPadding: androidx.compose.ui.unit.Dp,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BilumeIcon(
            icon = if (error.nextAction == UiNextAction.Login) BilumeIcons.AccountCircle else BilumeIcons.Warning,
            contentDescription = null,
            size = 40.dp,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = error.title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = error.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(4.dp))
        val loginAction = error.nextAction == UiNextAction.Login
        BilumeButton(
            text = if (loginAction) "登录" else "重试",
            onClick = if (loginAction) onLogin else onRetry,
            style = BilumeButtonStyle.Primary,
            icon = if (loginAction) BilumeIcons.AccountCircle else BilumeIcons.Refresh,
            modifier = Modifier.heightIn(min = 48.dp),
        )
    }
}
