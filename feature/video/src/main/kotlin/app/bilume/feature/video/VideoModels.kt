package app.bilume.feature.video

import androidx.compose.runtime.Immutable
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.data.action.ActionState
import app.bilume.core.data.danmaku.PendingDanmaku
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.DanmakuPreferences
import app.bilume.core.datastore.DanmakuType
import app.bilume.core.datastore.SkipCategory
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.model.Comment
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoSummary
import app.bilume.core.player.PlayerState
import app.bilume.core.player.SubtitleTrack
import app.bilume.core.player.TimelineMark
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import kotlin.math.abs
import kotlin.math.roundToInt

/** 评论排序（feature 内部枚举，由 app 映射到 API 的 CommentSort）。 */
enum class VideoCommentSort { Hot, Latest }

/** Maps shared error copy onto the lane-1 state primitive, preserving the offline variant. */
fun UiMessage.toBilumeState(canRetry: Boolean = this.canRetry): BilumeState =
    if (nextAction == UiNextAction.CheckNetwork) {
        BilumeState.Offline(title = title, description = description, canRetry = canRetry)
    } else {
        BilumeState.Error(title = title, description = description, canRetry = canRetry)
    }

/** 续播位置策略：过短或接近结尾的进度不恢复（docs/technical-design.md §5.4、PRD LIB-01）。 */
@Immutable
data class ResumePolicy(
    val minStartMs: Long = 5_000L,
    val nearEndFraction: Float = 0.95f,
) {
    fun resumePosition(positionMs: Long?, durationMs: Long): Long {
        if (positionMs == null || positionMs <= minStartMs) return 0L
        if (durationMs > 0L && positionMs >= (durationMs * nearEndFraction).toLong()) return 0L
        return positionMs
    }
}

/**
 * 视频页双栏判定（docs/technical-design.md §5.6）：
 * Expanded/Large/XL 或（Medium 且窗口高度 < 480dp）。
 */
fun useTwoPaneMediaLayout(widthDp: Float, heightDp: Float): Boolean {
    val widthClass = BilumeWidthClass.fromWidthDp(widthDp)
    return when (widthClass) {
        BilumeWidthClass.Expanded, BilumeWidthClass.Large, BilumeWidthClass.XL -> true
        BilumeWidthClass.Medium -> heightDp < 480f
        BilumeWidthClass.Compact -> false
    }
}

/** 清晰度菜单项。 */
@Immutable
data class QualityOption(
    val quality: VideoQuality,
    val label: String,
    val requiresLogin: Boolean,
)

val qualityOptions: List<QualityOption> = listOf(
    QualityOption(VideoQuality.Auto, "画质 自动", false),
    QualityOption(VideoQuality.P360, "360P", false),
    QualityOption(VideoQuality.P480, "480P", false),
    QualityOption(VideoQuality.P720, "720P", false),
    QualityOption(VideoQuality.P1080, "1080P", true),
    QualityOption(VideoQuality.P1080Plus, "1080P+", true),
    QualityOption(VideoQuality.P4K, "4K", true),
)

fun qualityLabel(quality: VideoQuality): String =
    qualityOptions.firstOrNull { it.quality == quality }?.label ?: quality.name

fun codecLabel(codec: CodecPreference): String = when (codec) {
    CodecPreference.Auto -> "编码 自动"
    CodecPreference.Avc -> "AVC"
    CodecPreference.Hevc -> "HEVC"
    CodecPreference.Av1 -> "AV1"
}

const val MIN_PLAYBACK_SPEED = 0.5f
const val MAX_PLAYBACK_SPEED = 2f
const val PLAYBACK_SPEED_STEP = 0.05f

val playbackSpeedOptions: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** 限制到 [MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED] 并按 [PLAYBACK_SPEED_STEP] 量化。 */
fun quantizePlaybackSpeed(speed: Float): Float {
    if (!speed.isFinite()) return 1f
    val clamped = speed.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)
    val hundredths = (clamped * 100f).roundToInt()
    val stepped = (hundredths / 5f).roundToInt() * 5
    return stepped / 100f
}

fun formatSpeed(speed: Float): String {
    val rounded = (speed * 100f).roundToInt()
    return when {
        rounded % 100 == 0 -> "${rounded / 100}x"
        rounded % 10 == 0 -> "${rounded / 100}.${(rounded % 100) / 10}x"
        else -> "${rounded / 100}.${(rounded % 100).toString().padStart(2, '0')}x"
    }
}

fun formatPlaybackTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    fun two(value: Long): String = if (value < 10L) "0$value" else value.toString()
    return if (hours > 0L) "$hours:${two(minutes)}:${two(seconds)}" else "${two(minutes)}:${two(seconds)}"
}

/** Formats a total duration; unknown or non-positive durations show "--:--" instead of 00:00. */
fun formatPlaybackDuration(durationMs: Long): String =
    if (durationMs > 0L) formatPlaybackTime(durationMs) else "--:--"

fun DanmakuType.toDanmakuMode(): DanmakuMode = when (this) {
    DanmakuType.Scroll -> DanmakuMode.Scroll
    DanmakuType.Bottom -> DanmakuMode.Bottom
    DanmakuType.Top -> DanmakuMode.Top
    DanmakuType.Reverse -> DanmakuMode.Reverse
    DanmakuType.Advanced -> DanmakuMode.Advanced
    DanmakuType.Code -> DanmakuMode.Code
    DanmakuType.Bas -> DanmakuMode.Bas
}

fun DanmakuPreferences.toDanmakuConfig(): DanmakuConfig = DanmakuConfig(
    enabled = enabled,
    opacity = opacity,
    fontScale = fontScale,
    speed = speed,
    areaFraction = areaFraction,
    blockedModes = blockedTypes.mapTo(HashSet()) { it.toDanmakuMode() },
    blockedKeywords = blockedKeywords,
    blockedRegex = blockedRegex,
    blockedColors = blockedColors,
    minWeight = minWeight,
    allowedPools = allowedPools,
    shadow = shadow,
).sanitized()

fun PlayerState.isPlayingState(): Boolean = this is PlayerState.Ready && isPlaying

fun PlayerState.isBufferingState(): Boolean =
    this is PlayerState.Preparing || (this is PlayerState.Ready && isBuffering)

fun PlayerState.durationOrZero(fallback: Long): Long = when (this) {
    is PlayerState.Ready -> durationMs
    is PlayerState.Ended -> durationMs
    else -> fallback
}

fun AppError.isLoginRelated(): Boolean = when (this) {
    AppError.LoginRequired -> true
    is AppError.Media -> kind == MediaErrorKind.LoginRequired
    is AppError.Api -> kind == ApiErrorKind.Unauthorized
    else -> false
}

/** 合并控制器即时标记与仓库持久化标记，按 (start,end,kind) 去重并排序。 */
fun mergeTimelineMarks(
    immediate: List<TimelineMark>,
    stored: List<TimelineMark>,
): List<TimelineMark> {
    if (immediate.isEmpty() && stored.isEmpty()) return emptyList()
    return (stored + immediate)
        .distinctBy { Triple(it.startMs, it.endMs, it.kind) }
        .sortedWith(compareBy({ it.startMs }, { it.endMs }, { it.kind.ordinal }))
}

/** 把本地 pending 弹幕合并进对应分段，供弹幕会话即时显示（不修改仓库状态）。 */
fun mergePendingDanmaku(
    segments: Map<Int, List<Danmaku>>,
    pending: List<PendingDanmaku>,
    nowMs: Long,
): Map<Int, List<Danmaku>> {
    if (pending.isEmpty()) return segments
    val pendingBySegment = HashMap<Int, MutableList<PendingDanmaku>>()
    for (item in pending) {
        if (nowMs >= item.expiresAtMs) continue
        val segmentIndex = (item.progressMs.coerceAtLeast(0) / DanmakuProtocolConfig.SEGMENT_DURATION_MS).toInt()
        pendingBySegment.getOrPut(segmentIndex) { mutableListOf() } += item
    }
    if (pendingBySegment.isEmpty()) return segments
    var result: HashMap<Int, List<Danmaku>>? = null
    for ((segmentIndex, pendingItems) in pendingBySegment) {
        val original = segments[segmentIndex] ?: emptyList()
        val merged = mergePendingIntoSegment(original, pendingItems)
        if (merged !== original) {
            var updated = result
            if (updated == null) {
                updated = HashMap(segments.size + pendingBySegment.size)
                updated.putAll(segments)
                result = updated
            }
            updated[segmentIndex] = merged
        }
    }
    return result ?: segments
}

private fun mergePendingIntoSegment(
    original: List<Danmaku>,
    pending: List<PendingDanmaku>,
): List<Danmaku> {
    var merged: MutableList<Danmaku>? = null
    for (item in pending) {
        val current = merged ?: original
        val alreadyOnServer = current.any { server ->
            server.id > 0L &&
                server.content == item.content &&
                server.mode == item.mode &&
                abs(server.progressMs - item.progressMs) <= DANMAKU_RECONCILE_WINDOW_MS
        }
        if (alreadyOnServer) continue
        if (current.none { it.id == item.localId }) {
            val target = merged ?: original.toMutableList()
            target += Danmaku(
                id = item.localId,
                progressMs = item.progressMs,
                mode = item.mode,
                content = item.content,
                ctimeSec = item.createdAtMs / 1000L,
            )
            merged = target
        }
    }
    val added = merged ?: return original
    added.sortWith(compareBy({ it.progressMs }, { it.id }))
    return added
}

private const val DANMAKU_RECONCILE_WINDOW_MS = 1_000

/** 视频页整体 UI 状态；高频播放位置不在此对象内。 */
@Immutable
data class VideoUiState(
    val bvid: String = "",
    val detail: VideoDetail? = null,
    val detailLoading: Boolean = true,
    val detailError: UiMessage? = null,
    val related: List<VideoSummary> = emptyList(),
    val selectedCid: Long = 0L,
    val selectedPage: Int = 1,
    val isLoggedIn: Boolean = false,
    val selectedQuality: VideoQuality = VideoQuality.Auto,
    val codecPreference: CodecPreference = CodecPreference.Auto,
    val autoplay: Boolean = true,
    val autoNext: Boolean = true,
    val gesturesEnabled: Boolean = true,
    val pipAutoEnter: Boolean = false,
    val speed: Float = 1f,
    val temporarySpeed: Boolean = false,
    val subtitlesEnabled: Boolean = false,
    val subtitleTracks: List<SubtitleTrack> = emptyList(),
    val selectedSubtitleLan: String? = null,
    val subtitleFontScale: Float = 1f,
    val subtitleBackgroundOpacity: Float = 0.6f,
    val subtitleAtTop: Boolean = false,
    val danmakuEnabled: Boolean = true,
    val marksEnabled: Boolean = true,
    val autoSkipCategories: Set<SkipCategory> = emptySet(),
    val actionState: ActionState = ActionState(),
    val upActionState: ActionState = ActionState(),
    val timelineMarks: List<TimelineMark> = emptyList(),
)

/** 评论子页（BottomSheet）状态。 */
@Immutable
data class CommentSheetUiState(
    val visible: Boolean = false,
    val sort: VideoCommentSort = VideoCommentSort.Hot,
    val items: List<Comment> = emptyList(),
    val initialized: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val end: Boolean = false,
    val refreshError: UiMessage? = null,
    val loadMoreError: UiMessage? = null,
    val draft: String = "",
    val sending: Boolean = false,
    val sendError: UiMessage? = null,
    val replyTarget: Comment? = null,
)

/** 一次性事件：snackbar 文案或登录引导。 */
sealed interface VideoEvent {
    data class Message(val text: String) : VideoEvent
    data object RequestLogin : VideoEvent
}

/** 播放器控制层回调集合；整体标记为不可变以稳定重组。 */
@Immutable
data class PlayerActions(
    val onBack: () -> Unit = {},
    val onLogin: () -> Unit = {},
    val onTogglePlayPause: () -> Unit = {},
    val onSeek: (Long) -> Unit = {},
    val onSelectQuality: (VideoQuality) -> Unit = {},
    val onSelectCodec: (CodecPreference) -> Unit = {},
    val onSelectSpeed: (Float) -> Unit = {},
    val onBeginTemporarySpeed: () -> Unit = {},
    val onEndTemporarySpeed: () -> Unit = {},
    val onToggleSubtitles: () -> Unit = {},
    val onSelectSubtitle: (String?) -> Unit = {},
    val onSubtitleFontScaleChange: (Float) -> Unit = {},
    val onSubtitlePositionChange: (Boolean) -> Unit = {},
    val onToggleDanmaku: () -> Unit = {},
    val onOpenDanmakuSettings: () -> Unit = {},
    val onOpenDanmakuSend: () -> Unit = {},
    val onEnterPip: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onReplay: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onSkipMark: (TimelineMark) -> Unit = {},
    val onOpenChapters: () -> Unit = {},
)
