package app.bilume.core.danmaku.ui

import app.bilume.core.danmaku.DanmakuDisplayLimits

/**
 * 文本布局缓存（docs/danmaku-engine.md §7、§8）：键为 `(content, fontSizePx)`，LRU 上限
 * [maxEntries]（默认 4096），每帧最多新测量 [defaultMaxNewPerFrame]（默认 12）条。
 *
 * 命中路径不分配键对象：按 content 字符串分桶，桶内顺序比较字号。颜色、透明度与阴影只在
 * 绘制参数中传入，不进入键。未命中且本帧预算耗尽时返回 null，调用方本帧跳过该条、
 * 下一帧重试。
 *
 * 内存预算：单条布局只保留文本排版结果（不含位图），约 0.5–1.5KB；4096 条上限约
 * 2–6MB，覆盖 300 活跃条目 + 整段预热窗口，单段 6000 条时不会无限增长。
 * 超过 [maxContentCodePoints]（默认 [DEFAULT_MAX_CONTENT_CODE_POINTS]）码点的超长文本
 * 仍按预算测量但不写入缓存，避免单条布局长期占用大量内存。
 *
 * 非线程安全，只在绘制线程调用。
 */
class DanmakuLayoutCache<T : Any>(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val defaultMaxNewPerFrame: Int = DEFAULT_MAX_NEW_PER_FRAME,
    private val maxContentCodePoints: Int = DEFAULT_MAX_CONTENT_CODE_POINTS,
    private val measure: (content: String, fontSizePx: Float) -> T,
) {
    private val buckets = LinkedHashMap<String, Bucket<T>>(64, 0.75f, true)
    private var entryCount = 0
    private var measuredThisFrame = 0
    private var frameBudget = defaultMaxNewPerFrame.coerceAtLeast(0)

    /** 当前缓存条目总数。 */
    val size: Int
        get() = entryCount

    /** 每帧开始时调用，重置本帧新测量预算；[maxNewPerFrame] 缺省为构造值，超出时按构造值封顶。 */
    fun beginFrame(maxNewPerFrame: Int = defaultMaxNewPerFrame) {
        measuredThisFrame = 0
        frameBudget = minOf(defaultMaxNewPerFrame.coerceAtLeast(0), maxNewPerFrame.coerceAtLeast(0))
    }

    /**
     * 命中直接返回；未命中且本帧预算未用完时调用 [measure] 并缓存；
     * 预算已用完返回 null。
     */
    fun getOrMeasure(content: String, fontSizePx: Float): T? {
        val safeSize = if (fontSizePx.isFinite() && fontSizePx > 0f) fontSizePx else MIN_FONT_SIZE_PX
        val bucket = buckets[content]
        if (bucket != null) {
            val cached = bucket.get(safeSize)
            if (cached != null) return cached
        }
        if (measuredThisFrame >= frameBudget) return null
        measuredThisFrame++
        val measured = measure(content, safeSize)
        store(content, safeSize, measured)
        return measured
    }

    /** 清空缓存（字体族或字号体系改变时调用）。 */
    fun clear() {
        buckets.clear()
        entryCount = 0
        measuredThisFrame = 0
        frameBudget = defaultMaxNewPerFrame.coerceAtLeast(0)
    }

    private fun store(content: String, fontSizePx: Float, value: T) {
        if (!isCacheable(content)) return
        val bucket = buckets[content] ?: Bucket<T>().also { buckets[content] = it }
        if (bucket.put(fontSizePx, value)) entryCount++
        evictIfNeeded()
    }

    /** 文本过长时不入缓存；未超过字符数上限时无需扫描码点。 */
    private fun isCacheable(content: String): Boolean {
        val limit = maxContentCodePoints
        if (limit <= 0) return false
        if (content.length <= limit) return true
        return content.codePointCount(0, content.length) <= limit
    }

    private fun evictIfNeeded() {
        val limit = maxEntries.coerceAtLeast(0)
        if (entryCount <= limit) return
        val iterator = buckets.entries.iterator()
        while (entryCount > limit && iterator.hasNext()) {
            val entry = iterator.next()
            entryCount -= entry.value.size
            iterator.remove()
        }
        if (entryCount < 0) entryCount = 0
    }

    private class Bucket<T : Any> {
        private var sizes = FloatArray(1)
        private var values = arrayOfNulls<Any>(1)

        var size: Int = 0
            private set

        fun get(fontSizePx: Float): T? {
            var index = 0
            while (index < size) {
                if (sizes[index] == fontSizePx) {
                    @Suppress("UNCHECKED_CAST")
                    return values[index] as T
                }
                index++
            }
            return null
        }

        /** 写入条目；新增返回 true，覆盖已有字号返回 false。 */
        fun put(fontSizePx: Float, value: T): Boolean {
            var index = 0
            while (index < size) {
                if (sizes[index] == fontSizePx) {
                    values[index] = value
                    return false
                }
                index++
            }
            if (size == sizes.size) {
                val newCapacity = size + 1
                sizes = sizes.copyOf(newCapacity)
                values = values.copyOf(newCapacity)
            }
            sizes[size] = fontSizePx
            values[size] = value
            size++
            return true
        }
    }

    companion object {
        /** 默认容量：覆盖 300 活跃条目与整段 6000 条的预热窗口，上限约 2–6MB 排版数据。 */
        const val DEFAULT_MAX_ENTRIES = 4096
        const val DEFAULT_MAX_NEW_PER_FRAME = 12
        const val DEFAULT_MAX_CONTENT_CODE_POINTS = DanmakuDisplayLimits.MAX_CONTENT_CODE_POINTS
        private const val MIN_FONT_SIZE_PX = 1f
    }
}
