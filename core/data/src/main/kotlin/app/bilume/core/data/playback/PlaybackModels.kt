package app.bilume.core.data.playback

import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.network.DashInfo
import app.bilume.core.network.DashMediaTrack
import app.bilume.core.network.PlayUrl
import app.bilume.core.player.CdnCandidate
import app.bilume.core.player.CdnOrigin
import app.bilume.core.player.DashAudioTrack
import app.bilume.core.player.DashManifestBuilder
import app.bilume.core.player.DashManifestInput
import app.bilume.core.player.DashSegmentBase
import app.bilume.core.player.DashVideoTrack
import app.bilume.core.player.PlayableMedia
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 设备解码与显示能力；由 Android 层查询 MediaCodecList / Display 后注入，data 层不依赖 android.*。
 *
 * 可空的分辨率/帧率/HDR 字段为 null 表示未探测（保持旧版行为，不做画质档位裁剪）；
 * 实际设备注入时由 [DevicePlaybackCapabilities] 的有效上限填充。
 */
data class DecoderCapabilities(
    val avcHardware: Boolean = true,
    val hevcHardware: Boolean = false,
    val av1Hardware: Boolean = false,
    val vp9Hardware: Boolean = false,
    val avcDecodeSupported: Boolean = true,
    val hevcDecodeSupported: Boolean = false,
    val vp9DecodeSupported: Boolean = false,
    val av1DecodeSupported: Boolean = false,
    val maxVideoWidth: Int? = null,
    val maxVideoHeight: Int? = null,
    val maxVideoBitrate: Int? = null,
    val maxVideoFrameRate: Int? = null,
    val hdrSupported: Boolean? = null,
)

enum class VideoCodec(val codecid: Int, val mimeType: String) {
    Avc(7, "video/avc"),
    Hevc(12, "video/hevc"),
    Av1(13, "video/av01"),
    ;

    companion object {
        fun fromCodecid(codecid: Int): VideoCodec? = entries.firstOrNull { it.codecid == codecid }
    }
}

/**
 * 编码策略（docs/player-engine.md §5）：
 * - 自动：过滤设备不支持的编码，硬件都支持时按 HEVC → AVC → AV1 排序；
 * - 强制：仅保留对应编码且必须硬解可用，否则回退自动；
 * - 过滤后无可用轨时回退原始列表，避免完全不可播。
 */
object CodecPolicy {
    fun filterVideoTracks(
        tracks: List<DashVideoTrack>,
        preference: CodecPreference,
        capabilities: DecoderCapabilities,
    ): List<DashVideoTrack> {
        if (tracks.isEmpty()) return emptyList()
        val forced = when (preference) {
            CodecPreference.Auto -> null
            CodecPreference.Avc -> VideoCodec.Avc
            CodecPreference.Hevc -> VideoCodec.Hevc
            CodecPreference.Av1 -> VideoCodec.Av1
        }
        if (forced != null && isHardwareSupported(forced, capabilities)) {
            val forcedTracks = tracks.filter { it.codecid == forced.codecid }
            if (forcedTracks.isNotEmpty()) return forcedTracks
        }
        val auto = tracks.filter { codec ->
            val known = VideoCodec.fromCodecid(codec.codecid)
            known == null || isDecodeSupported(known, capabilities)
        }
        val supported = if (auto.isNotEmpty()) auto else tracks
        return supported.sortedWith(
            compareBy(
                { codec ->
                    val known = VideoCodec.fromCodecid(codec.codecid)
                    if (known != null && isHardwareSupported(known, capabilities)) 0 else 1
                },
                { autoPriority(it.codecid) },
                { -it.height },
                { -it.bandwidth },
            ),
        )
    }

    fun isHardwareSupported(codec: VideoCodec, capabilities: DecoderCapabilities): Boolean = when (codec) {
        VideoCodec.Avc -> capabilities.avcHardware
        VideoCodec.Hevc -> capabilities.hevcHardware
        VideoCodec.Av1 -> capabilities.av1Hardware
    }

    /**
     * 设备可解码即保留（硬解或软解），仅排除设备完全无法解码的编码；过滤为空仍回退原始列表。
     */
    fun isDecodeSupported(codec: VideoCodec, capabilities: DecoderCapabilities): Boolean = when (codec) {
        VideoCodec.Avc -> capabilities.avcHardware || capabilities.avcDecodeSupported
        VideoCodec.Hevc -> capabilities.hevcHardware || capabilities.hevcDecodeSupported
        VideoCodec.Av1 -> capabilities.av1Hardware || capabilities.av1DecodeSupported
    }

    private fun autoPriority(codecid: Int): Int = when (codecid) {
        VideoCodec.Hevc.codecid -> 0
        VideoCodec.Avc.codecid -> 1
        VideoCodec.Av1.codecid -> 2
        else -> 3
    }
}

/**
 * 画质请求策略：默认 ≤1080P；1080P+/4K 需要登录（未登录时降到 1080P）。
 * 接口实际返回的 `accept_quality` 才是可用性来源，不硬编码档位。
 */
object PlaybackQualityPolicy {
    const val DEFAULT_QN: Int = 80
    const val LOGIN_REQUIRED_QN_THRESHOLD: Int = 80
    const val QN_1080P: Int = 80
    const val QN_1080P60: Int = 116
    const val QN_4K: Int = 120
    const val QN_HDR: Int = 125
    const val QN_DOLBY_VISION: Int = 126
    const val QN_8K: Int = 127

    fun requestedQn(
        requestQn: Int,
        defaultQuality: VideoQuality,
        isLoggedIn: Boolean?,
        capabilities: DecoderCapabilities = DecoderCapabilities(),
    ): Int {
        val base = if (requestQn > 0) {
            requestQn
        } else {
            when (defaultQuality) {
                VideoQuality.Auto -> DEFAULT_QN
                else -> defaultQuality.qn.takeIf { it > 0 } ?: DEFAULT_QN
            }
        }
        if (base > LOGIN_REQUIRED_QN_THRESHOLD && isLoggedIn == false) {
            return DEFAULT_QN
        }
        return capabilityLimitedQn(base, capabilities)
    }

    fun isLoginRequiredQn(qn: Int): Boolean = qn > LOGIN_REQUIRED_QN_THRESHOLD

    /**
     * 按设备解码器与显示求交后的有效能力裁剪高画质请求：
     * 仅 8K 能力允许 127，仅 4K 能力允许 120，HDR/Dolby 档位需要 HDR 能力，
     * 1080P60 需要 60fps 能力；能力未知（null）时不裁剪以兼容旧行为。
     */
    fun capabilityLimitedQn(qn: Int, capabilities: DecoderCapabilities): Int {
        if (qn <= DEFAULT_QN) return qn
        val width = capabilities.maxVideoWidth
        val height = capabilities.maxVideoHeight
        val frameRate = capabilities.maxVideoFrameRate
        val hdr = capabilities.hdrSupported
        if (width == null && height == null && frameRate == null && hdr == null) {
            return qn
        }
        val can4k = width != null && height != null && width >= 3_840 && height >= 2_160
        val can8k = width != null && height != null && width >= 7_680 && height >= 4_320
        val can60 = frameRate == null || frameRate >= 60
        val canHdr = hdr == true
        return when {
            qn >= QN_8K -> when {
                can8k -> qn
                can4k -> QN_4K
                else -> DEFAULT_QN
            }

            qn == QN_DOLBY_VISION || qn == QN_HDR -> when {
                canHdr && can4k -> qn
                can4k -> QN_4K
                else -> DEFAULT_QN
            }

            qn >= QN_4K -> if (can4k) qn else DEFAULT_QN
            qn == QN_1080P60 -> if (can60) qn else DEFAULT_QN
            else -> qn
        }
    }
}

sealed interface DownloadMediaSpec {
    val estimatedBytes: Long

    data class Dash(
        val manifestXml: String,
        val mimeType: String = PlayableMedia.DASH_MIME_TYPE,
        override val estimatedBytes: Long = 0L,
    ) : DownloadMediaSpec

    data class Progressive(
        val url: String,
        val backupUrls: List<String> = emptyList(),
        val mimeType: String = "video/mp4",
        override val estimatedBytes: Long = 0L,
    ) : DownloadMediaSpec
}

/** 清单构建结果：成功时携带媒体与已映射轨，失败时携带媒体错误。 */
sealed interface PlaybackMediaBuild {
    data class Ready(
        val media: PlayableMedia,
        val durationMs: Long,
        val videoTracks: List<DashVideoTrack>,
        val audioTracks: List<DashAudioTrack>,
    ) : PlaybackMediaBuild

    data class Failed(val error: AppError) : PlaybackMediaBuild
}

/**
 * playurl → [PlayableMedia] 纯函数工厂（DASH 清单生成 + Progressive 回退 + 可选清单落盘）。
 */
object PlaybackMediaFactory {
    fun build(
        playUrl: PlayUrl,
        codecPreference: CodecPreference = CodecPreference.Auto,
        capabilities: DecoderCapabilities = DecoderCapabilities(),
        manifestDirectory: File? = null,
    ): PlaybackMediaBuild {
        val dash = playUrl.dash
        val durationMs = dash?.durationMs?.takeIf { it > 0L }
            ?: playUrl.timelengthMs.takeIf { it > 0L }
            ?: 0L
        val mappedVideos = dash?.video.orEmpty().mapNotNull(::mapVideoTrack)
        val mappedAudios = dash?.audio.orEmpty().mapNotNull(::mapAudioTrack)
        val selectedVideos = CodecPolicy.filterVideoTracks(mappedVideos, codecPreference, capabilities)
        val fallback = buildProgressiveFallback(selectedVideos.ifEmpty { mappedVideos }, mappedAudios, playUrl)

        if (dash == null || mappedVideos.isEmpty()) {
            return fallbackOrFailure(fallback, durationMs, selectedVideos, mappedAudios)
        }
        val input = DashManifestInput(
            durationMs = durationMs,
            videoTracks = selectedVideos,
            audioTracks = mappedAudios,
        )
        val result = DashManifestBuilder.build(input, fallback)
        return when (result.status) {
            app.bilume.core.player.DashBuildStatus.Ready -> {
                val xml = result.manifestXml
                val cacheKey = result.cacheKey
                if (xml == null || cacheKey == null) {
                    fallbackOrFailure(result.fallback ?: fallback, durationMs, selectedVideos, mappedAudios)
                } else if (manifestDirectory != null && !writeManifestAtomic(manifestDirectory, cacheKey, xml)) {
                    fallbackOrFailure(result.fallback ?: fallback, durationMs, selectedVideos, mappedAudios)
                } else {
                    PlaybackMediaBuild.Ready(
                        media = PlayableMedia.Dash(
                            manifestXml = xml,
                            cacheKey = cacheKey,
                            mimeType = PlayableMedia.DASH_MIME_TYPE,
                            fallback = result.fallback,
                        ),
                        durationMs = durationMs,
                        videoTracks = selectedVideos,
                        audioTracks = mappedAudios,
                    )
                }
            }
            app.bilume.core.player.DashBuildStatus.Fallback -> {
                val progressive = result.fallback ?: fallback
                fallbackOrFailure(progressive, durationMs, selectedVideos, mappedAudios)
            }
            app.bilume.core.player.DashBuildStatus.Failed -> {
                fallbackOrFailure(result.fallback ?: fallback, durationMs, selectedVideos, mappedAudios)
            }
        }
    }

    /**
     * 为离线下载生成可持久化的媒体描述：优先单视频轨 + 单音频轨的 DASH 本地清单，
     * 无法构建清单时退回渐进流首个 HTTPS 地址。
     */
    fun buildDownload(
        playUrl: PlayUrl,
        codecPreference: CodecPreference = CodecPreference.Auto,
        capabilities: DecoderCapabilities = DecoderCapabilities(),
    ): DownloadMediaSpec? {
        val dash = playUrl.dash
        val durationMs = dash?.durationMs?.takeIf { it > 0L }
            ?: playUrl.timelengthMs.takeIf { it > 0L }
            ?: 0L
        val mappedVideos = dash?.video.orEmpty().mapNotNull(::mapVideoTrack)
        val mappedAudios = dash?.audio.orEmpty().mapNotNull(::mapAudioTrack)
        val selectedVideo = CodecPolicy.filterVideoTracks(mappedVideos, codecPreference, capabilities)
            .firstOrNull()
            ?: mappedVideos.firstOrNull()
        val selectedAudio = mappedAudios.firstOrNull()
        if (dash != null && selectedVideo != null && durationMs > 0L) {
            val videoBitrate = selectedVideo.bandwidth
            val audioBitrate = selectedAudio?.bandwidth ?: 0L
            val estimated = ((videoBitrate + audioBitrate) * durationMs / 8000L).coerceAtLeast(0L)
            // 离线清单只保留单一 BaseURL：下载与离线播放必须命中同一个缓存键，不能切换备用节点。
            val input = DashManifestInput(
                durationMs = durationMs,
                videoTracks = listOf(selectedVideo.copy(backupUrls = emptyList())),
                audioTracks = listOfNotNull(selectedAudio?.copy(backupUrls = emptyList())),
            )
            val result = DashManifestBuilder.build(input, fallback = null)
            if (result.status == app.bilume.core.player.DashBuildStatus.Ready) {
                val xml = result.manifestXml
                if (xml != null) return DownloadMediaSpec.Dash(manifestXml = xml, estimatedBytes = estimated)
            }
        }
        val durl = playUrl.durl.firstOrNull { it.url.startsWith("https://", ignoreCase = true) }
        if (durl != null) {
            return DownloadMediaSpec.Progressive(
                url = durl.url,
                backupUrls = durl.backupUrls.filter { it.startsWith("https://", ignoreCase = true) },
            )
        }
        return null
    }

    fun writeManifestAtomic(directory: File, cacheKey: String, xml: String): Boolean {
        return try {
            if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) return false
            val target = File(directory, "$cacheKey.mpd")
            val temp = File(directory, "$cacheKey.mpd.tmp")
            temp.writeText(xml, Charsets.UTF_8)
            try {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun fallbackOrFailure(
        fallback: PlayableMedia.Progressive?,
        durationMs: Long,
        videos: List<DashVideoTrack>,
        audios: List<DashAudioTrack>,
    ): PlaybackMediaBuild = if (fallback != null) {
        PlaybackMediaBuild.Ready(
            media = fallback,
            durationMs = durationMs,
            videoTracks = videos,
            audioTracks = audios,
        )
    } else {
        PlaybackMediaBuild.Failed(
            AppError.Media(code = 0, kind = MediaErrorKind.UnsupportedFormat),
        )
    }

    private fun buildProgressiveFallback(
        videos: List<DashVideoTrack>,
        audios: List<DashAudioTrack>,
        playUrl: PlayUrl,
    ): PlayableMedia.Progressive? {
        val videoUrl = playUrl.durl.asSequence()
            .flatMap { sequenceOf(it.url) + it.backupUrls.asSequence() }
            .firstOrNull(::isHttpsUrl)
            ?: videos.asSequence()
                .flatMap { sequenceOf(it.baseUrl) + it.backupUrls.asSequence() }
                .firstOrNull(::isHttpsUrl)
            ?: return null
        val audioUrl = audios.asSequence()
            .flatMap { sequenceOf(it.baseUrl) + it.backupUrls.asSequence() }
            .firstOrNull(::isHttpsUrl)
        return PlayableMedia.Progressive(videoUrl = videoUrl, audioUrl = audioUrl)
    }

    private fun mapVideoTrack(track: DashMediaTrack): DashVideoTrack? {
        if (track.baseUrl.isBlank()) return null
        val segmentBase = track.segmentBase.let {
            if (it.initializationRange.isNullOrBlank() && it.indexRange.isNullOrBlank()) {
                null
            } else {
                DashSegmentBase(initialization = it.initializationRange, indexRange = it.indexRange)
            }
        }
        return DashVideoTrack(
            id = track.id,
            baseUrl = track.baseUrl,
            backupUrls = track.backupUrls,
            bandwidth = track.bandwidth,
            mimeType = track.mimeType.ifBlank { "video/mp4" },
            codecs = track.codecs.takeIf { it.isNotBlank() },
            codecid = track.codecid,
            width = track.width,
            height = track.height,
            frameRate = track.frameRate.toDoubleOrNull(),
            segmentBase = segmentBase,
        )
    }

    private fun mapAudioTrack(track: DashMediaTrack): DashAudioTrack? {
        if (track.baseUrl.isBlank()) return null
        val segmentBase = track.segmentBase.let {
            if (it.initializationRange.isNullOrBlank() && it.indexRange.isNullOrBlank()) {
                null
            } else {
                DashSegmentBase(initialization = it.initializationRange, indexRange = it.indexRange)
            }
        }
        return DashAudioTrack(
            id = track.id,
            baseUrl = track.baseUrl,
            backupUrls = track.backupUrls,
            bandwidth = track.bandwidth,
            mimeType = track.mimeType.ifBlank { "audio/mp4" },
            codecs = track.codecs.takeIf { it.isNotBlank() },
            samplingRate = null,
            lang = null,
            segmentBase = segmentBase,
        )
    }

    fun isHttpsUrl(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        return hostOf(url) != null
    }

    private fun hostOf(url: String): String? = try {
        URI(url).host?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

/**
 * 从 playurl 的 `baseUrl` / `backupUrl` 构造 CDN 候选（docs/player-engine.md §11.1）。
 *
 * 只收 https、按 URL 去重、保留 API 原始顺序；不修改 host/path/query/签名。
 */
object CdnCandidates {
    fun fromPlayUrl(playUrl: PlayUrl): List<CdnCandidate> {
        val sources = ArrayList<Pair<String, CdnOrigin>>()
        val dash = playUrl.dash
        if (dash != null) {
            for (track in dash.video) addTrack(track, sources)
            for (track in dash.audio) addTrack(track, sources)
        }
        if (sources.isEmpty()) {
            for (durl in playUrl.durl) {
                sources.add(durl.url to CdnOrigin.Primary)
                durl.backupUrls.forEach { sources.add(it to CdnOrigin.Backup) }
            }
        }
        return normalize(sources)
    }

    fun fromDash(dash: DashInfo?): List<CdnCandidate> {
        if (dash == null) return emptyList()
        val sources = ArrayList<Pair<String, CdnOrigin>>()
        for (track in dash.video) addTrack(track, sources)
        for (track in dash.audio) addTrack(track, sources)
        return normalize(sources)
    }

    private fun addTrack(track: DashMediaTrack, out: MutableList<Pair<String, CdnOrigin>>) {
        out.add(track.baseUrl to CdnOrigin.Primary)
        track.backupUrls.forEach { out.add(it to CdnOrigin.Backup) }
    }

    private fun normalize(sources: List<Pair<String, CdnOrigin>>): List<CdnCandidate> {
        val seen = HashSet<String>()
        val result = ArrayList<CdnCandidate>(sources.size)
        var order = 0
        for ((rawUrl, origin) in sources) {
            val url = rawUrl.trim()
            if (!PlaybackMediaFactory.isHttpsUrl(url)) continue
            if (!seen.add(url)) continue
            val host = try {
                URI(url).host.orEmpty()
            } catch (_: Exception) {
                continue
            }
            result.add(CdnCandidate(url = url, host = host, origin = origin, order = order))
            order++
        }
        return result
    }
}
