package app.bilume.feature.video

/** 视频真实显示比例（宽/高，已约分并限制在 Android PiP 允许范围内）。 */
data class VideoPipAspect(val width: Int, val height: Int)

/** 播放器在窗口坐标系中的矩形，用于 PiP 的 sourceRectHint。 */
data class VideoPipRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isValid: Boolean get() = width > 0 && height > 0
}

/**
 * PiP 参数策略：无真实视频宽高时回退 16:9；竖屏/4:3 按真实宽高设置，避免裁切。
 */
object VideoPipPolicy {
    const val DEFAULT_WIDTH: Int = 16
    const val DEFAULT_HEIGHT: Int = 9
    private const val MAX_LONG_SIDE: Long = 239L
    private const val MAX_SHORT_SIDE: Long = 100L

    fun aspectRatio(videoWidth: Int, videoHeight: Int): VideoPipAspect {
        if (videoWidth <= 0 || videoHeight <= 0) {
            return VideoPipAspect(DEFAULT_WIDTH, DEFAULT_HEIGHT)
        }
        val divisor = gcd(videoWidth, videoHeight)
        val width = videoWidth / divisor
        val height = videoHeight / divisor
        return when {
            width.toLong() * MAX_SHORT_SIDE > height.toLong() * MAX_LONG_SIDE ->
                VideoPipAspect(MAX_LONG_SIDE.toInt(), MAX_SHORT_SIDE.toInt())
            height.toLong() * MAX_SHORT_SIDE > width.toLong() * MAX_LONG_SIDE ->
                VideoPipAspect(MAX_SHORT_SIDE.toInt(), MAX_LONG_SIDE.toInt())
            else -> VideoPipAspect(width, height)
        }
    }

    fun sourceRectHint(rect: VideoPipRect?): VideoPipRect? =
        rect?.takeIf { it.isValid }

    /** Android 12（API 31）起支持 PictureInPictureParams.setAutoEnterEnabled。 */
    fun supportsAutoEnter(sdkInt: Int): Boolean = sdkInt >= 31

    /**
     * 是否允许系统在用户返回桌面时自动进入 PiP：需系统支持、用户开启自动 PiP、
     * 正在播放、页面处于前台且当前不在 PiP 中。
     */
    fun shouldAutoEnter(
        autoEnterEnabled: Boolean,
        isPlaying: Boolean,
        isActive: Boolean,
        inPip: Boolean,
        sdkInt: Int,
    ): Boolean = supportsAutoEnter(sdkInt) && autoEnterEnabled && isPlaying && isActive && !inPip

    private fun gcd(a: Int, b: Int): Int {
        var x = a
        var y = b
        while (y != 0) {
            val temp = x % y
            x = y
            y = temp
        }
        return x.coerceAtLeast(1)
    }
}
