package app.bilume.core.danmaku

/**
 * 播放时钟抽象（docs/danmaku-engine.md §7）。
 *
 * UI 层用播放器位置实现；纯 JVM 测试与预览使用 [ManualDanmakuClock]。
 * [DanmakuSession.frameAt] 的时钟重载据此同步播放/暂停状态。
 */
interface DanmakuClock {
    /** 播放中为 true；暂停或缓冲时为 false。 */
    val isPlaying: Boolean

    /** 当前媒体位置（ms），单调非负。 */
    fun currentPositionMs(): Long
}

/** 可手动推进的 [DanmakuClock]，用于测试与桌面预览。 */
class ManualDanmakuClock(
    positionMs: Long = 0L,
    isPlaying: Boolean = true,
) : DanmakuClock {
    private var position: Long = positionMs.coerceAtLeast(0L)

    override var isPlaying: Boolean = isPlaying

    override fun currentPositionMs(): Long = position

    /** 直接跳转到指定位置（模拟 seek）；负值夹到 0。 */
    fun seekTo(positionMs: Long) {
        position = positionMs.coerceAtLeast(0L)
    }

    /** 位置前进 [deltaMs]（可正可负，结果不小于 0）；与 [isPlaying] 无关。 */
    fun advanceBy(deltaMs: Long) {
        position = (position + deltaMs).coerceAtLeast(0L)
    }

    /** 播放中才前进；暂停时保持不动。 */
    fun tick(deltaMs: Long) {
        if (isPlaying) advanceBy(deltaMs)
    }
}
