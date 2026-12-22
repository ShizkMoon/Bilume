package app.bilume.core.danmaku

/**
 * 滚动弹幕的运动方向（屏幕坐标）。
 *
 * - [RightToLeft]：正常滚动（模式 1–3），从右边缘进入，x 随时间递减。
 * - [LeftToRight]：逆向弹幕（模式 6），从左边缘进入，x 随时间递增。
 */
enum class ScrollDir {
    RightToLeft,
    LeftToRight,
}

/**
 * 帧内活跃弹幕，携带绘制所需全部信息（docs/danmaku-engine.md §6、§7）。
 *
 * 对象由 [DanmakuSession] 的内部对象池复用，只在当前帧有效：
 * 下一次 `frameAt` 调用后字段会被覆写或回收，调用方不得跨帧持有引用。
 */
class ActiveDanmaku internal constructor() {
    /** 原始弹幕条目（样式与文本来源）。 */
    var danmaku: Danmaku = PlaceholderDanmaku
        internal set

    /** 所在轨道下标，0 为最上方。 */
    var lane: Int = 0
        internal set

    /** 运动方向；固定弹幕为 null。 */
    var dir: ScrollDir? = null
        internal set

    /** 出生时间（媒体毫秒）；对 `progressMs <= now` 的条目取调度帧的 now。 */
    var spawnMs: Long = 0L
        internal set

    /** 完全离开的时间（媒体毫秒）；`now >= exitMs` 时被回收。 */
    var exitMs: Long = 0L
        internal set

    /** 文本宽度（px）。 */
    var widthPx: Float = 0f
        internal set

    /** 文本高度（px）。 */
    var heightPx: Float = 0f
        internal set

    /** 绘制字号（px），已含 config.fontScale 与系统 fontScale。 */
    var fontSizePx: Float = 0f
        internal set

    /** 滚动速度（px/ms）；固定弹幕为 0。 */
    var speedPxPerMs: Float = 0f
        internal set

    /** 穿越时间 D（ms）：滚动为 7000/speed，固定为 4500。 */
    var durationMs: Long = 0L
        internal set

    /** 当前帧左上角 x（px）。 */
    var x: Float = 0f
        internal set

    /** 当前帧左上角 y（px）。 */
    var y: Float = 0f
        internal set

    /** 当前帧不透明度（config.opacity，0.2..1）。 */
    var alpha: Float = 1f
        internal set

    /** 相对 16sp 基准（系统字体缩放 1x）的字号缩放：config.fontScale × (有效字号/25)。 */
    var scale: Float = 1f
        internal set

    /** 不透明 ARGB 颜色（0xFFRRGGBB）。 */
    var colorArgb: Int = -1
        internal set

    /** 是否绘制文字阴影（透传 config.shadow）。 */
    var shadow: Boolean = true
        internal set

    /** 固定类弹幕（顶部、底部以及降级绘制的 7/8/9）。 */
    val isFixed: Boolean
        get() = dir == null

    val mode: DanmakuMode
        get() = danmaku.mode

    val content: String
        get() = danmaku.content
}

/**
 * 单帧快照：实现 [List] 的只读视图（docs/danmaku-engine.md §6.3）。
 *
 * [DanmakuSession.frameAt] 每次返回同一个实例并原地更新内容，用于避免逐帧分配。
 * 快照及其中的 [ActiveDanmaku] 只在下一次 `frameAt` 调用前有效。
 */
class FrameSnapshot internal constructor(
    private val view: List<ActiveDanmaku>,
) : List<ActiveDanmaku> by view {

    /** 本帧对应的媒体位置（ms）。 */
    var nowMs: Long = 0L
        internal set

    /** 当前活跃条目列表（稳定视图，内容随下一次 frameAt 变化）。 */
    val items: List<ActiveDanmaku>
        get() = view

    /** 活跃条目数。 */
    val activeCount: Int
        get() = view.size

    internal fun update(nowMs: Long) {
        this.nowMs = nowMs
    }
}
