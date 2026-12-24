@file:Suppress("UnstableApiUsage", "DEPRECATION")

package app.bilume.core.player.media3

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import android.view.Display
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * 单个视频解码器 MIME 的探测结果，供纯解析器与测试使用。
 */
data class VideoDecoderCapability(
    val mimeType: String,
    val decodeSupported: Boolean,
    val hardwareAccelerated: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxFrameRate: Int,
    val maxBitrate: Int,
    val hdrSupported: Boolean,
)

/**
 * 当前显示器的有效分辨率、刷新率与 HDR 能力。
 */
data class DisplayPlaybackCapabilities(
    val width: Int,
    val height: Int,
    val refreshRateHz: Float,
    val hdrSupported: Boolean,
)

/**
 * 解码器与显示能力求交后的轨道选择上限。
 *
 * 默认值保持旧版 1080p 行为；[Media3PlayerFactory] 在创建轨道选择器时注入设备实际解析结果。
 * 音频上限、首选中文音轨与禁用文本轨语义保持不变。
 */
data class TrackSelectionCapabilities(
    val maxVideoWidth: Int = 1_920,
    val maxVideoHeight: Int = 1_080,
    val maxVideoBitrate: Int = 4_000_000,
    val maxVideoFrameRate: Int = 60,
    val maxAudioChannelCount: Int = 2,
    val maxAudioBitrate: Int = 192_000,
    val preferredAudioLanguage: String? = "zh",
    val disableTextTracks: Boolean = true,
    val avcHardware: Boolean = true,
    val hevcHardware: Boolean = false,
    val vp9Hardware: Boolean = false,
    val av1Hardware: Boolean = false,
    val avcDecodeSupported: Boolean = true,
    val hevcDecodeSupported: Boolean = false,
    val vp9DecodeSupported: Boolean = false,
    val av1DecodeSupported: Boolean = false,
    val hdrSupported: Boolean = false,
) {
    init {
        require(maxVideoWidth > 0) { "maxVideoWidth must be positive" }
        require(maxVideoHeight > 0) { "maxVideoHeight must be positive" }
        require(maxVideoBitrate > 0) { "maxVideoBitrate must be positive" }
        require(maxVideoFrameRate > 0) { "maxVideoFrameRate must be positive" }
        require(maxAudioChannelCount > 0) { "maxAudioChannelCount must be positive" }
        require(maxAudioBitrate > 0) { "maxAudioBitrate must be positive" }
    }

    companion object {
        const val SAFE_MAX_VIDEO_WIDTH: Int = 7_680
        const val SAFE_MAX_VIDEO_HEIGHT: Int = 4_320
        const val SAFE_MAX_VIDEO_BITRATE: Int = 120_000_000
        const val SAFE_MAX_VIDEO_FRAME_RATE: Int = 120
        const val DEFAULT_MAX_AUDIO_CHANNELS: Int = 2
        const val DEFAULT_MAX_AUDIO_BITRATE: Int = 192_000
        const val DEFAULT_PREFERRED_AUDIO_LANGUAGE: String = "zh"

        /** 旧版 1080p 行为：探测不可用或无解码器时的安全下限。 */
        val LEGACY_1080P: TrackSelectionCapabilities = TrackSelectionCapabilities()

        /** 4K 60fps HDR 设备（测试与外部注入可直接使用）。 */
        val DEVICE_4K_HDR: TrackSelectionCapabilities = TrackSelectionCapabilities(
            maxVideoWidth = 3_840,
            maxVideoHeight = 2_160,
            maxVideoBitrate = SAFE_MAX_VIDEO_BITRATE,
            maxVideoFrameRate = 60,
            hdrSupported = true,
            hevcHardware = true,
            vp9Hardware = true,
            av1Hardware = true,
            hevcDecodeSupported = true,
            vp9DecodeSupported = true,
            av1DecodeSupported = true,
        )

        /** 8K 120fps HDR 设备（测试与外部注入可直接使用）。 */
        val DEVICE_8K_HDR: TrackSelectionCapabilities = TrackSelectionCapabilities(
            maxVideoWidth = SAFE_MAX_VIDEO_WIDTH,
            maxVideoHeight = SAFE_MAX_VIDEO_HEIGHT,
            maxVideoBitrate = SAFE_MAX_VIDEO_BITRATE,
            maxVideoFrameRate = SAFE_MAX_VIDEO_FRAME_RATE,
            hdrSupported = true,
            hevcHardware = true,
            vp9Hardware = true,
            av1Hardware = true,
            hevcDecodeSupported = true,
            vp9DecodeSupported = true,
            av1DecodeSupported = true,
        )
    }
}

/**
 * 将调用方的显式配置与设备有效能力求交；音频上限与中文/文本轨语义沿用配置。
 */
internal fun Media3TrackSelectionConfig.limitedBy(
    capabilities: TrackSelectionCapabilities,
): Media3TrackSelectionConfig = copy(
    maxVideoWidth = minOf(maxVideoWidth, capabilities.maxVideoWidth),
    maxVideoHeight = minOf(maxVideoHeight, capabilities.maxVideoHeight),
    maxVideoBitrate = minOf(maxVideoBitrate, capabilities.maxVideoBitrate),
    maxVideoFrameRate = minOf(maxVideoFrameRate, capabilities.maxVideoFrameRate),
    maxAudioChannelCount = minOf(maxAudioChannelCount, capabilities.maxAudioChannelCount),
    maxAudioBitrate = minOf(maxAudioBitrate, capabilities.maxAudioBitrate),
)

/**
 * 纯能力解析：把解码器探测与显示能力求交，得到 Media3 轨道选择上限。
 *
 * 规则：
 * - 至少有一个可解码条目时取各编码最大宽高、帧率、码率的并集，再与显示器有效分辨率、
 *   刷新率求交；最终封顶在 8K / 120fps / 120 Mbps 安全值。
 * - 显示 1920x1080 时不会强选 4K/8K；解码器上限更低时按解码器封顶。
 * - 没有可用解码器时退回 [TrackSelectionCapabilities.LEGACY_1080P]。
 * - HDR 仅在显示器支持 HDR 且至少一个可解码器支持 HDR Profile 时开放。
 */
object TrackSelectionCapabilitiesResolver {
    private val VIDEO_MIME_TYPES = setOf(
        MediaFormat.MIMETYPE_VIDEO_AVC,
        MediaFormat.MIMETYPE_VIDEO_HEVC,
        MediaFormat.MIMETYPE_VIDEO_VP9,
        MediaFormat.MIMETYPE_VIDEO_AV1,
    )

    fun resolve(
        decoders: List<VideoDecoderCapability>,
        display: DisplayPlaybackCapabilities?,
    ): TrackSelectionCapabilities {
        val usable = decoders.filter { decoder ->
            decoder.decodeSupported &&
                decoder.mimeType in VIDEO_MIME_TYPES &&
                decoder.maxWidth > 0 &&
                decoder.maxHeight > 0
        }
        val hardwareFlags = DecoderFlags(
            avcHardware = decoders.any { it.isAvc() && it.decodeSupported && it.hardwareAccelerated },
            hevcHardware = decoders.any { it.isHevc() && it.decodeSupported && it.hardwareAccelerated },
            vp9Hardware = decoders.any { it.isVp9() && it.decodeSupported && it.hardwareAccelerated },
            av1Hardware = decoders.any { it.isAv1() && it.decodeSupported && it.hardwareAccelerated },
            avcDecodeSupported = decoders.any { it.isAvc() && it.decodeSupported },
            hevcDecodeSupported = decoders.any { it.isHevc() && it.decodeSupported },
            vp9DecodeSupported = decoders.any { it.isVp9() && it.decodeSupported },
            av1DecodeSupported = decoders.any { it.isAv1() && it.decodeSupported },
        )
        if (usable.isEmpty()) {
            return TrackSelectionCapabilities.LEGACY_1080P.copy(
                avcHardware = hardwareFlags.avcHardware || TrackSelectionCapabilities.LEGACY_1080P.avcHardware,
                hevcHardware = hardwareFlags.hevcHardware,
                vp9Hardware = hardwareFlags.vp9Hardware,
                av1Hardware = hardwareFlags.av1Hardware,
                avcDecodeSupported = hardwareFlags.avcDecodeSupported ||
                    TrackSelectionCapabilities.LEGACY_1080P.avcDecodeSupported,
                hevcDecodeSupported = hardwareFlags.hevcDecodeSupported,
                vp9DecodeSupported = hardwareFlags.vp9DecodeSupported,
                av1DecodeSupported = hardwareFlags.av1DecodeSupported,
            )
        }

        val decoderWidth = usable.maxOf { it.maxWidth }
        val decoderHeight = usable.maxOf { it.maxHeight }
        val decoderFrameRate = usable.maxOf { it.maxFrameRate }.takeIf { it > 0 }
            ?: TrackSelectionCapabilities.LEGACY_1080P.maxVideoFrameRate
        val decoderBitrate = usable.maxOf { it.maxBitrate }.takeIf { it > 0 }
            ?: TrackSelectionCapabilities.SAFE_MAX_VIDEO_BITRATE

        val displayWidth = display?.let { maxOf(it.width, it.height) }?.takeIf { it > 0 }
        val displayHeight = display?.let { minOf(it.width, it.height) }?.takeIf { it > 0 }
        val displayRefresh = display?.refreshRateHz?.takeIf { it.isFinite() && it > 0f }
            ?.let { kotlin.math.round(it).toInt().coerceAtLeast(1) }

        val width = minOf(
            decoderWidth,
            displayWidth ?: TrackSelectionCapabilities.SAFE_MAX_VIDEO_WIDTH,
            TrackSelectionCapabilities.SAFE_MAX_VIDEO_WIDTH,
        ).coerceAtLeast(1)
        val height = minOf(
            decoderHeight,
            displayHeight ?: TrackSelectionCapabilities.SAFE_MAX_VIDEO_HEIGHT,
            TrackSelectionCapabilities.SAFE_MAX_VIDEO_HEIGHT,
        ).coerceAtLeast(1)
        val frameRate = minOf(
            decoderFrameRate,
            displayRefresh ?: TrackSelectionCapabilities.SAFE_MAX_VIDEO_FRAME_RATE,
            TrackSelectionCapabilities.SAFE_MAX_VIDEO_FRAME_RATE,
        ).coerceAtLeast(1)
        val bitrate = minOf(
            decoderBitrate,
            TrackSelectionCapabilities.SAFE_MAX_VIDEO_BITRATE,
        ).coerceAtLeast(1)
        val decoderHdr = usable.any { it.hdrSupported }

        return TrackSelectionCapabilities(
            maxVideoWidth = width,
            maxVideoHeight = height,
            maxVideoBitrate = bitrate,
            maxVideoFrameRate = frameRate,
            maxAudioChannelCount = TrackSelectionCapabilities.DEFAULT_MAX_AUDIO_CHANNELS,
            maxAudioBitrate = TrackSelectionCapabilities.DEFAULT_MAX_AUDIO_BITRATE,
            preferredAudioLanguage = TrackSelectionCapabilities.DEFAULT_PREFERRED_AUDIO_LANGUAGE,
            disableTextTracks = true,
            avcHardware = hardwareFlags.avcHardware,
            hevcHardware = hardwareFlags.hevcHardware,
            vp9Hardware = hardwareFlags.vp9Hardware,
            av1Hardware = hardwareFlags.av1Hardware,
            avcDecodeSupported = hardwareFlags.avcDecodeSupported,
            hevcDecodeSupported = hardwareFlags.hevcDecodeSupported,
            vp9DecodeSupported = hardwareFlags.vp9DecodeSupported,
            av1DecodeSupported = hardwareFlags.av1DecodeSupported,
            hdrSupported = display?.hdrSupported == true && decoderHdr,
        )
    }

    private data class DecoderFlags(
        val avcHardware: Boolean,
        val hevcHardware: Boolean,
        val vp9Hardware: Boolean,
        val av1Hardware: Boolean,
        val avcDecodeSupported: Boolean,
        val hevcDecodeSupported: Boolean,
        val vp9DecodeSupported: Boolean,
        val av1DecodeSupported: Boolean,
    )

    private fun VideoDecoderCapability.isAvc(): Boolean = mimeType == MediaFormat.MIMETYPE_VIDEO_AVC
    private fun VideoDecoderCapability.isHevc(): Boolean = mimeType == MediaFormat.MIMETYPE_VIDEO_HEVC
    private fun VideoDecoderCapability.isVp9(): Boolean = mimeType == MediaFormat.MIMETYPE_VIDEO_VP9
    private fun VideoDecoderCapability.isAv1(): Boolean = mimeType == MediaFormat.MIMETYPE_VIDEO_AV1
}

/**
 * Android 设备能力查询入口：扫描 [MediaCodecList] 与当前默认显示器。
 *
 * 结果按进程缓存；查询失败时退回旧版 1080p 语义。API 29+ 使用
 * [MediaCodecInfo.isHardwareAccelerated]，API 26-28 按编解码器名称判定软件实现。
 */
object DevicePlaybackCapabilities {
    private val cached = AtomicReference<TrackSelectionCapabilities?>(null)

    fun resolve(context: Context): TrackSelectionCapabilities {
        cached.get()?.let { return it }
        synchronized(this) {
            cached.get()?.let { return it }
            val resolved = runCatching {
                TrackSelectionCapabilitiesResolver.resolve(
                    decoders = queryDecoders(),
                    display = queryDisplay(context.applicationContext),
                )
            }.getOrElse { exception ->
                Log.w(MEDIA3_LOG_TAG, "Playback capability query failed: ${exception.javaClass.simpleName}")
                TrackSelectionCapabilities.LEGACY_1080P
            }
            cached.set(resolved)
            return resolved
        }
    }

    internal fun resetCacheForTest() {
        cached.set(null)
    }

    internal fun queryDecoders(): List<VideoDecoderCapability> {
        val result = ArrayList<VideoDecoderCapability>()
        val codecInfoList = try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        } catch (exception: Exception) {
            Log.w(MEDIA3_LOG_TAG, "MediaCodecList unavailable: ${exception.javaClass.simpleName}")
            return result
        }
        for (info in codecInfoList) {
            if (info.isEncoder) continue
            val hardware = isHardwareAccelerated(info)
            val supportedTypes = try {
                info.supportedTypes
            } catch (_: Exception) {
                continue
            }
            for (mime in V_VIDEO_MIME_TYPES) {
                if (!supportedTypes.contains(mime)) continue
                try {
                    val capabilities = info.getCapabilitiesForType(mime)
                    val video = capabilities.videoCapabilities ?: continue
                    val maxWidth = video.supportedWidths.upper.coerceAtLeast(0)
                    val maxHeight = video.supportedHeights.upper.coerceAtLeast(0)
                    val maxFrameRate = runCatching { video.supportedFrameRates.upper.toInt() }
                        .getOrDefault(0)
                    val maxBitrate = video.bitrateRange.upper.coerceAtLeast(0)
                    result += VideoDecoderCapability(
                        mimeType = mime,
                        decodeSupported = true,
                        hardwareAccelerated = hardware,
                        maxWidth = maxWidth,
                        maxHeight = maxHeight,
                        maxFrameRate = maxFrameRate,
                        maxBitrate = maxBitrate,
                        hdrSupported = containsHdrProfile(mime, capabilities.profileLevels),
                    )
                } catch (exception: Exception) {
                    Log.w(
                        MEDIA3_LOG_TAG,
                        "Decoder capability query failed for ${info.name}: ${exception.javaClass.simpleName}",
                    )
                }
            }
        }
        return result
    }

    internal fun queryDisplay(context: Context): DisplayPlaybackCapabilities {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            ?: return DisplayPlaybackCapabilities(0, 0, 0f, false)
        val display = try {
            displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        } catch (exception: Exception) {
            Log.w(MEDIA3_LOG_TAG, "Display query failed: ${exception.javaClass.simpleName}")
            null
        } ?: return DisplayPlaybackCapabilities(0, 0, 0f, false)
        val mode = display.mode
        @Suppress("DEPRECATION")
        val width = mode?.physicalWidth?.takeIf { it > 0 } ?: display.width
        @Suppress("DEPRECATION")
        val height = mode?.physicalHeight?.takeIf { it > 0 } ?: display.height
        val refreshRate = mode?.refreshRate?.takeIf { it > 0f }
            ?: display.refreshRate.takeIf { it > 0f }
            ?: 0f
        val hdrSupported = try {
            display.hdrCapabilities?.supportedHdrTypes?.any { type ->
                type == Display.HdrCapabilities.HDR_TYPE_HDR10 ||
                    type == Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS ||
                    type == Display.HdrCapabilities.HDR_TYPE_HLG ||
                    type == Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION
            } == true
        } catch (_: Exception) {
            false
        }
        return DisplayPlaybackCapabilities(
            width = width,
            height = height,
            refreshRateHz = refreshRate,
            hdrSupported = hdrSupported,
        )
    }

    private fun isHardwareAccelerated(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated
        }
        val name = info.name.lowercase(Locale.US)
        return !name.startsWith("omx.google.") &&
            !name.startsWith("c2.android.") &&
            !name.startsWith("omx.soft") &&
            !name.contains(".software.") &&
            !name.contains(".sw.")
    }

    private fun containsHdrProfile(
        mime: String,
        profiles: Array<MediaCodecInfo.CodecProfileLevel>,
    ): Boolean = profiles.any { profileLevel ->
        when (mime) {
            MediaFormat.MIMETYPE_VIDEO_HEVC -> profileLevel.profile ==
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                profileLevel.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                profileLevel.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus

            MediaFormat.MIMETYPE_VIDEO_AV1 -> profileLevel.profile ==
                MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10 ||
                profileLevel.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10 ||
                profileLevel.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus

            MediaFormat.MIMETYPE_VIDEO_VP9 -> profileLevel.profile ==
                MediaCodecInfo.CodecProfileLevel.VP9Profile2 ||
                profileLevel.profile == MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR ||
                profileLevel.profile == MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR10Plus

            else -> false
        }
    }

    private val V_VIDEO_MIME_TYPES = arrayOf(
        MediaFormat.MIMETYPE_VIDEO_AVC,
        MediaFormat.MIMETYPE_VIDEO_HEVC,
        MediaFormat.MIMETYPE_VIDEO_VP9,
        MediaFormat.MIMETYPE_VIDEO_AV1,
    )
}
