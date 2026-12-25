package app.bilume.core.player

import app.bilume.core.common.AppError

/**
 * 可播放媒体（docs/player-engine.md §3）。
 *
 * - [Dash]：本地生成的 MPD 清单 + 可用时的渐进流回退；
 * - [Progressive]：`MergingMediaSource(ProgressiveMediaSource(video), ProgressiveMediaSource(audio))`；
 * - [Hls]：外源番剧的 m3u8/HLS 流 + 自定义请求头；
 * - [Unavailable]：解析失败且无回退时使用。
 */
sealed interface PlayableMedia {
    data class Dash(
        val manifestXml: String,
        val cacheKey: String,
        val mimeType: String = DASH_MIME_TYPE,
        val fallback: Progressive? = null,
    ) : PlayableMedia

    /**
     * 渐进流（MP4 / M4S 等）。
     *
     * [audioUrl] 为空时仅播放视频轨；[headers] 供 Referer、User-Agent 等自定义请求头，
     * 随视频与音频请求发送。
     */
    data class Progressive(
        val videoUrl: String,
        val audioUrl: String?,
        val headers: Map<String, String> = emptyMap(),
    ) : PlayableMedia

    /**
     * 外源番剧的 m3u8/HLS 流。
     *
     * [headers] 供 Referer、User-Agent 等自定义请求头，随清单与分片请求发送；
     * 为空时沿用默认请求头。
     */
    data class Hls(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
    ) : PlayableMedia

    data class Unavailable(val error: AppError) : PlayableMedia

    /**
     * 离线下载内容：使用下载时落盘的本地清单（DASH）或原资源地址（渐进流），
     * 由离线缓存直接提供媒体数据，不依赖在线 playurl。
     */
    data class Offline(
        val downloadId: String,
        val uri: String,
        val mimeType: String,
    ) : PlayableMedia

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
