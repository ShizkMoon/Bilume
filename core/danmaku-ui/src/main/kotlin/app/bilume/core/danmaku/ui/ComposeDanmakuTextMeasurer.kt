package app.bilume.core.danmaku.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.bilume.core.danmaku.DanmakuSession
import app.bilume.core.danmaku.DanmakuTextMeasurer
import kotlin.math.ceil

/**
 * 基于 Compose [TextMeasurer] 的引擎文本测量实现（docs/danmaku-engine.md §5、§7）。
 *
 * 引擎传入的 `fontSizePx` 已包含 viewport 的 density 与系统 fontScale；本实现再用同一
 * density/fontScale 把 px 还原为 sp 交给 [TextMeasurer]，使实际字形尺寸严格等于引擎
 * 计算的字号。字体固定使用系统默认 [FontFamily.Default]（或调用方覆盖），不引用任何
 * `R.font`。
 *
 * 单行测量：`maxLines = 1`、`softWrap = false`、换行符/制表符先替换为空格，避免多行文本
 * 撑破轨道；超宽文本保持完整宽度，由引擎按 `w > W` 调度并在绘制时裁剪到视口。
 */
class ComposeDanmakuTextMeasurer(
    private val textMeasurer: TextMeasurer,
    private val densityProvider: () -> Density,
    private val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    private val fontFamily: FontFamily = FontFamily.Default,
) : DanmakuTextMeasurer, DanmakuTextLayoutSource {

    constructor(
        textMeasurer: TextMeasurer,
        density: Density,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        fontFamily: FontFamily = FontFamily.Default,
    ) : this(
        textMeasurer = textMeasurer,
        densityProvider = { density },
        layoutDirection = layoutDirection,
        fontFamily = fontFamily,
    )

    override fun measureWidthPx(content: String, fontSizePx: Float): Float {
        val layout = measureLayout(content, fontSizePx)
        val width = layout.size.width.toFloat()
        return if (width > 0f) width else MIN_WIDTH_PX
    }

    override fun measureHeightPx(fontSizePx: Float): Float {
        val cjkHeight = measureLayout(HEIGHT_SAMPLE_CJK, fontSizePx).size.height
        val latinHeight = measureLayout(HEIGHT_SAMPLE_LATIN, fontSizePx).size.height
        val height = maxOf(cjkHeight, latinHeight).toFloat()
        if (height > 0f) return height
        return ceil(sanitizeFontSize(fontSizePx) * FALLBACK_LINE_HEIGHT_FACTOR)
    }

    /**
     * 测量单行文本布局；供绘制层布局缓存复用。字号非正或非有限时回退到 16px。
     */
    override fun measureLayout(content: String, fontSizePx: Float): TextLayoutResult {
        val density = densityProvider()
        val safeSize = sanitizeFontSize(fontSizePx)
        val style = TextStyle(
            fontSize = (safeSize / fontScaleFactor(density)).sp,
            fontFamily = fontFamily,
        )
        return textMeasurer.measure(
            text = DanmakuOverlayLayout.singleLineContent(content),
            style = style,
            overflow = TextOverflow.Clip,
            softWrap = false,
            maxLines = 1,
            layoutDirection = layoutDirection,
            density = density,
            skipCache = true,
        )
    }

    private fun fontScaleFactor(density: Density): Float {
        val factor = density.density * density.fontScale
        return if (factor.isFinite() && factor > 0f) factor else 1f
    }

    /**
     * 当前 density / fontScale 的指纹（布局结果依赖二者）；变化时度量存储应清空缓存。
     */
    override fun styleKey(): Long {
        val density = densityProvider()
        val densityBits = if (density.density.isFinite() && density.density > 0f) {
            density.density.toRawBits()
        } else {
            0
        }
        val fontScaleBits = if (density.fontScale.isFinite() && density.fontScale > 0f) {
            density.fontScale.toRawBits()
        } else {
            0
        }
        return (densityBits.toLong() shl 32) or (fontScaleBits.toLong() and 0xFFFF_FFFFL)
    }

    private fun sanitizeFontSize(fontSizePx: Float): Float =
        if (fontSizePx.isFinite() && fontSizePx > 0f) fontSizePx else DEFAULT_FONT_SIZE_PX

    companion object {
        private const val DEFAULT_FONT_SIZE_PX = 16f
        private const val MIN_WIDTH_PX = 1f
        private const val FALLBACK_LINE_HEIGHT_FACTOR = 1.3f
        private const val HEIGHT_SAMPLE_CJK = "国"
        private const val HEIGHT_SAMPLE_LATIN = "Ag"
    }
}

/**
 * 记住一个随系统 density/fontScale 更新的 [ComposeDanmakuTextMeasurer]。
 *
 * 只随 [textMeasurer]/[fontFamily] 重建；density 通过 [rememberUpdatedState] 读取，
 * 字体缩放变化不需要重建会话。
 */
@Composable
fun rememberComposeDanmakuTextMeasurer(
    fontFamily: FontFamily = FontFamily.Default,
    textMeasurer: TextMeasurer = rememberTextMeasurer(cacheSize = 0),
): ComposeDanmakuTextMeasurer {
    val densityState = rememberUpdatedState(LocalDensity.current)
    return remember(textMeasurer, fontFamily) {
        ComposeDanmakuTextMeasurer(
            textMeasurer = textMeasurer,
            densityProvider = { densityState.value },
            fontFamily = fontFamily,
        )
    }
}

/**
 * 创建使用 Compose 文本测量的 [DanmakuSession]。
 *
 * 会话持有 [ComposeDanmakuTextMetrics]：调度时查宽度测得的 `TextLayoutResult` 直接供
 * [DanmakuOverlay] 绘制复用，同一 `(content, fontSizePx)` 每帧只测量一次。
 * 分段数据由调用方载入。
 */
@Composable
fun rememberDanmakuSession(
    fontFamily: FontFamily = FontFamily.Default,
    textMeasurer: TextMeasurer = rememberTextMeasurer(cacheSize = 0),
): DanmakuSession {
    val measurer = rememberComposeDanmakuTextMeasurer(fontFamily = fontFamily, textMeasurer = textMeasurer)
    return remember(measurer) {
        DanmakuSession(ComposeDanmakuTextMetrics(measurer))
    }
}
