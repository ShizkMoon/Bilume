package app.bilume.core.danmaku

/**
 * 文本尺寸测量抽象：绘制层用 Compose 文本测量实现，纯 JVM 测试用 [DefaultDanmakuTextMeasurer]。
 *
 * 单位均为 px。实现必须无副作用且线程安全，结果会被 [DanmakuWidthCache] 缓存。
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
 * 宽度/行高缓存与每帧测量预算（docs/danmaku-engine.md §7、§8）。
 *
 * - 宽度键为 `(content, fontSizePx)`，LRU 上限 [maxEntries]（默认 1500）。
 * - 每帧由 [beginFrame] 重置预算；未命中且预算耗尽时 [widthPx] 返回 null，
 *   调度器把该条目推迟到下一帧，避免密集帧集中测量。
 * - 行高按字号缓存，字号取值很少，不计入预算。
 */
class DanmakuWidthCache(
    private val measurer: DanmakuTextMeasurer = DefaultDanmakuTextMeasurer,
    maxEntries: Int = DEFAULT_MAX_ENTRIES,
    maxNewPerFrame: Int = DEFAULT_MAX_NEW_PER_FRAME,
) {
    private val capacity: Int = maxEntries.coerceAtLeast(0)
    private val frameBudget: Int = maxNewPerFrame.coerceAtLeast(0)

    private val entries = object : LinkedHashMap<WidthKey, Float>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<WidthKey, Float>?): Boolean =
            size > capacity
    }
    private val heights = HashMap<Int, Float>(8)
    private var measuredThisFrame = 0

    /** 当前缓存条目数（含本帧新增）。 */
    val size: Int
        get() = entries.size

    /** 每帧开始时调用，重置本帧新测量预算。 */
    fun beginFrame() {
        measuredThisFrame = 0
    }

    /**
     * 查询宽度：命中直接返回；未命中且本帧预算未用完时测量并缓存；
     * 预算已用完返回 null，调用方应推迟到下一帧。
     */
    fun widthPx(content: String, fontSizePx: Float): Float? {
        val key = WidthKey(content, fontSizePx)
        val cached = entries[key]
        if (cached != null) return cached
        if (measuredThisFrame >= frameBudget) return null
        measuredThisFrame++
        val measured = measurer.measureWidthPx(content, fontSizePx)
        val width = if (measured.isFinite() && measured > 0f) measured else MIN_MEASURED_PX
        entries[key] = width
        return width
    }

    /** 查询行高；按字号缓存，不消耗每帧预算。 */
    fun heightPx(fontSizePx: Float): Float {
        val safeSize = if (fontSizePx.isFinite() && fontSizePx > 0f) fontSizePx else 1f
        val key = safeSize.toRawBits()
        val cached = heights[key]
        if (cached != null) return cached
        val measured = measurer.measureHeightPx(safeSize)
        val height = if (measured.isFinite() && measured > 0f) measured else MIN_MEASURED_PX
        heights[key] = height
        return height
    }

    /** 清空缓存（离开页面或字号体系改变时调用）。 */
    fun clear() {
        entries.clear()
        heights.clear()
        measuredThisFrame = 0
    }

    private data class WidthKey(val content: String, val fontSizePx: Float)

    companion object {
        const val DEFAULT_MAX_ENTRIES = 1500
        const val DEFAULT_MAX_NEW_PER_FRAME = 12
        private const val MIN_MEASURED_PX = 1f
    }
}
