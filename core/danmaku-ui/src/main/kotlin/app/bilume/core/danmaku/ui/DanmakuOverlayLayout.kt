package app.bilume.core.danmaku.ui

import app.bilume.core.danmaku.DanmakuViewport
import kotlin.math.roundToInt

/**
 * 覆盖层的纯布局函数（docs/danmaku-engine.md §5）。
 *
 * 不依赖 Compose 运行时，可在纯 JVM 单测中验证。
 */
object DanmakuOverlayLayout {
    /**
     * 由容器尺寸、系统 density/fontScale 与底部保留区计算引擎视口。
     *
     * - [playableTopPx] 默认 0；[playableBottomPx] 扣除 [bottomReservePx]（字幕/底部安全区）。
     * - 非有限或非正的 density/fontScale 回退为 1；负数保留区按 0 处理；保留区超过高度时
     *   可播放高度为 0（引擎得到 0 条轨道，不绘制）。
     */
    fun computeViewport(
        widthPx: Int,
        heightPx: Int,
        density: Float,
        fontScale: Float,
        bottomReservePx: Float = 0f,
        playableTopPx: Int = 0,
    ): DanmakuViewport {
        val safeWidth = widthPx.coerceAtLeast(0)
        val safeHeight = heightPx.coerceAtLeast(0)
        val top = playableTopPx.coerceIn(0, safeHeight)
        val reserve = if (bottomReservePx.isFinite() && bottomReservePx > 0f) {
            bottomReservePx.roundToInt().coerceAtLeast(0)
        } else {
            0
        }
        val bottom = (safeHeight - reserve).coerceIn(top, safeHeight)
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val safeFontScale = if (fontScale.isFinite() && fontScale > 0f) fontScale else 1f
        return DanmakuViewport(
            widthPx = safeWidth,
            heightPx = safeHeight,
            playableTopPx = top,
            playableBottomPx = bottom,
            density = safeDensity,
            fontScale = safeFontScale,
        )
    }

    /**
     * 把换行符与制表符替换为空格，保证单行测量与单行绘制一致、不溢出轨道。
     *
     * 不含需要替换的字符时直接返回原字符串，避免热路径分配。
     */
    fun singleLineContent(content: String): String {
        var needsNormalize = false
        var index = 0
        while (index < content.length) {
            val char = content[index]
            if (char == '\n' || char == '\r' || char == '\t') {
                needsNormalize = true
                break
            }
            index++
        }
        if (!needsNormalize) return content
        val builder = StringBuilder(content.length)
        index = 0
        while (index < content.length) {
            val char = content[index]
            when {
                char == '\r' -> {
                    builder.append(' ')
                    if (index + 1 < content.length && content[index + 1] == '\n') index++
                }
                char == '\n' || char == '\t' -> builder.append(' ')
                else -> builder.append(char)
            }
            index++
        }
        return builder.toString()
    }
}
