package app.bilume.core.danmaku

/**
 * 文本尺寸测量抽象：绘制层用 Compose 文本测量实现，纯 JVM 测试用 [DefaultDanmakuTextMeasurer]。
 *
 * 单位均为 px。实现必须无副作用且线程安全，结果会被 [DanmakuTextMetrics] 缓存。
 */
interface DanmakuTextMeasurer {
    /** 单行文本在 [fontSizePx] 下的宽度。 */
    fun measureWidthPx(content: String, fontSizePx: Float): Float

    /** [fontSizePx] 对应的行高（含行间距）。 */
    fun measureHeightPx(fontSizePx: Float): Float
}

/**
 * 不依赖字体度量的近似实现，用于纯 JVM 测试与无绘制层的兜底。
 *
 * 宽度按字符类别估算：全角/CJK 记 1.0 em，空格记 0.33 em，其余记 0.55 em；行高记 1.3 em。
 * 真实绘制必须传入基于 `androidx.compose.ui.text.TextMeasurer` 的实现（见 core:danmaku-ui，T13）。
 */
object DefaultDanmakuTextMeasurer : DanmakuTextMeasurer {
    private const val WIDE_EM = 1.0f
    private const val SPACE_EM = 0.33f
    private const val NARROW_EM = 0.55f
    private const val LINE_HEIGHT_FACTOR = 1.3f

    override fun measureWidthPx(content: String, fontSizePx: Float): Float {
        var units = 0f
        var index = 0
        val length = content.length
        while (index < length) {
            val codePoint = content.codePointAt(index)
            units += when {
                codePoint == ' '.code -> SPACE_EM
                isWideCodePoint(codePoint) -> WIDE_EM
                else -> NARROW_EM
            }
            index += Character.charCount(codePoint)
        }
        return kotlin.math.ceil(units * fontSizePx)
    }

    override fun measureHeightPx(fontSizePx: Float): Float = kotlin.math.ceil(fontSizePx * LINE_HEIGHT_FACTOR)

    private fun isWideCodePoint(codePoint: Int): Boolean =
        codePoint in 0x1100..0x115F ||
            codePoint in 0x2E80..0xA4CF ||
            codePoint in 0xAC00..0xD7A3 ||
            codePoint in 0xF900..0xFAFF ||
            codePoint in 0xFE30..0xFE4F ||
            codePoint in 0xFF00..0xFF60 ||
            codePoint in 0xFFE0..0xFFE6 ||
            codePoint in 0x20000..0x3FFFD
}

/**
 * 会话使用的文本度量存储：宽度、行高与每帧新测量预算（docs/danmaku-engine.md §7、§8）。
 *
 * 绘制层（core:danmaku-ui）提供一个实现，把宽度与 `TextLayoutResult` 布局合并到同一份
 * 缓存：会话查宽度时测得的布局直接供绘制复用，同一 `(content, fontSizePx)` 每帧只测一次。
 * 纯 JVM 环境使用 [DanmakuWidthCache]。
 *
 * 实现只在会话所属的绘制线程调用，无需线程安全。
 */
interface DanmakuTextMetrics {
    /**
     * 每帧开始时调用，重置本帧新测量预算。[maxNewPerFrame] 是上限，实现可再按自身构造
     * 配置取更小值；预算耗尽后 [widthPx] 返回 null，调用方应把条目推迟到下一帧。
     */
    fun beginFrame(maxNewPerFrame: Int = DEFAULT_MAX_NEW_PER_FRAME)

    /** 查询宽度：命中直接返回；未命中且预算未用完时测量；预算耗尽返回 null。 */
    fun widthPx(content: String, fontSizePx: Float): Float?

    /** 查询行高；按字号缓存，不消耗每帧预算。 */
    fun heightPx(fontSizePx: Float): Float

    /** 清空全部缓存（离开页面或样式体系改变时调用）。 */
    fun clear()

    companion object {
        /** 正常质量下每帧最多新测量的文本数。 */
        const val DEFAULT_MAX_NEW_PER_FRAME = 12
    }
}

/**
 * 纯 JVM 宽度/行高缓存与每帧测量预算（docs/danmaku-engine.md §7、§8）。
 *
 * - 键为 `(content, fontSizePx)`，按 content 分桶（桶内顺序比较字号），命中路径不分配
 *   键对象；LRU 上限 [maxEntries]（默认 4096，单段 6000 条时覆盖活跃窗口与整段预热）。
 * - 每帧由 [beginFrame] 重置预算，实际预算 = min(构造值 [maxNewPerFrame], 传入上限)；
 *   未命中且预算耗尽时 [widthPx] 返回 null，调度器把该条目推迟到下一帧。
 * - 行高按字号缓存，字号取值很少，不计入预算。
 */
class DanmakuWidthCache(
    private val measurer: DanmakuTextMeasurer = DefaultDanmakuTextMeasurer,
    maxEntries: Int = DEFAULT_MAX_ENTRIES,
    maxNewPerFrame: Int = DanmakuTextMetrics.DEFAULT_MAX_NEW_PER_FRAME,
) : DanmakuTextMetrics {
    private val capacity: Int = maxEntries.coerceAtLeast(0)
    private val configuredBudget: Int = maxNewPerFrame.coerceAtLeast(0)
    private var frameBudget: Int = configuredBudget

    private val buckets = LinkedHashMap<String, Bucket>(64, 0.75f, true)
    private var entryCount = 0
    private val heights = HashMap<Int, Float>(8)
    private var measuredThisFrame = 0

    /** 当前缓存条目数（含本帧新增）。 */
    val size: Int
        get() = entryCount

    override fun beginFrame(maxNewPerFrame: Int) {
        measuredThisFrame = 0
        frameBudget = minOf(configuredBudget, maxNewPerFrame.coerceAtLeast(0))
    }

    override fun widthPx(content: String, fontSizePx: Float): Float? {
        val safeSize = if (fontSizePx.isFinite() && fontSizePx > 0f) fontSizePx else MIN_FONT_SIZE_PX
        val bucket = buckets[content]
        if (bucket != null) {
            val cached = bucket.get(safeSize)
            if (cached >= 0f) return cached
        }
        if (measuredThisFrame >= frameBudget) return null
        measuredThisFrame++
        val measured = measurer.measureWidthPx(content, safeSize)
        val width = if (measured.isFinite() && measured > 0f) measured else MIN_MEASURED_PX
        store(content, safeSize, width)
        return width
    }

    override fun heightPx(fontSizePx: Float): Float {
        val safeSize = if (fontSizePx.isFinite() && fontSizePx > 0f) fontSizePx else MIN_FONT_SIZE_PX
        val key = safeSize.toRawBits()
        val cached = heights[key]
        if (cached != null) return cached
        val measured = measurer.measureHeightPx(safeSize)
        val height = if (measured.isFinite() && measured > 0f) measured else MIN_MEASURED_PX
        heights[key] = height
        return height
    }

    override fun clear() {
        buckets.clear()
        entryCount = 0
        heights.clear()
        measuredThisFrame = 0
        frameBudget = configuredBudget
    }

    private fun store(content: String, fontSizePx: Float, width: Float) {
        // 超长文本只返回本次测量结果，不进入缓存，避免长串占据缓存与拖慢比较。
        if (DanmakuDisplayLimits.exceeds(content)) return
        val bucket = buckets[content] ?: Bucket().also { buckets[content] = it }
        if (bucket.put(fontSizePx, width)) entryCount++
        evictIfNeeded()
    }

    private fun evictIfNeeded() {
        if (entryCount <= capacity) return
        val iterator = buckets.entries.iterator()
        while (entryCount > capacity && iterator.hasNext()) {
            val entry = iterator.next()
            entryCount -= entry.value.size
            iterator.remove()
        }
        if (entryCount < 0) entryCount = 0
    }

    private class Bucket {
        private var sizes = FloatArray(1)
        private var widths = FloatArray(1)

        var size: Int = 0
            private set

        /** 返回缓存的宽度；未命中返回 -1（宽度恒为正）。 */
        fun get(fontSizePx: Float): Float {
            var index = 0
            while (index < size) {
                if (sizes[index] == fontSizePx) return widths[index]
                index++
            }
            return -1f
        }

        /** 写入条目；新增返回 true，覆盖已有字号返回 false。 */
        fun put(fontSizePx: Float, width: Float): Boolean {
            var index = 0
            while (index < size) {
                if (sizes[index] == fontSizePx) {
                    widths[index] = width
                    return false
                }
                index++
            }
            if (size == sizes.size) {
                val newCapacity = size + 1
                sizes = sizes.copyOf(newCapacity)
                widths = widths.copyOf(newCapacity)
            }
            sizes[size] = fontSizePx
            widths[size] = width
            size++
            return true
        }
    }

    companion object {
        /** 默认容量：900 活跃窗口（3 × 300 上限）加换场余量，覆盖 6000 条单段的大部分内容。 */
        const val DEFAULT_MAX_ENTRIES = 4096
        private const val MIN_FONT_SIZE_PX = 1f
        private const val MIN_MEASURED_PX = 1f
    }
}
