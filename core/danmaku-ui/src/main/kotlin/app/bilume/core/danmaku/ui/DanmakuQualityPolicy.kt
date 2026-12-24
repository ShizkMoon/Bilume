package app.bilume.core.danmaku.ui

import app.bilume.core.danmaku.DanmakuConfig

/**
 * 低端设备自适应降级策略（docs/danmaku-engine.md §8）。
 *
 * 绘制层每帧记录一次帧耗时（[recordFrame]，含测量/过滤/调度/绘制提交）与一次
 * 文本测量耗时（[recordMeasurement]，独立窗口）；任一窗口内慢样本达到
 * [slowFramesToDegrade] 时降一级，连续快帧（≤ [recoverFrameNanos]）保持
 * [recoverHoldNanos] 后恢复一级。降级只影响阴影与每帧新测量预算，不改变时间、速度与轨道
 * 几何，避免画面跳动：
 *
 * | level | 阴影 | 每帧新测量上限 |
 * |---|---|---|
 * | 0 | 按配置 | 12 |
 * | 1 | 关闭 | 8 |
 * | 2 | 关闭 | 4 |
 *
 * 非线程安全，只在绘制线程调用；[recordFrame] 不分配对象。
 */
class DanmakuQualityPolicy(
    private val slowFrameNanos: Long = DEFAULT_SLOW_FRAME_NANOS,
    private val recoverFrameNanos: Long = DEFAULT_RECOVER_FRAME_NANOS,
    private val windowFrames: Int = DEFAULT_WINDOW_FRAMES,
    slowFramesToDegrade: Int = DEFAULT_SLOW_FRAMES_TO_DEGRADE,
    private val recoverHoldNanos: Long = DEFAULT_RECOVER_HOLD_NANOS,
    measurementSlowNanos: Long = DEFAULT_SLOW_MEASUREMENT_NANOS,
) {
    private val samples = LongArray(windowFrames.coerceAtLeast(1))
    private val measurementSamples = LongArray(windowFrames.coerceAtLeast(1))
    private val slowThreshold = slowFrameNanos.coerceAtLeast(0L)
    private val measurementSlowThreshold = measurementSlowNanos.coerceAtLeast(0L)
    private val recoverThreshold = recoverFrameNanos.coerceAtLeast(0L)
    private val degradeThreshold = slowFramesToDegrade.coerceIn(1, samples.size)
    private val holdNanos = recoverHoldNanos.coerceAtLeast(0L)

    private var writeIndex = 0
    private var sampleCount = 0
    private var slowCount = 0
    private var measurementWriteIndex = 0
    private var measurementSampleCount = 0
    private var measurementSlowCount = 0
    private var fastSinceNanos = UNSET

    private var cachedBase: DanmakuConfig? = null
    private var cachedLevel = -1
    private var cachedConfig: DanmakuConfig? = null

    /** 当前降级级别，0 为正常，最大 [MAX_LEVEL]。 */
    var level: Int = 0
        private set

    /** 当前级别允许的每帧新测量条数。 */
    val measurementBudget: Int
        get() = when (level) {
            0 -> MAX_MEASUREMENTS_PER_FRAME
            1 -> REDUCED_MEASUREMENTS_PER_FRAME
            else -> MIN_MEASUREMENTS_PER_FRAME
        }

    /**
     * 返回应用降级后的配置；级别与 [base] 未变时返回缓存实例，绘制帧内不分配对象。
     * 只关闭阴影，其余字段原样透传。
     */
    fun effectiveConfig(base: DanmakuConfig): DanmakuConfig {
        if (base === cachedBase && level == cachedLevel) {
            cachedConfig?.let { return it }
        }
        val result = if (base.shadow && level > 0) base.copy(shadow = false) else base
        cachedBase = base
        cachedLevel = level
        cachedConfig = result
        return result
    }

    /** 记录一帧绘制阶段耗时（纳秒）；[nowNanos] 为单调时钟。 */
    fun recordFrame(costNanos: Long, nowNanos: Long) {
        val cost = costNanos.coerceAtLeast(0L)
        if (sampleCount == samples.size) {
            if (samples[writeIndex] >= slowThreshold) slowCount--
        } else {
            sampleCount++
        }
        samples[writeIndex] = cost
        if (cost >= slowThreshold) slowCount++
        writeIndex = (writeIndex + 1) % samples.size

        if (slowCount >= degradeThreshold) {
            degrade()
            return
        }
        if (level > 0 && cost <= recoverThreshold) {
            if (fastSinceNanos == UNSET || nowNanos < fastSinceNanos) {
                fastSinceNanos = nowNanos
            } else if (nowNanos - fastSinceNanos >= holdNanos) {
                level--
                fastSinceNanos = nowNanos
                resetWindow()
            }
        } else {
            fastSinceNanos = UNSET
        }
    }

    /**
     * 记录一帧文本测量（宽度/行高）耗时（纳秒）；与帧耗时分开窗口统计，
     * 慢测量达到阈值同样触发降级。[nowNanos] 为单调时钟。
     */
    fun recordMeasurement(costNanos: Long, nowNanos: Long) {
        val cost = costNanos.coerceAtLeast(0L)
        if (measurementSampleCount == measurementSamples.size) {
            if (measurementSamples[measurementWriteIndex] >= measurementSlowThreshold) {
                measurementSlowCount--
            }
        } else {
            measurementSampleCount++
        }
        measurementSamples[measurementWriteIndex] = cost
        if (cost >= measurementSlowThreshold) measurementSlowCount++
        measurementWriteIndex = (measurementWriteIndex + 1) % measurementSamples.size
        if (measurementSlowCount >= degradeThreshold) {
            degrade()
        }
    }

    private fun degrade() {
        if (level < MAX_LEVEL) level++
        fastSinceNanos = UNSET
        resetWindow()
    }

    private fun resetWindow() {
        writeIndex = 0
        sampleCount = 0
        slowCount = 0
        measurementWriteIndex = 0
        measurementSampleCount = 0
        measurementSlowCount = 0
    }

    companion object {
        const val MAX_LEVEL = 2
        const val DEFAULT_WINDOW_FRAMES = 30
        const val DEFAULT_SLOW_FRAMES_TO_DEGRADE = 15
        const val DEFAULT_SLOW_FRAME_NANOS = 4_000_000L
        const val DEFAULT_SLOW_MEASUREMENT_NANOS = DEFAULT_SLOW_FRAME_NANOS
        const val DEFAULT_RECOVER_FRAME_NANOS = 2_000_000L
        const val DEFAULT_RECOVER_HOLD_NANOS = 30_000_000_000L
        const val MAX_MEASUREMENTS_PER_FRAME = 12
        const val REDUCED_MEASUREMENTS_PER_FRAME = 8
        const val MIN_MEASUREMENTS_PER_FRAME = 4
        private const val UNSET = Long.MIN_VALUE
    }
}
