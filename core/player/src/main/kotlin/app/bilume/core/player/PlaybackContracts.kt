package app.bilume.core.player

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.MediaErrorKind
import kotlinx.coroutines.flow.Flow

/**
 * 播放请求：视频与分P标识 + 目标清晰度 qn。
 */
data class PlaybackRequest(
    val bvid: String,
    val cid: Long,
    val qn: Int = 0,
)

/**
 * 连播队列条目。
 */
data class PlaybackQueueItem(
    val bvid: String,
    val cid: Long,
    val qn: Int = 0,
    val title: String = "",
)

/**
 * 解析结果：可播放媒体 + 时长 + 字幕轨与时间轴标记。
 */
data class ResolvedPlayback(
    val media: PlayableMedia,
    val durationMs: Long = 0L,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val timelineMarks: List<TimelineMark> = emptyList(),
)

/**
 * 解析后到达的补充信息：字幕轨与时间轴标记。
 *
 * playerV2 等次级请求不阻塞 [ResolvedPlayback] 与首帧加载，由实现方以流式方式异步补齐。
 */
data class PlaybackSupplement(
    val subtitles: List<SubtitleTrack> = emptyList(),
    val timelineMarks: List<TimelineMark> = emptyList(),
)

/** 已下载条目定位结果：离线播放所需的最小信息。 */
data class OfflinePlaybackSource(
    val downloadId: String,
    val uri: String,
    val mimeType: String,
    val durationMs: Long = 0L,
)

/**
 * 播放源解析接口，由 :core:data 的 `PlaybackRepository` 实现（docs/player-engine.md §2）。
 */
interface PlaybackMediaResolver {
    suspend fun resolve(request: PlaybackRequest): AppResult<ResolvedPlayback>

    /**
     * 可选：播放开始后在后台补齐字幕与时间轴。返回 null 表示该解析器没有补充信息。
     * 流失败只影响补充内容，不得影响当前播放。
     */
    fun supplements(request: PlaybackRequest): Flow<PlaybackSupplement>? = null
}

/**
 * 观看进度存储接口，由 :core:data 的 `LibraryRepository` 实现。
 */
interface PlaybackHistoryStore {
    suspend fun loadProgress(bvid: String, cid: Long): Long?

    suspend fun reportProgress(bvid: String, cid: Long, positionMs: Long, durationMs: Long)
}

/**
 * 连播队列接口，由 :core:data 的 `VideoRepository` 实现。
 */
interface PlaybackQueueSource {
    suspend fun loadQueue(bvid: String, cid: Long): List<PlaybackQueueItem>

    suspend fun nextAfter(item: PlaybackQueueItem): PlaybackQueueItem?
}

enum class PlaybackErrorCategory {
    Network,
    Decode,
    Manifest,
    Expired,
    Unsupported,
    Other,
}

/**
 * 错误后的动作：
 * - [UserAction]：交给 UI 显示重试/切换画质/登录；
 * - [RetryResolve]：重新解析播放源（签名过期或清单失效）；
 * - [FallbackProgressive]：切到渐进流回退（解码失败或清单损坏）。
 */
enum class PlaybackRetryAction {
    UserAction,
    RetryResolve,
    FallbackProgressive,
}

/**
 * 播放错误分类与重试决策（docs/player-engine.md §6），纯函数。
 */
object PlaybackErrorClassifier {
    fun categoryOf(error: AppError): PlaybackErrorCategory = when (error) {
        AppError.NetworkUnavailable, AppError.Timeout, is AppError.Http -> PlaybackErrorCategory.Network
        is AppError.Parse -> PlaybackErrorCategory.Manifest
        is AppError.Api -> when (error.kind) {
            ApiErrorKind.Server, ApiErrorKind.RateLimited -> PlaybackErrorCategory.Network
            else -> PlaybackErrorCategory.Other
        }
        is AppError.Media -> when (error.kind) {
            MediaErrorKind.Network -> PlaybackErrorCategory.Network
            MediaErrorKind.Decode, MediaErrorKind.UnsupportedFormat -> PlaybackErrorCategory.Decode
            MediaErrorKind.Expired -> PlaybackErrorCategory.Expired
            MediaErrorKind.DrmUnsupported -> PlaybackErrorCategory.Unsupported
            else -> PlaybackErrorCategory.Other
        }
        AppError.LoginRequired -> PlaybackErrorCategory.Other
        is AppError.Unknown -> PlaybackErrorCategory.Other
    }

    fun retryAction(error: AppError): PlaybackRetryAction = when (categoryOf(error)) {
        PlaybackErrorCategory.Decode, PlaybackErrorCategory.Manifest -> PlaybackRetryAction.FallbackProgressive
        PlaybackErrorCategory.Expired -> PlaybackRetryAction.RetryResolve
        else -> PlaybackRetryAction.UserAction
    }
}

/**
 * 进度上报节流器：默认每 15s 一次心跳，暂停/退出/切视频用 force 立即补报。
 */
class ProgressReportThrottle(
    private val intervalMs: Long = PlaybackControllerConfig.DEFAULT_PROGRESS_HEARTBEAT_MS,
) {
    private var lastReportedAtMs: Long? = null
    private var lastReportedPositionMs: Long = -1L

    fun shouldReport(nowMs: Long, positionMs: Long, force: Boolean = false): Boolean {
        if (positionMs < 0L) return false
        if (force) return true
        val lastAt = lastReportedAtMs ?: return true
        if (positionMs == lastReportedPositionMs) return false
        return nowMs - lastAt >= intervalMs
    }

    fun markReported(nowMs: Long, positionMs: Long) {
        lastReportedAtMs = nowMs
        lastReportedPositionMs = positionMs
    }

    fun reset() {
        lastReportedAtMs = null
        lastReportedPositionMs = -1L
    }
}
