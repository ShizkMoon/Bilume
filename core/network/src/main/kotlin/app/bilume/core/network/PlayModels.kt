package app.bilume.core.network

/**
 * DASH `segment_base` / `SegmentBase` 信息，用于生成 MPD。
 */
data class SegmentBaseInfo(
    val initializationRange: String? = null,
    val indexRange: String? = null,
)

data class DashMediaTrack(
    val id: Int = 0,
    val baseUrl: String = "",
    val backupUrls: List<String> = emptyList(),
    val bandwidth: Long = 0L,
    val mimeType: String = "",
    val codecs: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val frameRate: String = "",
    val codecid: Int = 0,
    val segmentBase: SegmentBaseInfo = SegmentBaseInfo(),
)

data class DashInfo(
    val durationMs: Long = 0L,
    val video: List<DashMediaTrack> = emptyList(),
    val audio: List<DashMediaTrack> = emptyList(),
)

data class SupportFormat(
    val quality: Int = 0,
    val format: String = "",
    val newDescription: String = "",
    val displayDesc: String = "",
    val needLogin: Boolean = false,
    val needVip: Boolean = false,
    val canWatchQnReason: Int? = null,
)

data class DurlInfo(
    val url: String = "",
    val backupUrls: List<String> = emptyList(),
    val lengthMs: Long = 0L,
    val order: Int = 0,
)

/**
 * `/x/player/wbi/playurl` 的 DASH/渐进流结果。
 */
data class PlayUrl(
    val quality: Int = 0,
    val acceptQuality: List<Int> = emptyList(),
    val acceptDescription: List<String> = emptyList(),
    val acceptFormat: String = "",
    val timelengthMs: Long = 0L,
    val supportFormats: List<SupportFormat> = emptyList(),
    val dash: DashInfo? = null,
    val durl: List<DurlInfo> = emptyList(),
    val isPreview: Boolean? = null,
)

data class SubtitleTrack(
    val lan: String = "",
    val lanDoc: String = "",
    val subtitleUrl: String = "",
    val id: Long = 0L,
)

data class ViewPoint(
    val type: Int = 0,
    val fromSec: Long = 0L,
    val toSec: Long = 0L,
    val content: String = "",
    val imgUrl: String? = null,
    val logoUrl: String? = null,
)

/**
 * `/x/player/wbi/v2`：字幕列表与 `view_points` 章节（秒）。
 */
data class PlayerV2Info(
    val subtitles: List<SubtitleTrack> = emptyList(),
    val viewPoints: List<ViewPoint> = emptyList(),
)
