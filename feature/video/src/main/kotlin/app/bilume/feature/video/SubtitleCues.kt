package app.bilume.feature.video

import app.bilume.core.player.SubtitleCue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 按下发的 `fromMs` 升序字幕 cue 列表构建查询索引。
 *
 * 构造时一次性预计算前缀最大结束时间与最大值线段树，单次 [cueAt] 查询 O(log n)；
 * 同一时刻多条 cue 覆盖当前位置时返回开始时间最晚的一条（相同开始时间取列表靠后者）。
 * 调用方需保证 [cues] 按 `fromMs` 非降序排列（[SubtitleController] 与解析器已保证）。
 */
internal class SubtitleCueIndex(cues: List<SubtitleCue>) {
    private val cues: List<SubtitleCue> = cues
    private val prefixMaxEndMs: LongArray
    private val maxEndTree: LongArray
    private val leafCount: Int

    init {
        val count = cues.size
        prefixMaxEndMs = LongArray(count)
        var maxEnd = Long.MIN_VALUE
        for (index in 0 until count) {
            val end = cues[index].toMs
            if (end > maxEnd) maxEnd = end
            prefixMaxEndMs[index] = maxEnd
        }
        var size = 1
        while (size < count) size = size shl 1
        leafCount = size
        maxEndTree = LongArray(leafCount * 2) { Long.MIN_VALUE }
        for (index in 0 until count) {
            maxEndTree[leafCount + index] = cues[index].toMs
        }
        for (node in leafCount - 1 downTo 1) {
            maxEndTree[node] = maxOf(maxEndTree[node shl 1], maxEndTree[node shl 1 or 1])
        }
    }

    val isEmpty: Boolean
        get() = cues.isEmpty()

    fun cueAt(positionMs: Long): SubtitleCue? {
        if (cues.isEmpty() || positionMs < cues[0].fromMs) return null
        var low = 0
        var high = cues.lastIndex
        var lastStarted = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].fromMs <= positionMs) {
                lastStarted = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (prefixMaxEndMs[lastStarted] <= positionMs) return null
        val matched = findRightmostEndingAfter(
            node = 1,
            left = 0,
            right = leafCount - 1,
            maxIndex = lastStarted,
            positionMs = positionMs,
        )
        return if (matched >= 0 && matched < cues.size) cues[matched] else null
    }

    /** 在 `[0, maxIndex]` 中查找满足 `toMs > positionMs` 的最大下标，O(log n)。 */
    private fun findRightmostEndingAfter(
        node: Int,
        left: Int,
        right: Int,
        maxIndex: Int,
        positionMs: Long,
    ): Int {
        if (left > maxIndex || maxEndTree[node] <= positionMs) return -1
        if (left == right) return if (left < cues.size) left else -1
        val mid = (left + right) ushr 1
        val rightResult = findRightmostEndingAfter(
            node = node shl 1 or 1,
            left = mid + 1,
            right = right,
            maxIndex = maxIndex,
            positionMs = positionMs,
        )
        if (rightResult >= 0) return rightResult
        return findRightmostEndingAfter(
            node = node shl 1,
            left = left,
            right = mid,
            maxIndex = maxIndex,
            positionMs = positionMs,
        )
    }
}

/**
 * 把位置流映射为当前 cue 流：订阅时立即给出 StateFlow 当前值对应的 cue，之后只在 cue 变化时发射。
 * 不依赖播放状态，暂停 seek 与暂停切轨只要位置流更新就会重新计算。
 */
internal fun subtitleCueFlow(
    index: SubtitleCueIndex,
    positions: Flow<Long>,
): Flow<SubtitleCue?> = positions
    .map { positionMs -> index.cueAt(positionMs) }
    .distinctUntilChanged()
