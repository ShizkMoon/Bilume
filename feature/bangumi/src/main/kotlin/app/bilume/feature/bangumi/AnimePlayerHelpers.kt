package app.bilume.feature.bangumi

import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.data.anime.DANMAKU_PROVIDER_BILI
import app.bilume.core.data.anime.DANMAKU_PROVIDER_DANDANPLAY
import app.bilume.core.data.anime.DanmakuCandidate
import app.bilume.core.data.anime.EmbyPlayMediaType
import app.bilume.core.data.anime.EmbyPlayRequest
import app.bilume.core.player.PlayableMedia
import java.util.Locale

/**
 * 把播放位置格式化为可读时间。
 *
 * 负数按 0 处理；不足 1 小时返回 `mm:ss`，达到 1 小时返回 `hh:mm:ss`。
 */
internal fun formatPlaybackTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

/**
 * 番剧播放倍速循环：`1.0x → 1.25x → 1.5x → 2.0x → 1.0x`。
 */
internal fun nextSpeed(current: Float): Float {
    if (!current.isFinite()) return 1.0f
    return when {
        current < 1.25f -> 1.25f
        current < 1.5f -> 1.5f
        current < 2.0f -> 2.0f
        else -> 1.0f
    }
}

/**
 * 番剧播放器控制条是否应启动自动隐藏计时。
 *
 * 仅在真正播放且未缓冲、未拖动进度、焦点不在控件内、TalkBack 触摸探索关闭且没有悬停或菜单打开时隐藏；
 * 暂停、缓冲、拖动、键盘焦点和辅助功能操作期间控制条保持常驻。
 */
internal fun shouldAutoHideAnimePlayerControls(
    controlsVisible: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isHolding: Boolean,
    controlsFocusActive: Boolean = false,
    touchExplorationActive: Boolean = false,
    hoveringControls: Boolean = false,
    menuOpen: Boolean = false,
): Boolean = controlsVisible &&
    isPlaying &&
    !isBuffering &&
    !isHolding &&
    !controlsFocusActive &&
    !touchExplorationActive &&
    !hoveringControls &&
    !menuOpen

/**
 * 番剧播放页的弹幕分段窗口。
 *
 * [currentSegment] 始终是当前播放位置所在段；[prefetchSegment] 仅在总时长已知、下一段未越界，
 * 且距当前段结束不超过阈值时给出。
 */
internal data class DanmakuWindowPlan(
    val currentSegment: Int,
    val prefetchSegment: Int?,
)

/**
 * 根据播放位置、视频总时长与倍速规划当前段和预取段。
 *
 * [durationMs] 为 0 表示总时长未知：此时不预取下一段，避免越过最后一集分段。
 * 阈值与 [DanmakuRepository.prefetch][app.bilume.core.data.danmaku.DanmakuRepository.prefetch] 保持一致。
 */
internal fun planDanmakuWindow(
    positionMs: Long,
    durationMs: Long,
    speed: Float = 1f,
): DanmakuWindowPlan {
    val safePosition = positionMs.coerceAtLeast(0L)
    val current = DanmakuProtocolConfig.segmentIndexAt(safePosition)
    val total = DanmakuProtocolConfig.segmentCount(durationMs.coerceAtLeast(0L))
    val next = current + 1
    if (total <= 0 || next >= total) return DanmakuWindowPlan(current, null)
    val segmentEndMs = (current + 1).toLong() * DanmakuProtocolConfig.SEGMENT_DURATION_MS
    val remaining = segmentEndMs - safePosition
    val threshold = if (speed.isFinite() && speed >= DanmakuProtocolConfig.FAST_PLAYBACK_SPEED) {
        DanmakuProtocolConfig.PREFETCH_SECOND_REMAINING_MS
    } else {
        DanmakuProtocolConfig.PREFETCH_NEXT_REMAINING_MS
    }
    return DanmakuWindowPlan(
        currentSegment = current,
        prefetchSegment = if (remaining <= threshold) next else null,
    )
}

/**
 * 当前段与预取段的尝试状态，避免同一段反复失败时每次位置回调都重拉。
 *
 * - 进入新当前段会清除该段的失败标记，切回失败段时重新尝试；
 * - 预取失败只阻止同段停留期间的重复预取，进入该段或显式重试（重建 tracker）仍会重试。
 */
internal class DanmakuSegmentLoadTracker {
    private var activeSegment: Int = NO_SEGMENT
    private val failedSegments = HashSet<Int>()

    /** 当前段变化时返回 true 并清除该段失败标记；未变化返回 false。 */
    fun enterSegment(segmentIndex: Int): Boolean {
        if (segmentIndex == activeSegment) return false
        activeSegment = segmentIndex
        failedSegments.remove(segmentIndex)
        return true
    }

    /** 该段没有未清除的失败记录时才允许发起请求。 */
    fun canRequest(segmentIndex: Int): Boolean = segmentIndex !in failedSegments

    fun onSuccess(segmentIndex: Int) {
        failedSegments.remove(segmentIndex)
    }

    fun onFailure(segmentIndex: Int) {
        failedSegments.add(segmentIndex)
    }

    private companion object {
        const val NO_SEGMENT: Int = -1
    }
}

/**
 * 从弹幕匹配结果中选出要加载的候选。
 *
 * 后端已按弹弹play 优先排序；这里只过滤缺少可用标识的候选，保持原有顺序，默认取第一条。
 */
internal fun selectDanmakuCandidate(candidates: List<DanmakuCandidate>): DanmakuCandidate? =
    candidates.firstOrNull { candidate ->
        when (candidate.provider) {
            DANMAKU_PROVIDER_DANDANPLAY -> candidate.episodeId > 0L
            DANMAKU_PROVIDER_BILI, "" -> candidate.cid > 0L
            else -> false
        }
    }

/**
 * 把 Emby 播放请求包装为 [PlayableMedia]；媒体类型由仓库按容器判断，认证头随请求发送。
 */
internal fun resolveEmbyMedia(request: EmbyPlayRequest): PlayableMedia = when (request.mediaType) {
    EmbyPlayMediaType.Hls -> PlayableMedia.Hls(
        url = request.url,
        headers = request.headers,
    )

    EmbyPlayMediaType.Progressive -> PlayableMedia.Progressive(
        videoUrl = request.url,
        audioUrl = null,
        headers = request.headers,
    )
}

/** 判断 URL 是否含 HLS（m3u8）关键字，忽略大小写。 */
internal fun isHlsUrl(url: String): Boolean = url.contains("m3u8", ignoreCase = true)

/**
 * 把外源媒体地址包装为 [PlayableMedia]。
 *
 * m3u8 地址使用 HLS；其余（mp4）使用无独立音轨的渐进流，请求头随媒体请求发送。
 */
internal fun resolveMedia(
    url: String,
    headers: Map<String, String>,
): PlayableMedia = if (isHlsUrl(url)) {
    PlayableMedia.Hls(url = url, headers = headers)
} else {
    PlayableMedia.Progressive(videoUrl = url, audioUrl = null, headers = headers)
}
