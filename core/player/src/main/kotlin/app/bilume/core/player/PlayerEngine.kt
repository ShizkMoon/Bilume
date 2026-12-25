package app.bilume.core.player

import app.bilume.core.common.AppError
import kotlinx.coroutines.flow.StateFlow

/**
 * 弹幕/字幕时钟（docs/player-engine.md §3）。
 *
 * 弹幕与字幕每帧直接读取 [currentPositionMs]；[isPlaying] 供 Compose 观察播放/暂停切换。
 */
interface PlayerClock {
    /** 实际播放状态；暂停或缓冲时为 false。 */
    val isPlaying: StateFlow<Boolean>

    /** 当前播放位置（毫秒）。 */
    fun currentPositionMs(): Long
}

/**
 * 播放器最小接口（docs/player-engine.md §3）。
 *
 * Android 实现为 :core:player-media3 的 Media3PlayerEngine；本模块只依赖该契约。
 */
interface PlayerEngine : PlayerClock {
    val state: StateFlow<PlayerState>

    /** UI 用节流位置（约 10Hz）；不作为弹幕时钟。 */
    val positionMs: StateFlow<Long>

    val durationMs: Long

    fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean)

    fun play()

    fun pause()

    fun seekTo(positionMs: Long)

    fun setSpeed(speed: Float)

    /** 音量范围 0f..1f。 */
    fun setVolume(volume: Float)

    fun release()
}

/**
 * 对外播放状态（docs/player-engine.md §6）。
 *
 * 文档状态机没有独立 Paused 状态：暂停对应 [Ready] 且 `playWhenReady = false`。
 */
sealed interface PlayerState {
    data object Idle : PlayerState

    data object Preparing : PlayerState

    data class Ready(
        val durationMs: Long,
        val playWhenReady: Boolean,
        val isPlaying: Boolean,
        val isBuffering: Boolean,
        val speed: Float,
        /** 展示方向上的视频宽度（像素）；未知或纯音频为 0。 */
        val videoWidth: Int = 0,
        /** 展示方向上的视频高度（像素）；未知或纯音频为 0。 */
        val videoHeight: Int = 0,
    ) : PlayerState

    data class Ended(val durationMs: Long) : PlayerState

    data class Error(val error: AppError) : PlayerState

    data object Released : PlayerState
}

/**
 * 平台视频表面契约。
 *
 * core:player 不依赖 Android/Compose；真正的 `@Composable BilumePlayerSurface` 位于
 * :core:player-media3，本接口只描述引擎绑定与表面挂载生命周期。
 */
interface BilumePlayerSurface {
    val engine: PlayerEngine

    val isAttached: Boolean

    fun attach()

    fun detach()
}
