package app.bilume.core.danmaku.ui

import androidx.compose.ui.text.TextLayoutResult
import app.bilume.core.danmaku.DanmakuTextMetrics

/**
 * 布局测量来源：绘制层用 [ComposeDanmakuTextMeasurer] 实现，测试可替换计数替身。
 *
 * [styleKey] 表示影响布局结果的样式 fingerprint（density / fontScale 等）；变化后
 * [ComposeDanmakuTextMetrics] 清空缓存，避免旧布局被复用。
 */
interface DanmakuTextLayoutSource {
    /** 测量单行文本布局；字号非正或非有限时由实现回退到默认字号。 */
    fun measureLayout(content: String, fontSizePx: Float): TextLayoutResult

    /** 行高（px），按字号。 */
    fun measureHeightPx(fontSizePx: Float): Float

    /** 样式 fingerprint；变化时清空全部缓存。 */
    fun styleKey(): Long
}

/**
 * 会话与绘制层共享的文本度量存储（docs/danmaku-engine.md §7、§8）。
 *
 * 宽度直接取自一次 `TextLayoutResult` 测量结果，布局缓存同时供 [DanmakuOverlay] 绘制
 * 复用：会话查宽度时测得的布局就是绘制用的布局，同一 `(content, fontSizePx)` 每帧
 * 只测一次。缓存为有界 LRU（默认 [DanmakuLayoutCache.DEFAULT_MAX_ENTRIES] = 4096 条），
 * 每帧新测量预算由会话按质量降级级别传入，预算检查发生在首次测量之前。
 *
 * 非线程安全，只在绘制线程调用。
 */
class ComposeDanmakuTextMetrics(
    private val source: DanmakuTextLayoutSource,
    maxEntries: Int = DanmakuLayoutCache.DEFAULT_MAX_ENTRIES,
) : DanmakuTextMetrics {

    private val layouts = DanmakuLayoutCache<TextLayoutResult>(
        maxEntries = maxEntries,
        defaultMaxNewPerFrame = DanmakuTextMetrics.DEFAULT_MAX_NEW_PER_FRAME,
    ) { content, fontSizePx -> source.measureLayout(content, fontSizePx) }

    private val heights = HashMap<Int, Float>(8)
    private var activeStyleKey: Long = UNSET_STYLE_KEY

    /** 当前缓存的布局条目数（含宽度命中与绘制布局，同一份缓存）。 */
    val layoutCacheSize: Int
        get() = layouts.size

    override fun beginFrame(maxNewPerFrame: Int) {
        val styleKey = source.styleKey()
        if (styleKey != activeStyleKey) {
            activeStyleKey = styleKey
            layouts.clear()
            heights.clear()
        }
        layouts.beginFrame(maxNewPerFrame)
    }

    override fun widthPx(content: String, fontSizePx: Float): Float? {
        val layout = layouts.getOrMeasure(content, fontSizePx) ?: return null
        val width = layout.size.width.toFloat()
        return if (width.isFinite() && width > 0f) width else MIN_WIDTH_PX
    }

    /** 取绘制用布局；命中返回与 [widthPx] 共享的同一实例，预算耗尽返回 null。 */
    fun layoutFor(content: String, fontSizePx: Float): TextLayoutResult? =
        layouts.getOrMeasure(content, fontSizePx)

    override fun heightPx(fontSizePx: Float): Float {
        val safeSize = if (fontSizePx.isFinite() && fontSizePx > 0f) fontSizePx else MIN_FONT_SIZE_PX
        val key = safeSize.toRawBits()
        val cached = heights[key]
        if (cached != null) return cached
        val measured = source.measureHeightPx(safeSize)
        val height = if (measured.isFinite() && measured > 0f) measured else MIN_WIDTH_PX
        heights[key] = height
        return height
    }

    override fun clear() {
        layouts.clear()
        heights.clear()
    }

    private companion object {
        const val UNSET_STYLE_KEY = Long.MIN_VALUE
        const val MIN_FONT_SIZE_PX = 1f
        const val MIN_WIDTH_PX = 1f
    }
}
