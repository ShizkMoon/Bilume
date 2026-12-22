package app.bilume.core.player

import app.bilume.core.common.AppError

/**
 * 可播放媒体（docs/player-engine.md §3）。
 *
 * - [Dash]：本地生成的 MPD 清单 + 可用时的渐进流回退；
 * - [Progressive]：`MergingMediaSource(ProgressiveMediaSource(video), ProgressiveMediaSource(audio))`；
 * - [Unavailable]：解析失败且无回退时使用。
 */
sealed interface PlayableMedia {
    data class Dash(
        val manifestXml: String,
        val cacheKey: String,
        val mimeType: String = DASH_MIME_TYPE,
        val fallback: Progressive? = null,
    ) : PlayableMedia

    data class Progressive(
        val videoUrl: String,
        val audioUrl: String?,
    ) : PlayableMedia

    data class Unavailable(val error: AppError) : PlayableMedia

    companion object {
        const val DASH_MIME_TYPE: String = "application/dash+xml"
    }
}

/**
 * B 站 DASH `segment_base`：初始化段与索引段的字节范围。
 *
 * 只有同时具备 [initialization] 与 [indexRange] 才能生成 SegmentBase MPD。
 */
data class DashSegmentBase(
    val initialization: String? = null,
    val indexRange: String? = null,
) {
    val isComplete: Boolean
        get() = !initialization.isNullOrBlank() && !indexRange.isNullOrBlank()
}
