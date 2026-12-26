@file:Suppress("UnstableApiUsage")

package app.bilume.core.player.media3

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import app.bilume.core.common.AppError
import app.bilume.core.network.CdnClient
import app.bilume.core.player.BilumePlayerSurface
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.concurrent.RejectedExecutionException

/**
 * 供 Compose 表面读取底层 Media3 [Player] 的内部通道。
 *
 * 不暴露为公开 API，feature 层仍只依赖 core:player 的契约。
 */
internal interface Media3PlayerAccess {
    val media3PlayerForSurface: Player?
}

/**
 * Media3 播放器引擎（docs/player-engine.md §2、§4、§6）。
 *
 * - 每个实例独占一个 [ExoPlayer]、MediaSource 工厂与 256 MB 磁盘缓存；
 * - 构造、事件回调与公开方法都在主线程执行；后台调用会投递到主线程，缓存初始化投递到
 *   缓存 [Media3Io]，MPD 清单解析/写盘投递到独立的清单 [Media3Io]，互不阻塞；
 * - [load] 支持 DASH（本地 MPD 文件或 URI）、渐进流与外源 HLS 流，`Unavailable` 直接进入错误态；
 * - 渐进流与 HLS 的自定义请求头逐媒体生效，并共用 OkHttp + 缓存传输层；准备/播放失败沿用
 *   [Media3ErrorMapper] 的现有错误类型映射；
 * - 不自动播放，只有调用方传入 `playWhenReady = true` 或调用 [play] 才播放；
 * - [release] 幂等，关闭播放器、缓存与引擎自建的 [CdnClient]；注入的共享客户端归调用方所有，不关闭。
 */
class Media3PlayerEngine internal constructor(
    context: Context,
    config: Media3PlayerConfig,
    cdnClient: CdnClient?,
    cacheDirectory: File?,
    io: Media3Io,
    manifestIo: Media3Io,
) : PlayerEngine, BilumePlayerSurface, Media3PlayerAccess {
    constructor(
        context: Context,
        config: Media3PlayerConfig = Media3PlayerConfig(),
        cdnClient: CdnClient? = null,
        cacheDirectory: File? = null,
    ) : this(
        context = context,
        config = config,
        cdnClient = cdnClient,
        cacheDirectory = cacheDirectory,
        io = Media3Io.create(),
        manifestIo = Media3Io.createManifest(),
    )

    private val applicationContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val manifestStore = Media3DashManifestStore(
        File(applicationContext.cacheDir, Media3PlayerConfig.DEFAULT_MANIFEST_DIRECTORY_NAME),
    )

    private val _state = MutableStateFlow<PlayerState>(PlayerState.Idle)
    override val state: StateFlow<PlayerState> = _state

    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying

    @Volatile
    private var durationMsValue: Long = 0L

    @Volatile
    private var lastKnownPositionMs: Long = 0L

    @Volatile
    private var attached: Boolean = false

    @Volatile
    private var released: Boolean = false

    private val cdnClientToUse: CdnClient
    private val ownsCdnClient: Boolean

    /** 仅供同模块测试确认客户端所有权与释放行为。 */
    internal val cdnClientForTest: CdnClient
        get() = cdnClientToUse
    private val runtime: Media3PlaybackRuntime
    private val player: ExoPlayer
    private val playerListener: Player.Listener

    private var desiredSpeed: Float = 1f
    private var desiredVolume: Float = 1f
    private var fatalError: AppError? = null
    private var reachedReady: Boolean = false
    private var cleanedUp: Boolean = false
    private var tickerRunning: Boolean = false
    private var loadGeneration: Long = 0L
    private var pendingDashManifest: Boolean = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!tickerRunning || released) return
            if (!player.isPlaying) {
                tickerRunning = false
                publishPosition(readPlayerPosition())
                return
            }
            publishPosition(readPlayerPosition())
            mainHandler.postDelayed(this, Media3PlayerConfig.POSITION_UPDATE_INTERVAL_MS)
        }
    }

    init {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "Media3PlayerEngine must be created on the main thread"
        }
        val providedClient = cdnClient
        val client = providedClient ?: CdnClient()
        cdnClientToUse = client
        ownsCdnClient = providedClient == null
        runtime = Media3PlayerFactory.create(
            context = applicationContext,
            config = config,
            cdnClient = client,
            cacheDirectory = cacheDirectory
                ?: Media3PlayerFactory.defaultCacheDirectory(applicationContext),
            io = io,
            manifestIo = manifestIo,
        )
        player = runtime.player
        playerListener = createPlayerListener()
        player.addListener(playerListener)
    }

    override val engine: PlayerEngine
        get() = this

    override val isAttached: Boolean
        get() = attached

    override val durationMs: Long
        get() = durationMsValue

    override val media3PlayerForSurface: Player?
        get() = if (released) null else player

    override fun attach() {
        if (!released) {
            attached = true
        }
    }

    override fun detach() {
        attached = false
    }

    override fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) {
        onMain {
            val start = startPositionMs.coerceAtLeast(0L)
            val generation = ++loadGeneration
            pendingDashManifest = false
            when (media) {
                is PlayableMedia.Unavailable -> failLoad(media.error, start)
                is PlayableMedia.Dash -> loadDash(media, start, playWhenReady, generation)
                is PlayableMedia.Progressive -> loadImmediate(media, start, playWhenReady)
                is PlayableMedia.Hls -> loadImmediate(media, start, playWhenReady)
                is PlayableMedia.Offline -> loadImmediate(media, start, playWhenReady)
            }
        }
    }

    private fun loadImmediate(
        media: PlayableMedia,
        startPositionMs: Long,
        playWhenReady: Boolean,
    ) {
        val source = resolveSource(media)
        if (source == null) {
            failLoad(Media3ErrorMapper.manifestError(), startPositionMs)
        } else {
            applySource(source, startPositionMs, playWhenReady)
        }
    }

    /**
     * DASH 清单解析与写盘放到独立的 [Media3PlaybackRuntime.manifestIo] 后台，不等待缓存初始化；
     * 期间保持 Preparing，完成后仅在未被新 load 取代时装配源。缓存尚未就绪时数据源直接走上游。
     * 解析/写盘或装配失败时按约定回退 progressive，仍不可用则进入 manifest 错误。
     */
    private fun loadDash(
        media: PlayableMedia.Dash,
        startPositionMs: Long,
        playWhenReady: Boolean,
        generation: Long,
    ) {
        beginPendingDashLoad(startPositionMs)
        try {
            runtime.manifestIo.submit {
                val uri = try {
                    when (val target = manifestStore.inspect(media.manifestXml, media.cacheKey)) {
                        is Media3DashManifestStore.Target.Ready -> target.uri
                        is Media3DashManifestStore.Target.WriteFile -> manifestStore.write(target)
                    }
                } catch (exception: Exception) {
                    Log.w(
                        MEDIA3_LOG_TAG,
                        "Failed to inspect or write Dash manifest: ${exception.javaClass.simpleName}",
                    )
                    null
                }
                mainHandler.post {
                    if (released || generation != loadGeneration) return@post
                    pendingDashManifest = false
                    if (uri == null) {
                        applyFallbackOrFail(media, startPositionMs, playWhenReady)
                    } else {
                        val source = createDashSourceOrNull(media, uri)
                        if (source == null) {
                            applyFallbackOrFail(media, startPositionMs, playWhenReady)
                        } else {
                            applySource(source, startPositionMs, playWhenReady)
                        }
                    }
                }
            }
        } catch (exception: RejectedExecutionException) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Media3 IO rejected Dash manifest load: " + exception.javaClass.simpleName,
            )
            pendingDashManifest = false
            applyFallbackOrFail(media, startPositionMs, playWhenReady)
        }
    }

    private fun beginPendingDashLoad(startPositionMs: Long) {
        fatalError = null
        reachedReady = false
        pendingDashManifest = true
        durationMsValue = 0L
        player.stop()
        player.playWhenReady = false
        player.clearMediaItems()
        publishPosition(startPositionMs)
        publishState(PlayerState.Preparing)
        updateTicker(false)
    }

    private fun createDashSourceOrNull(media: PlayableMedia.Dash, uri: Uri): MediaSource? {
        return try {
            val item = MediaItem.Builder()
                .setUri(uri)
                .setMimeType(media.mimeType.ifBlank { PlayableMedia.DASH_MIME_TYPE })
                .setMediaId(media.cacheKey)
                .build()
            runtime.dashSourceFactory.createMediaSource(item)
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Failed to build Dash MediaSource: ${exception.javaClass.simpleName}",
            )
            null
        }
    }

    private fun applyFallbackOrFail(
        media: PlayableMedia.Dash,
        startPositionMs: Long,
        playWhenReady: Boolean,
    ) {
        val fallback = media.fallback
        if (fallback != null) {
            val source = try {
                createProgressiveSource(fallback)
            } catch (exception: Exception) {
                Log.w(
                    MEDIA3_LOG_TAG,
                    "Failed to build fallback MediaSource: ${exception.javaClass.simpleName}",
                )
                null
            }
            if (source != null) {
                applySource(source, startPositionMs, playWhenReady)
                return
            }
        }
        failLoad(Media3ErrorMapper.manifestError(), startPositionMs)
    }

    override fun play() {
        onMain {
            if (fatalError == null) {
                player.play()
                syncState()
            }
        }
    }

    override fun pause() {
        onMain {
            if (fatalError == null) {
                player.pause()
                syncState()
            }
        }
    }

    override fun seekTo(positionMs: Long) {
        onMain {
            if (fatalError != null) return@onMain
            if (player.playbackState == Player.STATE_IDLE) return@onMain
            val target = positionMs.coerceAtLeast(0L)
            player.seekTo(target)
            publishPosition(target)
            syncState()
        }
    }

    override fun setSpeed(speed: Float) {
        onMain {
            if (!speed.isFinite() || speed <= 0f) return@onMain
            desiredSpeed = speed
            player.setPlaybackSpeed(speed)
            syncState()
        }
    }

    override fun setVolume(volume: Float) {
        onMain {
            if (volume.isNaN()) return@onMain
            val clamped = volume.coerceIn(0f, 1f)
            desiredVolume = clamped
            player.volume = clamped
        }
    }

    override fun release() {
        if (released) return
        released = true
        _isPlaying.value = false
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanupReleased()
        } else {
            mainHandler.post { cleanupReleased() }
        }
    }

    override fun currentPositionMs(): Long = readPlayerPosition()

    private fun onMain(block: () -> Unit) {
        if (released) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post {
                if (!released) block()
            }
        }
    }

    private fun createPlayerListener(): Player.Listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            syncState()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            syncState()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncState()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            syncState()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            syncState()
        }

        override fun onPlayerError(error: PlaybackException) {
            handlePlayerError(error)
        }

        override fun onPlayerErrorChanged(error: PlaybackException?) {
            if (error != null) {
                handlePlayerError(error)
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (newPosition.positionMs >= 0L) {
                publishPosition(newPosition.positionMs)
            }
        }
    }

    private fun resolveSource(media: PlayableMedia): MediaSource? {
        return try {
            when (media) {
                is PlayableMedia.Progressive -> createProgressiveSource(media)
                is PlayableMedia.Hls -> createHlsSource(media)
                is PlayableMedia.Offline -> Media3OfflineMediaSourceProvider.create(media)
                is PlayableMedia.Dash -> null
                is PlayableMedia.Unavailable -> null
            }
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Failed to build MediaSource: ${exception.javaClass.simpleName}",
            )
            null
        }
    }

    private fun createProgressiveSource(media: PlayableMedia.Progressive): MediaSource {
        require(media.videoUrl.isNotBlank()) { "Progressive videoUrl must not be blank" }
        val sourceFactory = runtime.progressiveSourceFactory(media.headers)
        val videoSource = sourceFactory.createMediaSource(
            MediaItem.Builder().setUri(media.videoUrl).build(),
        )
        val audioUrl = media.audioUrl?.takeIf { it.isNotBlank() } ?: return videoSource
        val audioSource = sourceFactory.createMediaSource(
            MediaItem.Builder().setUri(audioUrl).build(),
        )
        return MergingMediaSource(videoSource, audioSource)
    }

    /**
     * 外源 HLS 流与 DASH/渐进流共用 OkHttp + 缓存 + 请求头工厂；
     * [PlayableMedia.Hls.headers] 按媒体隔离，清单与分片失败仍由 [handlePlayerError] 映射。
     */
    private fun createHlsSource(media: PlayableMedia.Hls): MediaSource {
        require(media.url.isNotBlank()) { "HLS url must not be blank" }
        return runtime.hlsSourceFactory(media.headers)
            .createMediaSource(MediaItem.fromUri(media.url))
    }

    private fun applySource(
        source: MediaSource,
        startPositionMs: Long,
        playWhenReady: Boolean,
    ) {
        fatalError = null
        reachedReady = false
        pendingDashManifest = false
        durationMsValue = 0L
        try {
            player.setMediaSource(source, startPositionMs)
            player.playWhenReady = playWhenReady
            player.setPlaybackSpeed(desiredSpeed)
            player.volume = desiredVolume
            publishPosition(startPositionMs)
            publishState(PlayerState.Preparing)
            updateTicker(false)
            player.prepare()
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Failed to prepare MediaSource: ${exception.javaClass.simpleName}",
            )
            failLoad(Media3ErrorMapper.manifestError(), startPositionMs)
        }
    }

    private fun failLoad(error: AppError, positionMs: Long) {
        fatalError = error
        reachedReady = false
        pendingDashManifest = false
        durationMsValue = 0L
        player.stop()
        player.clearMediaItems()
        publishPosition(positionMs)
        publishState(PlayerState.Error(error))
        updateTicker(false)
    }

    internal fun handlePlayerError(error: PlaybackException) {
        val mapped = Media3ErrorMapper.map(error)
        val positionMs = readPlayerPosition()
        loadGeneration++
        fatalError = mapped
        reachedReady = false
        pendingDashManifest = false
        durationMsValue = 0L
        player.stop()
        player.clearMediaItems()
        publishPosition(positionMs)
        updateTicker(false)
        publishState(PlayerState.Error(mapped))
    }

    private fun syncState() {
        if (released) {
            updateTicker(false)
            return
        }
        if (pendingDashManifest) {
            updateTicker(false)
            publishState(PlayerState.Preparing)
            return
        }
        val error = fatalError
        if (error != null) {
            publishState(PlayerState.Error(error))
            updateTicker(false)
            return
        }
        val nextState = when (player.playbackState) {
            Player.STATE_BUFFERING -> {
                if (reachedReady) {
                    readyState(isBuffering = true)
                } else {
                    PlayerState.Preparing
                }
            }

            Player.STATE_READY -> {
                reachedReady = true
                readyState(isBuffering = false)
            }

            Player.STATE_ENDED -> {
                val duration = readDurationMs()
                durationMsValue = duration
                PlayerState.Ended(duration)
            }

            else -> PlayerState.Idle
        }
        publishState(nextState)
        updateTicker(nextState is PlayerState.Ready && nextState.isPlaying)
    }

    private fun readyState(isBuffering: Boolean): PlayerState.Ready {
        val duration = readDurationMs()
        durationMsValue = duration
        val size = player.videoSize
        val rotated = size.unappliedRotationDegrees == 90 || size.unappliedRotationDegrees == 270
        val videoWidth = if (rotated) size.height else size.width
        val videoHeight = if (rotated) size.width else size.height
        return PlayerState.Ready(
            durationMs = duration,
            playWhenReady = player.playWhenReady,
            isPlaying = player.isPlaying,
            isBuffering = isBuffering,
            speed = player.playbackParameters.speed,
            videoWidth = videoWidth.coerceAtLeast(0),
            videoHeight = videoHeight.coerceAtLeast(0),
        )
    }

    private fun readDurationMs(): Long {
        val raw = player.duration
        return if (raw == C.TIME_UNSET || raw < 0L) 0L else raw
    }

    private fun readPlayerPosition(): Long {
        if (released || fatalError != null) return lastKnownPositionMs
        if (Looper.myLooper() != Looper.getMainLooper()) return lastKnownPositionMs
        val position = when (player.playbackState) {
            Player.STATE_READY,
            Player.STATE_BUFFERING,
            Player.STATE_ENDED -> player.currentPosition

            else -> lastKnownPositionMs
        }
        if (position >= 0L) {
            lastKnownPositionMs = position
        }
        return lastKnownPositionMs
    }

    private fun publishPosition(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        lastKnownPositionMs = clamped
        if (_positionMs.value != clamped) {
            _positionMs.value = clamped
        }
    }

    private fun publishState(nextState: PlayerState) {
        if (_state.value != nextState) {
            _state.value = nextState
        }
        val playing = (nextState as? PlayerState.Ready)?.isPlaying == true
        if (_isPlaying.value != playing) {
            _isPlaying.value = playing
        }
    }

    private fun updateTicker(shouldTick: Boolean) {
        if (shouldTick) {
            startTicker()
        } else if (tickerRunning) {
            stopTicker()
            publishPosition(readPlayerPosition())
        }
    }

    private fun startTicker() {
        if (tickerRunning || released) return
        tickerRunning = true
        mainHandler.post(tickRunnable)
    }

    private fun stopTicker() {
        if (!tickerRunning) return
        tickerRunning = false
        mainHandler.removeCallbacks(tickRunnable)
    }

    private fun cleanupReleased() {
        if (cleanedUp) return
        cleanedUp = true
        attached = false
        pendingDashManifest = false
        stopTicker()
        player.removeListener(playerListener)
        try {
            runtime.close()
        } catch (exception: Exception) {
            Log.w(MEDIA3_LOG_TAG, "Media3 runtime release failed: ${exception.javaClass.simpleName}")
        }
        if (ownsCdnClient) {
            try {
                cdnClientToUse.close()
            } catch (exception: Exception) {
                Log.w(
                    MEDIA3_LOG_TAG,
                    "Media3 CdnClient close failed: ${exception.javaClass.simpleName}",
                )
            }
        }
        _isPlaying.value = false
        if (_state.value != PlayerState.Released) {
            _state.value = PlayerState.Released
        }
    }
}
