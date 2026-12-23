package app.bilume.feature.video

import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.player.AutoSkipDecision
import app.bilume.core.player.AutoSkipKey
import app.bilume.core.player.AutoSkipPolicy
import app.bilume.core.player.AutoSkipState
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkKind

/**
 * 预计算的时间轴标记索引。
 *
 * 标记按开始时间升序排列，并附带前缀最大结束时间，位置查询通过二分定位最后一条
 * 已开始的标记，再仅回溯与当前位置相交的区间，避免每 100ms 线性扫描全部标记。
 */
internal class TimelineMarkIndex private constructor(
    private val marks: List<TimelineMark>,
    private val prefixMaxEndMs: LongArray,
) {
    /** 返回覆盖 [positionMs] 的最早一条可跳过（SponsorBlock）标记。 */
    fun eligibleMarkAt(positionMs: Long): TimelineMark? =
        earliestContaining(positionMs) { AutoSkipPolicy.isEligible(it) }

    /**
     * 返回覆盖 [positionMs]、分类已开启且尚未跳过的可跳过标记。
     *
     * 与 `AutoSkipPolicy.decide` 的候选筛选一致：同位置多条相交时取开始时间最早的一条。
     */
    fun autoSkipCandidate(
        positionMs: Long,
        enabledKinds: Set<TimelineMarkKind>,
        skipped: Set<AutoSkipKey>,
    ): TimelineMark? = earliestContaining(positionMs) { mark ->
        mark.kind in enabledKinds &&
            AutoSkipPolicy.isEligible(mark) &&
            !isSkipped(mark, skipped)
    }

    private inline fun earliestContaining(
        positionMs: Long,
        accept: (TimelineMark) -> Boolean,
    ): TimelineMark? {
        if (marks.isEmpty()) return null
        var low = 0
        var high = marks.lastIndex
        var lastStarted = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (marks[mid].startMs <= positionMs) {
                lastStarted = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (lastStarted < 0) return null
        var best: TimelineMark? = null
        var index = lastStarted
        while (index >= 0 && prefixMaxEndMs[index] > positionMs) {
            val mark = marks[index]
            if (positionMs < mark.endMs && accept(mark)) {
                best = mark
            }
            index--
        }
        return best
    }

    companion object {
        val Empty = TimelineMarkIndex(emptyList(), LongArray(0))

        fun of(marks: List<TimelineMark>): TimelineMarkIndex {
            if (marks.isEmpty()) return Empty
            val sorted = if (isSortedByStart(marks)) {
                marks
            } else {
                marks.sortedWith(compareBy({ it.startMs }, { it.endMs }))
            }
            val prefixMaxEnd = LongArray(sorted.size)
            var maxEnd = Long.MIN_VALUE
            for (index in sorted.indices) {
                val endMs = sorted[index].endMs
                if (endMs > maxEnd) maxEnd = endMs
                prefixMaxEnd[index] = maxEnd
            }
            return TimelineMarkIndex(sorted, prefixMaxEnd)
        }

        private fun isSkipped(mark: TimelineMark, skipped: Set<AutoSkipKey>): Boolean {
            if (skipped.isEmpty()) return false
            for (key in skipped) {
                if (key.startMs == mark.startMs &&
                    key.endMs == mark.endMs &&
                    key.kind == mark.kind &&
                    key.source == mark.source
                ) {
                    return true
                }
            }
            return false
        }

        private fun isSortedByStart(marks: List<TimelineMark>): Boolean {
            for (index in 1 until marks.size) {
                val previous = marks[index - 1]
                val current = marks[index]
                if (previous.startMs > current.startMs) return false
                if (previous.startMs == current.startMs && previous.endMs > current.endMs) return false
            }
            return true
        }
    }
}

/** 位置与保护窗口校验后返回可自动跳过的候选（不修改状态）。 */
internal fun autoSkipCandidateAt(
    index: TimelineMarkIndex,
    positionMs: Long,
    enabledKinds: Set<TimelineMarkKind>,
    state: AutoSkipState,
    nowMs: Long,
): TimelineMark? {
    if (enabledKinds.isEmpty()) return null
    val lastSkipAt = state.lastSkipAtMs
    if (lastSkipAt != null) {
        val elapsed = nowMs - lastSkipAt
        if (elapsed in 0 until AutoSkipPolicy.PROTECTION_WINDOW_MS) return null
    }
    return index.autoSkipCandidate(positionMs, enabledKinds, state.skipped)
}

/** 自动跳过决策的纯函数版本，行为与 `AutoSkipPolicy.decide` 一致。 */
internal fun decideAutoSkipAt(
    index: TimelineMarkIndex,
    positionMs: Long,
    enabledKinds: Set<TimelineMarkKind>,
    state: AutoSkipState,
    nowMs: Long,
): AutoSkipDecision? {
    val candidate = autoSkipCandidateAt(index, positionMs, enabledKinds, state, nowMs) ?: return null
    val key = AutoSkipPolicy.keyOf(candidate)
    return AutoSkipDecision(
        mark = candidate,
        targetPositionMs = candidate.endMs,
        nextState = AutoSkipState(
            skipped = state.skipped + key,
            lastSkipAtMs = nowMs,
        ),
    )
}

/** 判断当前位置是否进入当前弹幕分段的预取阈值。 */
internal fun isNearPrefetchBoundary(positionMs: Long, segmentIndex: Int, speed: Float): Boolean {
    val segmentEnd = (segmentIndex + 1).toLong() * DanmakuProtocolConfig.SEGMENT_DURATION_MS
    val remaining = segmentEnd - positionMs
    val threshold = if (speed >= DanmakuProtocolConfig.FAST_PLAYBACK_SPEED) {
        DanmakuProtocolConfig.PREFETCH_SECOND_REMAINING_MS
    } else {
        DanmakuProtocolConfig.PREFETCH_NEXT_REMAINING_MS
    }
    return remaining <= threshold
}
