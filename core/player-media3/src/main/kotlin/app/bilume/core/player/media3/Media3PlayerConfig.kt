@file:Suppress("UnstableApiUsage")

package app.bilume.core.player.media3

import androidx.media3.common.C
import app.bilume.core.network.ProtocolConfig

/**
 * Media3 播放配置（docs/player-engine.md §4.3、§5、§8.6、§10）。
 *
 * 默认值面向 B 站 DASH 流：硬解优先并允许回退，禁用 FFmpeg 扩展。视频上限先按设备
 * 解码器与显示能力解析（4K/8K、120fps、HDR 可用时放开，否则保持 1080p 旧行为），
 * 音频限制双声道 / 192 kbps，缓存 256 MB LRU。
 * 调用方可在创建 [Media3PlayerEngine] 时覆盖任意字段。
 */
data class Media3PlayerConfig(
    val loadControl: Media3LoadControlConfig = Media3LoadControlConfig(),
    val trackSelection: Media3TrackSelectionConfig = Media3TrackSelectionConfig(),
    val audio: Media3AudioConfig = Media3AudioConfig(),
    val cacheMaxBytes: Long = DEFAULT_CACHE_MAX_BYTES,
    val userAgent: String = ProtocolConfig.DEFAULT_USER_AGENT,
    val referer: String = ProtocolConfig.DEFAULT_REFERER,
) {
    init {
        require(cacheMaxBytes > 0L) { "cacheMaxBytes must be positive" }
        require(userAgent.isNotBlank()) { "userAgent must not be blank" }
        require(referer.isNotBlank()) { "referer must not be blank" }
    }

    companion object {
        const val DEFAULT_CACHE_MAX_BYTES: Long = 256L * 1024L * 1024L
        const val DEFAULT_DIRECTORY_NAME: String = "media3"
        const val DEFAULT_MANIFEST_DIRECTORY_NAME: String = "manifests"
        const val POSITION_UPDATE_INTERVAL_MS: Long = 100L
    }
}

/**
 * 缓冲参数（docs/player-engine.md §4.3）：最短 15s、最长 45s、起播 1.5s、重缓冲 2.5s。
 *
 * 4K/8K 码率下 45s 缓冲可能占用数百 MiB，因此同时设置 96 MiB 目标字节上限，并优先满足
 * 时间阈值；堆内存吃紧时 Media3 会在目标字节处停止预缓冲。起播阈值保持 1.5s，避免高码率
 * 下为了填满 15s 而延迟首帧。
 */
data class Media3LoadControlConfig(
    val minBufferMs: Int = 15_000,
    val maxBufferMs: Int = 45_000,
    val bufferForPlaybackMs: Int = 1_500,
    val bufferForPlaybackAfterRebufferMs: Int = 2_500,
    val targetBufferBytes: Int = DEFAULT_TARGET_BUFFER_BYTES,
    val prioritizeTimeOverSizeThresholds: Boolean = true,
) {
    init {
        require(minBufferMs > 0) { "minBufferMs must be positive" }
        require(maxBufferMs >= minBufferMs) { "maxBufferMs must be >= minBufferMs" }
        require(bufferForPlaybackMs >= 0) { "bufferForPlaybackMs must not be negative" }
        require(bufferForPlaybackAfterRebufferMs >= 0) {
            "bufferForPlaybackAfterRebufferMs must not be negative"
        }
        require(targetBufferBytes > 0) { "targetBufferBytes must be positive" }
    }

    companion object {
        const val DEFAULT_TARGET_BUFFER_BYTES: Int = 96 * 1024 * 1024
    }
}

/**
 * 轨道选择上限（docs/player-engine.md §5）。
 *
 * 默认给出 8K/120fps/120Mbps 的配置上限，创建播放器时再与设备解码器及显示能力求交
 * （[TrackSelectionCapabilities]）；不支持 4K/8K 的设备自动落到 1080p 旧行为。
 * 不调用 `setMaxVideoSizeSd()`；字幕由 Bilume 自绘，因此默认禁用 Media3 文本轨道。
 */
data class Media3TrackSelectionConfig(
    val maxVideoWidth: Int = TrackSelectionCapabilities.SAFE_MAX_VIDEO_WIDTH,
    val maxVideoHeight: Int = TrackSelectionCapabilities.SAFE_MAX_VIDEO_HEIGHT,
    val maxVideoBitrate: Int = TrackSelectionCapabilities.SAFE_MAX_VIDEO_BITRATE,
    val maxVideoFrameRate: Int = TrackSelectionCapabilities.SAFE_MAX_VIDEO_FRAME_RATE,
    val maxAudioChannelCount: Int = 2,
    val maxAudioBitrate: Int = 192_000,
    val preferredAudioLanguage: String? = "zh",
    val disableTextTracks: Boolean = true,
) {
    init {
        require(maxVideoWidth > 0) { "maxVideoWidth must be positive" }
        require(maxVideoHeight > 0) { "maxVideoHeight must be positive" }
        require(maxVideoBitrate > 0) { "maxVideoBitrate must be positive" }
        require(maxVideoFrameRate > 0) { "maxVideoFrameRate must be positive" }
        require(maxAudioChannelCount > 0) { "maxAudioChannelCount must be positive" }
        require(maxAudioBitrate > 0) { "maxAudioBitrate must be positive" }
        require(preferredAudioLanguage == null || preferredAudioLanguage.isNotBlank()) {
            "preferredAudioLanguage must not be blank"
        }
    }
}

/**
 * 音频属性与音频焦点（docs/player-engine.md §8.6）。
 */
data class Media3AudioConfig(
    val usage: Int = C.USAGE_MEDIA,
    val contentType: Int = C.AUDIO_CONTENT_TYPE_MOVIE,
    val handleAudioFocus: Boolean = true,
    val handleAudioBecomingNoisy: Boolean = true,
    val enableDecoderFallback: Boolean = true,
)
