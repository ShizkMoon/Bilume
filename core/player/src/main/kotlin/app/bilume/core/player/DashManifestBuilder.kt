package app.bilume.core.player

import java.security.MessageDigest

/**
 * B 站 playurl `dash.video[]` 轨道（docs/player-engine.md §4.2）。
 */
data class DashVideoTrack(
    val id: Int,
    val baseUrl: String,
    val backupUrls: List<String> = emptyList(),
    val bandwidth: Long,
    val mimeType: String = "video/mp4",
    val codecs: String? = null,
    val codecid: Int,
    val width: Int,
    val height: Int,
    val frameRate: Double? = null,
    val segmentBase: DashSegmentBase? = null,
)

/**
 * B 站 playurl `dash.audio[]` 轨道。
 */
data class DashAudioTrack(
    val id: Int,
    val baseUrl: String,
    val backupUrls: List<String> = emptyList(),
    val bandwidth: Long,
    val mimeType: String = "audio/mp4",
    val codecs: String? = null,
    val samplingRate: Int? = null,
    val lang: String? = null,
    val segmentBase: DashSegmentBase? = null,
)

/**
 * DashManifestBuilder 输入：时长与待写入清单的音视频轨。
 */
data class DashManifestInput(
    val durationMs: Long,
    val videoTracks: List<DashVideoTrack>,
    val audioTracks: List<DashAudioTrack> = emptyList(),
)

enum class DashBuildStatus {
    /** 清单可直接交给 DashMediaSource。 */
    Ready,

    /** 不生成清单，调用方应使用 [DashBuildResult.fallback] 走渐进回退。 */
    Fallback,

    /** 既不能直用也没有可用的渐进回退。 */
    Failed,
}

enum class DashFallbackReason {
    InvalidDuration,
    NoPlayableVideoTrack,
    MissingSegmentBase,
}

/**
 * 构建结果：调用方用 [isDirectlyUsable] 判断能否直接播放，用 [shouldFallback] 判断是否回退渐进流。
 */
data class DashBuildResult(
    val status: DashBuildStatus,
    val manifestXml: String? = null,
    val cacheKey: String? = null,
    val fallback: PlayableMedia.Progressive? = null,
    val reason: DashFallbackReason? = null,
) {
    val isDirectlyUsable: Boolean
        get() = status == DashBuildStatus.Ready && manifestXml != null

    val shouldFallback: Boolean
        get() = status == DashBuildStatus.Fallback
}

/**
 * 纯 Kotlin DASH MPD 生成器（docs/player-engine.md §4.2）。
 *
 * 规则：
 * - 只接受 https URL，过滤空值，按 `baseUrl`、`backupUrl[]` 顺序写入多个 `BaseURL`，URL 原样保留并做 XML 转义；
 * - 视频 `id = v-{qn}-{codecid}`，音频 `id = a-{id}`；缺 codecs 时按 codecid 推断，无法推断则跳过该轨；
 * - 任一将被写入的轨缺少完整的 `segment_base.initialization/indexRange` 时整次播放回退渐进流；
 * - 时长来自 `dash.duration`，必须大于 0。
 */
object DashManifestBuilder {
    private const val MPD_NAMESPACE = "urn:mpeg:dash:schema:mpd:2011"
    private const val MPD_PROFILES = "urn:mpeg:dash:profile:isoff-on-demand:2011"
    private const val MIN_BUFFER_TIME = "PT1.5S"
    private val INDENT = "  "

    private val VIDEO_CODEC_BY_CODECID: Map<Int, String> = mapOf(
        7 to "avc1.640028",
        12 to "hev1.1.6.L120.90",
        13 to "av01.0.08M.08",
    )

    /**
     * 生成 MPD XML，或在不可直用时返回回退结果。
     *
     * [fallback] 默认取输入轨中首个 https 音视频 URL 组成的渐进流；调用方也可传入自己的回退。
     */
    fun build(
        input: DashManifestInput,
        fallback: PlayableMedia.Progressive? = progressiveFallback(input),
    ): DashBuildResult {
        if (input.durationMs <= 0L) {
            return fallbackOrFailure(fallback, DashFallbackReason.InvalidDuration)
        }

        val videos = input.videoTracks.mapNotNull { it.toPrepared() }
        if (videos.isEmpty()) {
            return fallbackOrFailure(fallback, DashFallbackReason.NoPlayableVideoTrack)
        }
        val audios = input.audioTracks.mapNotNull { it.toPrepared() }

        val allTracks = videos + audios
        if (allTracks.any { !it.segmentBase.isComplete }) {
            return fallbackOrFailure(fallback, DashFallbackReason.MissingSegmentBase)
        }

        val xml = buildXml(input.durationMs, videos, audios)
        return DashBuildResult(
            status = DashBuildStatus.Ready,
            manifestXml = xml,
            cacheKey = cacheKeyFor(xml),
            fallback = fallback,
        )
    }

    /** `cacheKey = sha256(xml).take(24)`（docs/player-engine.md §4.2）。 */
    fun cacheKeyFor(manifestXml: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(manifestXml.toByteArray(Charsets.UTF_8))
        return digest.toHex().take(24)
    }

    /** 从输入轨取首个 https 视频 URL 与首个 https 音频 URL 组成渐进回退。 */
    fun progressiveFallback(input: DashManifestInput): PlayableMedia.Progressive? {
        val videoUrl = input.videoTracks
            .asSequence()
            .mapNotNull { candidateUrls(it.baseUrl, it.backupUrls).firstOrNull() }
            .firstOrNull()
            ?: return null
        val audioUrl = input.audioTracks
            .asSequence()
            .mapNotNull { candidateUrls(it.baseUrl, it.backupUrls).firstOrNull() }
            .firstOrNull()
        return PlayableMedia.Progressive(videoUrl, audioUrl)
    }

    private fun fallbackOrFailure(
        fallback: PlayableMedia.Progressive?,
        reason: DashFallbackReason,
    ): DashBuildResult = if (fallback != null) {
        DashBuildResult(
            status = DashBuildStatus.Fallback,
            fallback = fallback,
            reason = reason,
        )
    } else {
        DashBuildResult(
            status = DashBuildStatus.Failed,
            reason = reason,
        )
    }

    private fun buildXml(
        durationMs: Long,
        videos: List<PreparedTrack>,
        audios: List<PreparedTrack>,
    ): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<MPD xmlns=\"").append(MPD_NAMESPACE).append("\"")
        append(" type=\"static\"")
        append(" mediaPresentationDuration=\"").append(formatDuration(durationMs)).append("\"")
        append(" minBufferTime=\"").append(MIN_BUFFER_TIME).append("\"")
        append(" profiles=\"").append(MPD_PROFILES).append("\">\n")
        append(INDENT).append("<Period>\n")
        appendAdaptationSet(videos, contentType = "video", videos.first().mimeType, lang = null, depth = 2)
        if (audios.isNotEmpty()) {
            appendAdaptationSet(
                tracks = audios,
                contentType = "audio",
                mimeType = audios.first().mimeType,
                lang = audios.first().lang?.takeIf { it.isNotBlank() } ?: "und",
                depth = 2,
            )
        }
        append(INDENT).append("</Period>\n")
        append("</MPD>\n")
    }

    private fun StringBuilder.appendAdaptationSet(
        tracks: List<PreparedTrack>,
        contentType: String,
        mimeType: String,
        lang: String?,
        depth: Int,
    ) {
        val base = INDENT.repeat(depth)
        append(base).append("<AdaptationSet mimeType=\"").append(escapeXml(mimeType)).append("\"")
        append(" contentType=\"").append(contentType).append("\"")
        if (lang != null) append(" lang=\"").append(escapeXml(lang)).append("\"")
        append(" segmentAlignment=\"true\" startWithSAP=\"1\">\n")
        for (track in tracks) {
            appendRepresentation(track, depth + 1)
        }
        append(base).append("</AdaptationSet>\n")
    }

    private fun StringBuilder.appendRepresentation(track: PreparedTrack, depth: Int) {
        val base = INDENT.repeat(depth)
        val inner = INDENT.repeat(depth + 1)
        val innerInner = INDENT.repeat(depth + 2)
        append(base).append("<Representation id=\"").append(escapeXml(track.id)).append("\"")
        append(" bandwidth=\"").append(track.bandwidth).append("\"")
        append(" codecs=\"").append(escapeXml(track.codecs)).append("\"")
        if (track.width != null && track.height != null) {
            append(" width=\"").append(track.width).append("\"")
            append(" height=\"").append(track.height).append("\"")
        }
        if (track.frameRate != null) {
            append(" frameRate=\"").append(formatFrameRate(track.frameRate)).append("\"")
        }
        if (track.samplingRate != null) {
            append(" audioSamplingRate=\"").append(track.samplingRate).append("\"")
        }
        append(">\n")
        for (url in track.urls) {
            append(inner).append("<BaseURL>").append(escapeXml(url)).append("</BaseURL>\n")
        }
        val segmentBase = track.segmentBase
        append(inner).append("<SegmentBase indexRange=\"").append(escapeXml(segmentBase.indexRange!!)).append("\">\n")
        append(innerInner).append("<Initialization range=\"").append(escapeXml(segmentBase.initialization!!)).append("\"/>\n")
        append(inner).append("</SegmentBase>\n")
        append(base).append("</Representation>\n")
    }

    private fun DashVideoTrack.toPrepared(): PreparedTrack? {
        val urls = candidateUrls(baseUrl, backupUrls)
        if (urls.isEmpty()) return null
        if (bandwidth <= 0L) return null
        val resolvedCodecs = codecs?.takeIf { it.isNotBlank() }
            ?: VIDEO_CODEC_BY_CODECID[codecid]
            ?: return null
        return PreparedTrack(
            id = "v-$id-$codecid",
            urls = urls,
            bandwidth = bandwidth,
            codecs = resolvedCodecs,
            mimeType = mimeType.takeIf { it.isNotBlank() } ?: "video/mp4",
            width = width.takeIf { it > 0 },
            height = height.takeIf { it > 0 },
            frameRate = frameRate?.takeIf { it > 0.0 },
            samplingRate = null,
            lang = null,
            segmentBase = segmentBase ?: DashSegmentBase(),
        )
    }

    private fun DashAudioTrack.toPrepared(): PreparedTrack? {
        val urls = candidateUrls(baseUrl, backupUrls)
        if (urls.isEmpty()) return null
        if (bandwidth <= 0L) return null
        val resolvedCodecs = codecs?.takeIf { it.isNotBlank() } ?: return null
        return PreparedTrack(
            id = "a-$id",
            urls = urls,
            bandwidth = bandwidth,
            codecs = resolvedCodecs,
            mimeType = mimeType.takeIf { it.isNotBlank() } ?: "audio/mp4",
            width = null,
            height = null,
            frameRate = null,
            samplingRate = samplingRate?.takeIf { it > 0 },
            lang = lang,
            segmentBase = segmentBase ?: DashSegmentBase(),
        )
    }

    private fun candidateUrls(baseUrl: String, backupUrls: List<String>): List<String> =
        (listOf(baseUrl) + backupUrls)
            .filter { it.isNotBlank() && it.startsWith("https://", ignoreCase = true) }
            .distinct()

    private fun formatDuration(durationMs: Long): String {
        val seconds = durationMs / 1000L
        val millis = durationMs % 1000L
        if (millis == 0L) return "PT${seconds}S"
        val fraction = millis.toString().padStart(3, '0').trimEnd('0')
        return "PT$seconds.${fraction}S"
    }

    private fun formatFrameRate(frameRate: Double): String {
        val rounded = Math.round(frameRate * 1000.0) / 1000.0
        return if (rounded == Math.floor(rounded)) {
            rounded.toLong().toString()
        } else {
            rounded.toString()
        }
    }

    private fun escapeXml(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    private fun ByteArray.toHex(): String = joinToString(separator = "") { byte ->
        (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
    }

    private class PreparedTrack(
        val id: String,
        val urls: List<String>,
        val bandwidth: Long,
        val codecs: String,
        val mimeType: String,
        val width: Int?,
        val height: Int?,
        val frameRate: Double?,
        val samplingRate: Int?,
        val lang: String?,
        val segmentBase: DashSegmentBase,
    )
}
