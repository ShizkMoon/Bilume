package app.bilume.core.danmaku

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * 由视口与字号配置推导出的轨道几何（px）。只在视口或几何相关配置变化时重建。
 */
internal data class LaneLayout(
    val widthPx: Float,
    val playableTopPx: Float,
    val laneHeightPx: Float,
    val laneCount: Int,
    val gapPx: Float,
    val baseFontPx: Float,
    val fontScale: Float,
    val scrollDurationMs: Long,
    val opacity: Float,
    val shadow: Boolean,
) {
    /** 协议字号 [sizeSp]（18/25/36）对应的绘制字号（px）。 */
    fun fontPxFor(sizeSp: Int): Float = baseFontPx * fontScale * (effectiveFontSizeSp(sizeSp) / REFERENCE_FONT_SIZE_SP)

    /** 协议字号 [sizeSp] 对应的相对 16sp 基准缩放（写入 [ActiveDanmaku.scale]）。 */
    fun drawScaleFor(sizeSp: Int): Float = fontScale * (effectiveFontSizeSp(sizeSp) / REFERENCE_FONT_SIZE_SP)

    /** 轨道 [lane] 的顶部 y（px）。 */
    fun laneTopPx(lane: Int): Float = playableTopPx + lane * laneHeightPx

    companion object {
        /** 轨道最多 40 条（docs/danmaku-engine.md §5）。 */
        const val MAX_LANES = 40

        /** 行高在最大文本高度之外追加的间距（dp）。 */
        const val LANE_GAP_DP = 6f

        /** 同轨相邻弹幕的最小水平间隔（dp）。 */
        const val HORIZONTAL_GAP_DP = 6f

        /** 协议 25 号弹幕对应的基准字号（sp）。 */
        const val BASE_FONT_SP = 16f

        /** 字号缩放基准：协议字号 25。 */
        const val REFERENCE_FONT_SIZE_SP = 25f

        const val MIN_FONT_SIZE_SP = 12
        const val MAX_FONT_SIZE_SP = 36

        /** 滚动穿越时间基准：speed = 1 时为 7000ms。 */
        const val SCROLL_DURATION_BASE_MS = 7000L

        /** 顶部/底部固定弹幕显示时长。 */
        const val FIXED_DURATION_MS = 4500L

        val EMPTY: LaneLayout = LaneLayout(
            widthPx = 0f,
            playableTopPx = 0f,
            laneHeightPx = 0f,
            laneCount = 0,
            gapPx = 0f,
            baseFontPx = BASE_FONT_SP,
            fontScale = 1f,
            scrollDurationMs = SCROLL_DURATION_BASE_MS,
            opacity = 1f,
            shadow = true,
        )

        /** 把协议字号夹到可用区间；非正值按基准 25 处理。 */
        fun effectiveFontSizeSp(sizeSp: Int): Int =
            if (sizeSp <= 0) REFERENCE_FONT_SIZE_SP.toInt() else sizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)

        /** 滚动穿越时间 D = 7000 / speed（ms），至少 1ms。 */
        fun scrollDurationMs(speed: Float): Long =
            (SCROLL_DURATION_BASE_MS / speed.coerceAtLeast(0.01f)).roundToLong().coerceAtLeast(1L)

        /**
         * 计算轨道几何（docs/danmaku-engine.md §5）：
         * - 基准字号（25 号）px = 16sp × config.fontScale × 系统 fontScale × density。
         * - 行高 = ceil(最大字号（36 号）文本高度 + 6dp)。
         * - 轨道数 = floor(可播放高度 × areaFraction / 行高)，夹在 0..40。
         */
        fun create(
            viewport: DanmakuViewport,
            config: DanmakuConfig,
            textMetrics: DanmakuTextMetrics,
        ): LaneLayout {
            val density = if (viewport.density.isFinite() && viewport.density > 0f) viewport.density else 1f
            val systemFontScale = if (viewport.fontScale.isFinite() && viewport.fontScale > 0f) viewport.fontScale else 1f
            val baseFontPx = BASE_FONT_SP * density * systemFontScale
            val maxFontPx = baseFontPx * config.fontScale * (MAX_FONT_SIZE_SP / REFERENCE_FONT_SIZE_SP)
            val maxTextHeightPx = textMetrics.heightPx(maxFontPx)
            val laneHeightPx = ceil(maxTextHeightPx + LANE_GAP_DP * density)
            val playableHeightPx = floor(
                (viewport.playableBottomPx - viewport.playableTopPx).coerceAtLeast(0) * config.areaFraction.toDouble(),
            )
            val laneCount = if (viewport.widthPx <= 0 || laneHeightPx <= 0f || playableHeightPx <= 0.0) {
                0
            } else {
                (playableHeightPx / laneHeightPx).toInt().coerceIn(0, MAX_LANES)
            }
            return LaneLayout(
                widthPx = viewport.widthPx.coerceAtLeast(0).toFloat(),
                playableTopPx = viewport.playableTopPx.coerceAtLeast(0).toFloat(),
                laneHeightPx = laneHeightPx,
                laneCount = laneCount,
                gapPx = HORIZONTAL_GAP_DP * density,
                baseFontPx = baseFontPx,
                fontScale = config.fontScale,
                scrollDurationMs = scrollDurationMs(config.speed),
                opacity = config.opacity,
                shadow = config.shadow,
            )
        }
    }
}

/**
 * 单条轨道占用状态（docs/danmaku-engine.md §6）。
 *
 * - [blockedUntilMs]：顶部/底部固定弹幕占用截止时间。
 * - [last]：该轨道最近一条滚动/逆向弹幕（池化对象引用）；只在其仍存活时有效。
 * - [lastExitMs]：该轨道所有已调度弹幕（含固定）完全离开的最晚时间。
 */
internal class Lane {
    var blockedUntilMs: Long = Long.MIN_VALUE
    var last: ActiveDanmaku? = null
    var lastExitMs: Long = Long.MIN_VALUE

    fun clear() {
        blockedUntilMs = Long.MIN_VALUE
        last = null
        lastExitMs = Long.MIN_VALUE
    }
}

/**
 * 轨道调度器：贪心分轨、防重叠、防追尾（docs/danmaku-engine.md §6）。
 *
 * 纯算法，不依赖时间源。调度只在条目到点时执行；[updateFrame] 与 [sweep] 按活跃条目数 O(n) 原地完成。
 * 非线程安全，只在会话所属的绘制线程调用。
 */
internal class LaneScheduler {

    private var layout: LaneLayout = LaneLayout.EMPTY
    private var lanes: Array<Lane> = EMPTY_LANES
    private val active = ArrayList<ActiveDanmaku>(64)
    private val pool = ArrayList<ActiveDanmaku>(64)

    private val activeView: List<ActiveDanmaku> = object : AbstractList<ActiveDanmaku>() {
        override val size: Int
            get() = active.size

        override fun get(index: Int): ActiveDanmaku = active[index]
    }

    /** 活跃条目的稳定只读视图，内容随调度与回收变化。 */
    val activeItems: List<ActiveDanmaku>
        get() = activeView

    val activeCount: Int
        get() = active.size

    /**
     * 应用新几何。轨道数变化时保留仍在范围内的活跃条目并调整轨道数组：
     * - 轨道减少：只裁剪所在轨道超出新轨道数的条目，其余条目及其轨道占用保留；
     * - 轨道增加：保留现有轨道占用状态并追加新轨道；
     * - 轨道数不变：只更新几何参数，条目在 [updateFrame] 中按新几何重排。
     */
    fun updateLayout(newLayout: LaneLayout) {
        layout = newLayout
        resizeLanes(newLayout.laneCount)
    }

    /** 把轨道数组调整到 [laneCount]，裁剪越界条目并保留有效轨道的占用状态。 */
    fun resizeLanes(laneCount: Int) {
        val count = laneCount.coerceIn(0, LaneLayout.MAX_LANES)
        if (count == lanes.size) return
        if (count < lanes.size) trimToLaneCount(count)
        lanes = if (count == 0) {
            EMPTY_LANES
        } else {
            Array(count) { index -> if (index < lanes.size) lanes[index] else Lane() }
        }
    }

    /** 移除所在轨道下标不小于 [laneCount] 的活跃条目；返回移除数量。 */
    fun trimToLaneCount(laneCount: Int): Int {
        val limit = laneCount.coerceAtLeast(0)
        var write = 0
        var removed = 0
        val count = active.size
        for (read in 0 until count) {
            val entry = active[read]
            if (entry.lane < limit) {
                if (write != read) active[write] = entry
                write++
            } else {
                if (entry.lane in lanes.indices) lanes[entry.lane].clear()
                recycle(entry)
                removed++
            }
        }
        while (active.size > write) {
            active.removeAt(active.size - 1)
        }
        return removed
    }

    /** 清空活跃区并复位全部轨道（seek、视口变化、开关关闭时调用）。 */
    fun reset() {
        clearActive()
        for (index in lanes.indices) {
            lanes[index].clear()
        }
    }

    /**
     * 尝试在 [nowMs] 调度一条弹幕。
     *
     * @return true 已放入某条轨道；false 无可用轨道（或模式为 Unknown），调用方计入 dropped。
     */
    fun schedule(
        danmaku: Danmaku,
        nowMs: Long,
        widthPx: Float,
        heightPx: Float,
        fontSizePx: Float,
    ): Boolean {
        if (layout.laneCount == 0) return false
        return when (danmaku.mode) {
            DanmakuMode.Scroll -> scheduleScroll(danmaku, nowMs, widthPx, heightPx, fontSizePx, ScrollDir.RightToLeft)
            DanmakuMode.Reverse -> scheduleScroll(danmaku, nowMs, widthPx, heightPx, fontSizePx, ScrollDir.LeftToRight)
            DanmakuMode.Top, DanmakuMode.Advanced, DanmakuMode.Code, DanmakuMode.Bas ->
                scheduleFixed(danmaku, nowMs, widthPx, heightPx, fontSizePx, fromTop = true)
            DanmakuMode.Bottom -> scheduleFixed(danmaku, nowMs, widthPx, heightPx, fontSizePx, fromTop = false)
            DanmakuMode.Unknown -> false
        }
    }

    /**
     * 回收已完全离开的条目（`nowMs >= exitMs`），原地压缩活跃数组，不产生新对象。
     * 被回收条目若仍是某轨道 `last`，清空该引用；轨道在 `lastExitMs <= t0` 之前仍视为占用。
     */
    fun sweep(nowMs: Long) {
        var write = 0
        val count = active.size
        for (read in 0 until count) {
            val entry = active[read]
            if (nowMs < entry.exitMs) {
                if (write != read) active[write] = entry
                write++
            } else {
                removeFromLane(entry)
                recycle(entry)
            }
        }
        while (active.size > write) {
            active.removeAt(active.size - 1)
        }
    }

    /** 移除过滤规则不再放行的活跃条目；返回移除数量。 */
    fun prune(filter: DanmakuFilter): Int {
        var write = 0
        var removed = 0
        val count = active.size
        for (read in 0 until count) {
            val entry = active[read]
            if (filter.allows(entry.danmaku)) {
                if (write != read) active[write] = entry
                write++
            } else {
                removeFromLane(entry)
                recycle(entry)
                removed++
            }
        }
        while (active.size > write) {
            active.removeAt(active.size - 1)
        }
        return removed
    }

    /** 把活跃条目裁剪到 [maxActive] 以内（保留较早出生者）；返回移除数量。 */
    fun trimTo(maxActive: Int): Int {
        var removed = 0
        val limit = maxActive.coerceAtLeast(0)
        while (active.size > limit) {
            val entry = active.removeAt(active.size - 1)
            removeFromLane(entry)
            recycle(entry)
            removed++
        }
        return removed
    }

    /** 按当前 [nowMs] 原地更新每条活跃弹幕的 x、y、alpha 与 shadow。 */
    fun updateFrame(nowMs: Long) {
        val viewportWidth = layout.widthPx.toDouble()
        val opacity = layout.opacity
        val shadow = layout.shadow
        val laneHeight = layout.laneHeightPx
        val count = active.size
        for (index in 0 until count) {
            val entry = active[index]
            val elapsed = (nowMs - entry.spawnMs).toDouble()
            entry.x = when (entry.dir) {
                ScrollDir.RightToLeft -> (viewportWidth - entry.speedPxPerMs * elapsed).toFloat()
                ScrollDir.LeftToRight -> (-entry.widthPx + entry.speedPxPerMs * elapsed).toFloat()
                null -> ((viewportWidth - entry.widthPx) * 0.5).toFloat()
            }
            entry.y = layout.laneTopPx(entry.lane) + (laneHeight - entry.heightPx) * 0.5f
            entry.alpha = opacity
            entry.shadow = shadow
        }
    }

    private fun scheduleScroll(
        danmaku: Danmaku,
        nowMs: Long,
        widthPx: Float,
        heightPx: Float,
        fontSizePx: Float,
        dir: ScrollDir,
    ): Boolean {
        val durationMs = layout.scrollDurationMs
        val speed = (layout.widthPx.toDouble() + widthPx) / durationMs.toDouble()
        val gap = layout.gapPx.toDouble()
        var chosen = -1
        val laneCount = layout.laneCount
        for (laneIndex in 0 until laneCount) {
            if (canPlaceScroll(lanes[laneIndex], nowMs, dir, speed, gap)) {
                chosen = laneIndex
                break
            }
        }
        if (chosen < 0) return false

        val exitMs = nowMs + durationMs
        val entry = obtainActive(danmaku, nowMs, widthPx, heightPx, fontSizePx, chosen, dir, speed, durationMs, exitMs)
        val lane = lanes[chosen]
        lane.last = entry
        if (exitMs > lane.lastExitMs) lane.lastExitMs = exitMs
        active.add(entry)
        return true
    }

    private fun scheduleFixed(
        danmaku: Danmaku,
        nowMs: Long,
        widthPx: Float,
        heightPx: Float,
        fontSizePx: Float,
        fromTop: Boolean,
    ): Boolean {
        val laneCount = layout.laneCount
        var chosen = -1
        if (fromTop) {
            for (laneIndex in 0 until laneCount) {
                if (isLaneFree(lanes[laneIndex], nowMs)) {
                    chosen = laneIndex
                    break
                }
            }
        } else {
            for (laneIndex in laneCount - 1 downTo 0) {
                if (isLaneFree(lanes[laneIndex], nowMs)) {
                    chosen = laneIndex
                    break
                }
            }
        }
        if (chosen < 0) return false

        val durationMs = LaneLayout.FIXED_DURATION_MS
        val exitMs = nowMs + durationMs
        val entry = obtainActive(danmaku, nowMs, widthPx, heightPx, fontSizePx, chosen, null, 0.0, durationMs, exitMs)
        val lane = lanes[chosen]
        lane.blockedUntilMs = exitMs
        if (exitMs > lane.lastExitMs) lane.lastExitMs = exitMs
        lane.last = null
        active.add(entry)
        return true
    }

    private fun isLaneFree(lane: Lane, t0: Long): Boolean =
        lane.blockedUntilMs <= t0 && lane.lastExitMs <= t0

    /**
     * 滚动弹幕可用判定（docs/danmaku-engine.md §6.1）：
     * 1. 固定弹幕占用已结束（blockedUntilMs <= t0）。
     * 2. 前一条已完全离开时轨道空闲；否则必须同向且通过间距与防追尾检查。
     */
    private fun canPlaceScroll(lane: Lane, t0: Long, dir: ScrollDir, speed: Double, gap: Double): Boolean {
        if (lane.blockedUntilMs > t0) return false
        val prev = lane.last
        if (prev != null) {
            if (t0 >= lane.lastExitMs) return true
            if (prev.dir != dir) return false
            return followsSafely(prev, t0, speed, gap)
        }
        return lane.lastExitMs <= t0
    }

    /**
     * 与同向前一条滚动弹幕的间距与追尾判定。
     *
     * clearance 为前一条尾部到屏幕入口边缘的距离（左右镜像后同一表达式）：
     * - 不重叠：clearance >= gap。
     * - 不追尾：v_new <= v_prev 安全；否则要求 clearance >= (v_new - v_prev) × (prev.exitMs - t0)，
     *   等价于追尾时刻 tHit = clearance / (v_new - v_prev) 满足 t0 + tHit >= prev.exitMs。
     *   边界取等号时通过（EPSILON_PX 容纳浮点舍入）。
     */
    private fun followsSafely(prev: ActiveDanmaku, t0: Long, speed: Double, gap: Double): Boolean {
        val prevWidth = prev.widthPx.toDouble()
        val prevSpeed = prev.speedPxPerMs.toDouble()
        val elapsed = (t0 - prev.spawnMs).toDouble()
        val clearance: Double = when (prev.dir) {
            ScrollDir.RightToLeft -> prevSpeed * elapsed - prevWidth
            ScrollDir.LeftToRight -> -prevWidth + prevSpeed * elapsed
            null -> return true
        }
        if (clearance + EPSILON_PX < gap) return false
        if (speed <= prevSpeed) return true
        val exitInMs = (prev.exitMs - t0).toDouble()
        return clearance + EPSILON_PX >= (speed - prevSpeed) * exitInMs
    }

    private fun obtainActive(
        danmaku: Danmaku,
        nowMs: Long,
        widthPx: Float,
        heightPx: Float,
        fontSizePx: Float,
        lane: Int,
        dir: ScrollDir?,
        speedPxPerMs: Double,
        durationMs: Long,
        exitMs: Long,
    ): ActiveDanmaku {
        val entry = if (pool.isEmpty()) ActiveDanmaku() else pool.removeAt(pool.size - 1)
        entry.danmaku = danmaku
        entry.lane = lane
        entry.dir = dir
        entry.spawnMs = nowMs
        entry.exitMs = exitMs
        entry.widthPx = widthPx
        entry.heightPx = heightPx
        entry.fontSizePx = fontSizePx
        entry.speedPxPerMs = speedPxPerMs.toFloat()
        entry.durationMs = durationMs
        entry.x = 0f
        entry.y = 0f
        entry.alpha = layout.opacity
        entry.scale = layout.drawScaleFor(danmaku.fontSizeSp)
        entry.colorArgb = Danmaku.argbOf(danmaku.colorRgb)
        entry.shadow = layout.shadow
        return entry
    }

    private fun removeFromLane(entry: ActiveDanmaku) {
        val laneIndex = entry.lane
        if (laneIndex in lanes.indices && lanes[laneIndex].last === entry) {
            lanes[laneIndex].last = null
        }
    }

    private fun recycle(entry: ActiveDanmaku) {
        entry.danmaku = PlaceholderDanmaku
        pool.add(entry)
    }

    private fun clearActive() {
        for (index in active.indices) {
            val entry = active[index]
            removeFromLane(entry)
            recycle(entry)
        }
        active.clear()
    }

    private companion object {
        /** 追尾边界判定的浮点容差（px），远小于 1px，仅吸收 Double 舍入。 */
        const val EPSILON_PX = 1e-6

        val EMPTY_LANES: Array<Lane> = emptyArray()
    }
}
