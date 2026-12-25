package app.bilume.core.player.media3

import android.net.Uri
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackFocusCallbacks
import app.bilume.core.player.PlaybackFocusController
import app.bilume.core.player.PlaybackSessionMetadata
import app.bilume.core.player.PlaybackSessionSnapshot
import app.bilume.core.player.PlaybackTaskRemovalPolicy
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 服务内播放会话宿主：单一 ExoPlayer 的所有权、命令、元数据与快照都在这里。
 *
 * 代理引擎经 [PlaybackSessionHost] 提交命令；通知与锁屏经 [sessionPlayer] 直接控制同一实例。
 */
internal interface PlaybackSessionHost {
    val state: StateFlow<PlayerState>
    val positionMs: StateFlow<Long>
    val isPlaying: StateFlow<Boolean>
    val snapshot: StateFlow<PlaybackSessionSnapshot>
    val surfacePlayer: StateFlow<Player?>

    fun load(clientId: Long, media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean)
    fun play(clientId: Long)
    fun pause(clientId: Long)
    fun seekTo(clientId: Long, positionMs: Long)
    fun setSpeed(clientId: Long, speed: Float)
    fun setVolume(clientId: Long, volume: Float)
    fun updateMetadata(clientId: Long, metadata: PlaybackSessionMetadata)
    fun adoptSession(clientId: Long)
    fun stopSession(clientId: Long)
    fun currentPositionMs(): Long
    fun onTaskRemoved()
    fun release()
}

/**
 * ExoPlayer 会话宿主的实际实现。所有方法均在主线程调用。
 */
internal class Media3PlaybackSessionHost(
    private val engine: PlayerEngine,
    private val media3Player: Player,
    private val onStopped: () -> Unit,
    private val onIdle: () -> Unit = {},
    private val onMetadataChanged: () -> Unit = {},
) : PlaybackSessionHost, PlaybackFocusCallbacks {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<PlayerState>(PlayerState.Idle)
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _snapshot = MutableStateFlow(PlaybackSessionSnapshot())
    override val snapshot: StateFlow<PlaybackSessionSnapshot> = _snapshot.asStateFlow()

    private val _surfacePlayer = MutableStateFlow<Player?>(media3Player)
    override val surfacePlayer: StateFlow<Player?> = _surfacePlayer.asStateFlow()

    private var focusController: PlaybackFocusController? = null

    /** 底层播放器的媒体项被装载或替换时，把会话元数据同步进 MediaItem，触发标准元数据事件。 */
    private val metadataSyncListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncMetadataToPlayer()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            syncMetadataToPlayer()
        }
    }

    private var loaded = false
    private var ownerId: Long? = null
    private var metadata: PlaybackSessionMetadata? = null
    private var currentContentKey: String? = null
    private var desiredPlayWhenReady = false
    private var speed = 1f
    private var userVolume = 1f
    private var duckMultiplier = 1f
    private var focusTerminated = false
    private var released = false
    private var suppressIdle = false

    val sessionPlayer: Player = object : ForwardingPlayer(media3Player) {
        override fun getMediaMetadata(): MediaMetadata =
            createMediaMetadata() ?: super.getMediaMetadata()

        override fun play() {
            requestPlayFromSession()
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (playWhenReady) requestPlayFromSession() else pauseFromSession()
        }

        override fun pause() {
            pauseFromSession()
        }

        override fun seekTo(positionMs: Long) {
            seekFromSession(positionMs)
        }

        override fun setPlaybackSpeed(speed: Float) {
            setSpeedFromSession(speed)
        }

        override fun setVolume(volume: Float) {
            setVolumeFromSession(volume)
        }

        override fun stop() {
            stopFromSession()
        }
    }

    init {
        media3Player.addListener(metadataSyncListener)
        scope.launch {
            engine.state.collect { onEngineState(it) }
        }
        scope.launch {
            engine.positionMs.collect { onEnginePosition(it) }
        }
    }

    fun attachFocusController(controller: PlaybackFocusController) {
        focusController = controller
    }

    override fun load(
        clientId: Long,
        media: PlayableMedia,
        startPositionMs: Long,
        playWhenReady: Boolean,
    ) {
        if (released) return
        ownerId = clientId
        loaded = true
        currentContentKey = metadata?.contentKey
        focusTerminated = false
        val start = startPositionMs.coerceAtLeast(0L)
        if (playWhenReady) {
            val granted = focusController?.requestFocusForPlay() ?: true
            desiredPlayWhenReady = granted
            if (granted) {
                PlaybackNotificationPermissionRequests.notifyPlaybackStarted()
            }
            // 焦点被拒时仍装载为暂停态，用户稍后点播放可重新申请焦点并继续，不丢失媒体。
            engine.load(media, start, granted)
        } else {
            focusController?.onUserPause()
            desiredPlayWhenReady = false
            engine.load(media, start, false)
        }
        applyVolume()
        syncMetadataToPlayer()
        refreshSnapshot()
    }

    override fun play(clientId: Long) {
        if (!accepts(clientId) || !loaded) return
        requestPlayFromSession()
    }

    override fun pause(clientId: Long) {
        if (!accepts(clientId) || !loaded) return
        pauseFromSession()
    }

    override fun seekTo(clientId: Long, positionMs: Long) {
        if (!accepts(clientId) || !loaded) return
        seekFromSession(positionMs)
    }

    override fun setSpeed(clientId: Long, speed: Float) {
        if (!accepts(clientId) || released) return
        if (!speed.isFinite() || speed <= 0f) return
        this.speed = speed
        engine.setSpeed(speed)
        refreshSnapshot()
    }

    override fun setVolume(clientId: Long, volume: Float) {
        if (!accepts(clientId) || released) return
        setVolumeFromSession(volume)
    }

    override fun updateMetadata(clientId: Long, metadata: PlaybackSessionMetadata) {
        if (released) return
        this.metadata = metadata
        if (!loaded || currentContentKey == metadata.contentKey) {
            currentContentKey = metadata.contentKey
        }
        syncMetadataToPlayer()
        refreshSnapshot()
        onMetadataChanged()
    }

    override fun adoptSession(clientId: Long) {
        if (released) return
        ownerId = clientId
    }

    override fun stopSession(clientId: Long) {
        if (released) return
        if (ownerId != clientId) return
        performStop()
    }

    override fun currentPositionMs(): Long =
        if (loaded) engine.currentPositionMs().coerceAtLeast(0L) else 0L

    override fun onTaskRemoved() {
        if (released) return
        if (PlaybackTaskRemovalPolicy.shouldStopOnTaskRemoved(snapshot.value)) {
            performStop()
        }
    }

    override fun pauseForFocusLoss() {
        if (!loaded) return
        desiredPlayWhenReady = false
        engine.pause()
        refreshSnapshot()
    }

    override fun resumeForFocusGain() {
        if (!loaded || released) return
        desiredPlayWhenReady = true
        engine.play()
        refreshSnapshot()
    }

    override fun applyFocusVolumeMultiplier(multiplier: Float) {
        duckMultiplier = if (multiplier.isFinite()) multiplier.coerceIn(0f, 1f) else 1f
        applyVolume()
    }

    override fun release() {
        if (released) return
        released = true
        focusController?.release()
        media3Player.removeListener(metadataSyncListener)
        scope.cancel()
        try {
            media3Player.stop()
            media3Player.clearMediaItems()
        } catch (_: Exception) {
            // 播放器可能已被错误路径停止；释放仍须继续。
        }
        engine.release()
        _surfacePlayer.value = null
        loaded = false
        metadata = null
        _state.value = PlayerState.Released
        _isPlaying.value = false
    }

    private fun accepts(clientId: Long): Boolean = ownerId == null || ownerId == clientId

    private fun requestPlayFromSession() {
        if (!loaded || released) return
        val granted = focusController?.requestFocusForPlay() ?: true
        if (!granted) return
        PlaybackNotificationPermissionRequests.notifyPlaybackStarted()
        desiredPlayWhenReady = true
        engine.play()
        refreshSnapshot()
    }

    private fun pauseFromSession() {
        if (released) return
        desiredPlayWhenReady = false
        val controller = focusController
        if (controller != null) {
            controller.onUserPause()
        } else {
            engine.pause()
        }
        refreshSnapshot()
    }

    private fun seekFromSession(positionMs: Long) {
        if (!loaded || released) return
        engine.seekTo(positionMs.coerceAtLeast(0L))
        refreshSnapshot()
    }

    private fun setSpeedFromSession(speed: Float) {
        if (released) return
        if (!speed.isFinite() || speed <= 0f) return
        this.speed = speed
        engine.setSpeed(speed)
        refreshSnapshot()
    }

    private fun setVolumeFromSession(volume: Float) {
        if (released || volume.isNaN()) return
        userVolume = volume.coerceIn(0f, 1f)
        applyVolume()
    }

    private fun stopFromSession() {
        if (released) return
        performStop()
    }

    private fun performStop() {
        if (!loaded && metadata == null) return
        val controller = focusController
        if (controller != null) {
            controller.onUserPause()
        } else {
            engine.pause()
        }
        loaded = false
        ownerId = null
        metadata = null
        currentContentKey = null
        desiredPlayWhenReady = false
        focusTerminated = false
        speed = 1f
        userVolume = 1f
        duckMultiplier = 1f
        try {
            media3Player.stop()
            media3Player.clearMediaItems()
        } catch (_: Exception) {
            // 已处于错误态的 ExoPlayer 清理失败不应阻止服务退出。
        }
        engine.setVolume(1f)
        suppressIdle = true
        refreshSnapshot()
        suppressIdle = false
        onStopped()
    }

    private fun applyVolume() {
        val effective = (userVolume * duckMultiplier).coerceIn(0f, 1f)
        engine.setVolume(effective)
    }

    private fun onEngineState(state: PlayerState) {
        if (released) return
        if (loaded) {
            when (state) {
                is PlayerState.Ready -> {
                    desiredPlayWhenReady = state.playWhenReady
                    speed = state.speed
                    focusTerminated = false
                }
                is PlayerState.Preparing -> {
                    focusTerminated = false
                }
                is PlayerState.Ended, is PlayerState.Error -> {
                    desiredPlayWhenReady = false
                    if (!focusTerminated) {
                        focusTerminated = true
                        focusController?.onPlaybackEnded()
                    }
                }
                is PlayerState.Idle, is PlayerState.Released -> Unit
            }
        }
        refreshSnapshot()
    }

    private fun onEnginePosition(positionMs: Long) {
        if (released) return
        refreshSnapshot()
    }

    private fun refreshSnapshot() {
        val engineState = engine.state.value
        val effectiveState = if (loaded) engineState else PlayerState.Idle
        val effectivePosition = if (loaded) engine.positionMs.value.coerceAtLeast(0L) else 0L
        val playWhenReady = loaded &&
            desiredPlayWhenReady &&
            effectiveState !is PlayerState.Ended &&
            effectiveState !is PlayerState.Error &&
            effectiveState !is PlayerState.Released
        val next = PlaybackSessionSnapshot(
            hasMedia = loaded,
            contentKey = if (loaded) currentContentKey else metadata?.contentKey,
            title = metadata?.title.orEmpty(),
            subtitle = metadata?.subtitle.orEmpty(),
            artworkUri = metadata?.artworkUri,
            positionMs = effectivePosition,
            durationMs = if (loaded) engine.durationMs else 0L,
            state = effectiveState,
            speed = (effectiveState as? PlayerState.Ready)?.speed ?: speed,
            playWhenReady = playWhenReady,
        )
        if (_snapshot.value != next) {
            _snapshot.value = next
        }
        if (_state.value != effectiveState) {
            _state.value = effectiveState
        }
        if (_positionMs.value != effectivePosition) {
            _positionMs.value = effectivePosition
        }
        val playing = loaded && (effectiveState as? PlayerState.Ready)?.isPlaying == true
        if (_isPlaying.value != playing) {
            _isPlaying.value = playing
        }
        if (!suppressIdle && !next.playWhenReady) {
            onIdle()
        }
    }

    /**
     * 把当前会话元数据写入底层播放器的当前媒体项。
     *
     * MediaSession 只监听底层播放器的标准事件，直接覆盖 [ForwardingPlayer.getMediaMetadata] 不会
     * 通知已连接控制器；替换媒体项会保留既有 MediaSource，并触发 onMediaMetadataChanged。
     */
    private fun syncMetadataToPlayer() {
        if (released) return
        val count = media3Player.mediaItemCount
        if (count <= 0) return
        val index = media3Player.currentMediaItemIndex.coerceIn(0, count - 1)
        val current = media3Player.getMediaItemAt(index)
        val desired = createMediaMetadata() ?: MediaMetadata.EMPTY
        if (current.mediaMetadata == desired) return
        try {
            media3Player.replaceMediaItem(index, current.buildUpon().setMediaMetadata(desired).build())
        } catch (_: Exception) {
            // 播放器处于异常状态时不阻断会话元数据展示；读取仍由 sessionPlayer 覆盖提供。
        }
    }

    private fun createMediaMetadata(): MediaMetadata? {
        val current = metadata ?: return null
        if (current.title.isBlank() && current.subtitle.isBlank() && current.artworkUri == null) {
            return null
        }
        val artwork = normalizeArtworkUri(current.artworkUri)
        val builder = MediaMetadata.Builder()
            .setTitle(current.title)
            .setArtist(current.subtitle)
            .setSubtitle(current.subtitle)
            .setIsPlayable(true)
        if (artwork != null) {
            builder.setArtworkUri(artwork)
        }
        return builder.build()
    }

    private fun normalizeArtworkUri(raw: String?): Uri? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = if (value.startsWith("//")) "https:$value" else value
        return runCatching { Uri.parse(normalized) }.getOrNull()
    }
}
