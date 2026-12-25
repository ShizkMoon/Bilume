package app.bilume.core.player.media3

import android.content.Context
import androidx.media3.common.Player
import app.bilume.core.player.BilumePlayerSurface
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackSessionControl
import app.bilume.core.player.PlaybackSessionMetadata
import app.bilume.core.player.PlaybackSessionSnapshot
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 供 Compose 表面观察服务端播放器何时可用的内部通道。 */
internal interface Media3ObservablePlayerAccess {
    val media3PlayerSurfaceFlow: StateFlow<Player?>
}

/**
 * 进程内会话代理引擎：feature 页面只持有本对象，真实 ExoPlayer 位于 [PlaybackService]。
 *
 * - 命令按创建顺序排队，服务绑定完成后转发给 [PlaybackSessionHost]；
 * - 状态、位置、快照与服务端保持同步，弹幕时钟可直接读取 [currentPositionMs]；
 * - [release] 只解除本页面的观察与连接，不停止后台播放。
 */
internal class PlaybackSessionPlayerEngine(
    val ownerId: Long,
    private val broker: PlaybackSessionBroker,
) : PlayerEngine,
    BilumePlayerSurface,
    Media3PlayerAccess,
    Media3ObservablePlayerAccess,
    PlaybackSessionControl {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<PlayerState>(PlayerState.Idle)
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _snapshot = MutableStateFlow(PlaybackSessionSnapshot())
    override val sessionSnapshot: StateFlow<PlaybackSessionSnapshot> = _snapshot.asStateFlow()

    private val _surfacePlayer = MutableStateFlow<Player?>(null)
    override val media3PlayerSurfaceFlow: StateFlow<Player?> = _surfacePlayer.asStateFlow()

    override val media3PlayerForSurface: Player?
        get() = _surfacePlayer.value

    @Volatile
    private var attached = false

    @Volatile
    private var released = false

    private var host: PlaybackSessionHost? = null
    private var hostJobs: Job? = null
    private val pendingCommands = ArrayDeque<(PlaybackSessionHost) -> Unit>()

    internal val isReleased: Boolean
        get() = released

    override val engine: PlayerEngine
        get() = this

    override val isAttached: Boolean
        get() = attached

    override val durationMs: Long
        get() = _snapshot.value.durationMs

    override fun attach() {
        if (!released) {
            attached = true
        }
    }

    override fun detach() {
        attached = false
    }

    override fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) {
        dispatch { target ->
            target.load(ownerId, media, startPositionMs, playWhenReady)
        }
    }

    override fun play() {
        dispatch { target -> target.play(ownerId) }
    }

    override fun pause() {
        dispatch { target -> target.pause(ownerId) }
    }

    override fun seekTo(positionMs: Long) {
        dispatch { target -> target.seekTo(ownerId, positionMs) }
    }

    override fun setSpeed(speed: Float) {
        dispatch { target -> target.setSpeed(ownerId, speed) }
    }

    override fun setVolume(volume: Float) {
        dispatch { target -> target.setVolume(ownerId, volume) }
    }

    override fun release() {
        if (released) return
        released = true
        attached = false
        hostJobs?.cancel()
        hostJobs = null
        host = null
        pendingCommands.clear()
        scope.cancel()
        _surfacePlayer.value = null
        _isPlaying.value = false
        _state.value = PlayerState.Released
        broker.onProxyReleased(this)
    }

    override fun currentPositionMs(): Long {
        if (released) return _positionMs.value
        return host?.currentPositionMs() ?: _positionMs.value
    }

    override fun updateSessionMetadata(metadata: PlaybackSessionMetadata) {
        dispatch { target -> target.updateMetadata(ownerId, metadata) }
    }

    override fun adoptSession() {
        dispatch { target -> target.adoptSession(ownerId) }
    }

    override fun stopSession() {
        dispatch { target -> target.stopSession(ownerId) }
    }

    internal fun attachHost(newHost: PlaybackSessionHost) {
        if (released) return
        if (host === newHost) return
        hostJobs?.cancel()
        host = newHost
        hostJobs = scope.launch {
            launch { newHost.state.collect { _state.value = it } }
            launch { newHost.positionMs.collect { _positionMs.value = it } }
            launch { newHost.isPlaying.collect { _isPlaying.value = it } }
            launch { newHost.snapshot.collect { _snapshot.value = it } }
            launch { newHost.surfacePlayer.collect { _surfacePlayer.value = it } }
        }
        val queued = pendingCommands.toList()
        pendingCommands.clear()
        queued.forEach { command ->
            if (!released) command(newHost)
        }
    }

    internal fun onHostStopped() {
        if (released) return
        released = true
        attached = false
        hostJobs?.cancel()
        hostJobs = null
        host = null
        pendingCommands.clear()
        scope.cancel()
        _surfacePlayer.value = null
        _isPlaying.value = false
        _state.value = PlayerState.Released
        broker.onProxyReleased(this)
    }

    internal fun onHostLost() {
        if (released) return
        hostJobs?.cancel()
        hostJobs = null
        host = null
        _surfacePlayer.value = null
        _isPlaying.value = false
        _state.update { PlayerState.Released }
    }

    private fun dispatch(command: (PlaybackSessionHost) -> Unit) {
        if (released) return
        val current = host
        if (current != null) {
            command(current)
        } else {
            pendingCommands.addLast(command)
        }
    }
}

/**
 * 播放会话代理工厂入口：每个页面实例得到独立代理，但共享同一个服务端播放会话。
 */
object PlaybackSessionPlayerEngineFactory {
    fun create(context: Context): PlayerEngine = PlaybackSessionBroker.createEngine(context)
}

/**
 * 进程级服务绑定与代理注册表。
 *
 * 第一个代理创建时建立绑定；后台只剩服务在播放时绑定可以按需释放，依靠前台通知服务
 * 继续运行；页面重新进入时再次绑定并恢复同一会话。会话显式停止后解除绑定，服务可正常销毁。
 */
internal object PlaybackSessionBroker {
    private var appContext: Context? = null
    private var host: PlaybackSessionHost? = null
    private var binding = false
    private var bound = false
    private var serviceConnection: android.content.ServiceConnection? = null
    private val proxies = LinkedHashSet<PlaybackSessionPlayerEngine>()
    private var nextOwnerId = 0L

    fun createEngine(context: Context): PlaybackSessionPlayerEngine {
        val app = context.applicationContext
        appContext = app
        val proxy = PlaybackSessionPlayerEngine(++nextOwnerId, this)
        proxies.add(proxy)
        bindIfNeeded()
        host?.let { proxy.attachHost(it) }
        return proxy
    }

    fun onProxyReleased(proxy: PlaybackSessionPlayerEngine) {
        proxies.remove(proxy)
        if (proxies.isNotEmpty()) return
        val current = host
        if (current == null || !current.snapshot.value.playWhenReady) {
            host = null
            unbind()
        }
    }

    fun onPlaybackIdle(host: PlaybackSessionHost) {
        if (this.host !== host || proxies.isNotEmpty()) return
        this.host = null
        unbind()
    }

    fun onSessionStopped(stoppedHost: PlaybackSessionHost) {
        if (host !== stoppedHost) return
        host = null
        val targets = proxies.toList()
        targets.forEach { proxy -> proxy.onHostStopped() }
        unbind()
    }

    fun onServiceDestroyed(serviceHost: PlaybackSessionHost?) {
        val wasCurrent = serviceHost != null && host === serviceHost
        if (wasCurrent) {
            host = null
            proxies.toList().forEach { proxy -> proxy.onHostLost() }
        }
        unbind()
    }

    private fun bindIfNeeded() {
        if (binding || host != null || proxies.isEmpty()) return
        val context = appContext ?: return
        binding = true
        val connection = object : android.content.ServiceConnection {
            override fun onServiceConnected(name: android.content.ComponentName?, binder: android.os.IBinder?) {
                if (serviceConnection !== this) return
                binding = false
                val local = binder as? PlaybackService.LocalBinder
                val connectedHost = local?.sessionHost()
                if (connectedHost == null) {
                    bound = false
                    serviceConnection = null
                    try {
                        context.unbindService(this)
                    } catch (_: IllegalArgumentException) {
                        // 连接尚未建立成功时无需解绑。
                    }
                    return
                }
                bound = true
                host = connectedHost
                proxies.toList().forEach { proxy ->
                    if (!proxy.isReleased) proxy.attachHost(connectedHost)
                }
            }

            override fun onServiceDisconnected(name: android.content.ComponentName?) {
                if (serviceConnection !== this) return
                binding = false
                bound = false
                serviceConnection = null
                host = null
                proxies.toList().forEach { proxy ->
                    if (!proxy.isReleased) proxy.onHostLost()
                }
            }
        }
        serviceConnection = connection
        val boundNow = try {
            context.bindService(
                PlaybackService.createBindIntent(context),
                connection,
                Context.BIND_AUTO_CREATE,
            )
        } catch (_: SecurityException) {
            false
        }
        if (!boundNow) {
            binding = false
            bound = false
            serviceConnection = null
        } else {
            bound = true
        }
    }

    private fun unbind() {
        val connection = serviceConnection
        val context = appContext
        serviceConnection = null
        binding = false
        if (connection != null && bound && context != null) {
            try {
                context.unbindService(connection)
            } catch (_: IllegalArgumentException) {
                // 已解绑或服务已销毁。
            }
        }
        bound = false
    }
}
