package app.bilume.core.danmaku.ui

import app.bilume.core.danmaku.DanmakuClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 弹幕覆盖层时钟契约（docs/danmaku-engine.md §7）。
 *
 * 与 `core:player` 的 `PlayerClock` 同形：`isPlaying` 只随播放/暂停切换，供
 * `collectAsState()` 观察；进度由绘制层每帧调用 [currentPositionMs] 读取，不经过
 * `StateFlow`。播放器时钟只需一个两行的适配对象即可传入。
 */
interface DanmakuOverlayClock {
    /** 播放中为 true；暂停或缓冲时为 false。 */
    val isPlaying: StateFlow<Boolean>

    /** 当前媒体位置（ms）。 */
    fun currentPositionMs(): Long
}

/**
 * 覆盖层内部时钟：在 [DanmakuOverlayClock] 之外允许无 Flow 的时钟在帧循环/轮询里同步状态。
 */
internal interface OverlayClock {
    val isPlaying: StateFlow<Boolean>

    fun currentPositionMs(): Long

    /** 帧循环或暂停轮询中调用；StateFlow 型时钟无需实现。 */
    fun refreshPlayingState() {}
}

internal class FlowOverlayClock(
    private val clock: DanmakuOverlayClock,
) : OverlayClock {
    override val isPlaying: StateFlow<Boolean>
        get() = clock.isPlaying

    override fun currentPositionMs(): Long = clock.currentPositionMs()
}

/**
 * 把 core:danmaku 的同步 [DanmakuClock] 适配为可观察时钟：播放循环每帧、暂停轮询每 120ms
 * 调用 [refreshPlayingState]，状态变化时更新 [isPlaying] 触发覆盖层切换循环。
 */
internal class PollingOverlayClock(
    private val clock: DanmakuClock,
) : OverlayClock {
    private val playingState = MutableStateFlow(clock.isPlaying)

    override val isPlaying: StateFlow<Boolean>
        get() = playingState

    override fun currentPositionMs(): Long = clock.currentPositionMs()

    override fun refreshPlayingState() {
        val playing = clock.isPlaying
        if (playingState.value != playing) {
            playingState.value = playing
        }
    }
}
