package app.bilume.core.danmaku

/**
 * 弹幕区视口（docs/danmaku-engine.md §5）。由 UI 层按播放器容器尺寸、系统字体缩放与字幕占位计算。
 *
 * - [playableTopPx]、[playableBottomPx]：可用绘制区的上下边界（px）；底部已扣除字幕/安全区。
 * - [density]：dp 到 px 的密度。
 * - [fontScale]：系统字体缩放，参与字号计算。
 */
data class DanmakuViewport(
    val widthPx: Int,
    val heightPx: Int,
    val playableTopPx: Int,
    val playableBottomPx: Int,
    val density: Float,
    val fontScale: Float = 1f,
) {
    /** 可播放区原始高度（未乘 [DanmakuConfig.areaFraction]）。 */
    val playableHeightPx: Int
        get() = (playableBottomPx - playableTopPx).coerceAtLeast(0)

    companion object {
        /** 以整个视口作为可播放区，无字幕扣除。 */
        fun full(
            widthPx: Int,
            heightPx: Int,
            density: Float,
            fontScale: Float = 1f,
        ): DanmakuViewport = DanmakuViewport(
            widthPx = widthPx,
            heightPx = heightPx,
            playableTopPx = 0,
            playableBottomPx = heightPx,
            density = density,
            fontScale = fontScale,
        )
    }
}
