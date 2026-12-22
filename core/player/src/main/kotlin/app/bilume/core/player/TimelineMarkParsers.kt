package app.bilume.core.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

private val timelineJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/**
 * SponsorBlock 兼容节点响应解析（docs/player-engine.md §12.2）。
 *
 * - 只保留 `videoID == bvid` 的段；
 * - `actionType=skip` 映射到分类同义 [TimelineMarkKind]；`poi` + `category=poi_highlight` → [TimelineMarkKind.HighEnergy]，
 *   其他 `poi` 按分类映射降级显示；`mute`/`full` 及其他 actionType 忽略；
 * - `segment` 秒转毫秒并裁剪到 `[0, durationMs]`；`poi` 允许 `[t, t]`；
 * - 重复 UUID 只保留第一条。
 */
object SponsorBlockParser {
    fun parse(responseJson: String, bvid: String, durationMs: Long): List<TimelineMark> {
        if (responseJson.isBlank()) return emptyList()
        val root = try {
            timelineJson.parseToJsonElement(responseJson)
        } catch (_: Exception) {
            return emptyList()
        }
        val videos = root as? JsonArray ?: return emptyList()
        val marks = mutableListOf<TimelineMark>()
        val seenUuids = HashSet<String>()
        for (videoElement in videos) {
            val video = videoElement as? JsonObject ?: continue
            val videoId = video.stringOrNull("videoID") ?: continue
            if (videoId != bvid) continue
            val segments = video["segments"] as? JsonArray ?: continue
            for (segmentElement in segments) {
                val segment = segmentElement as? JsonObject ?: continue
                val mark = parseSegment(segment, durationMs, seenUuids) ?: continue
                marks.add(mark)
            }
        }
        return marks.sortedWith(compareBy({ it.startMs }, { it.endMs }))
    }

    private fun parseSegment(
        segment: JsonObject,
        durationMs: Long,
        seenUuids: HashSet<String>,
    ): TimelineMark? {
        val actionType = segment.stringOrNull("actionType")?.lowercase() ?: return null
        val category = segment.stringOrNull("category")?.lowercase() ?: ""
        val kind = when (actionType) {
            "skip" -> categoryToKind(category)
            "poi" -> if (category == "poi_highlight") TimelineMarkKind.HighEnergy else categoryToKind(category)
            "mute", "full" -> return null
            else -> return null
        }
        val uuid = segment.stringOrNull("UUID")
        if (!uuid.isNullOrBlank() && !seenUuids.add(uuid)) return null

        val range = segment["segment"] as? JsonArray ?: return null
        if (range.size < 2) return null
        val startSec = (range[0] as? JsonPrimitive)?.doubleOrNull ?: return null
        val endSec = (range[1] as? JsonPrimitive)?.doubleOrNull ?: return null
        if (!startSec.isFinite() || !endSec.isFinite()) return null

        val rawStartMs = (startSec * 1000.0).roundToLong()
        val rawEndMs = (endSec * 1000.0).roundToLong()
        if (rawEndMs < rawStartMs) return null
        val maxMs = if (durationMs > 0L) durationMs else Long.MAX_VALUE
        if (rawEndMs < 0L || rawStartMs > maxMs) return null
        val startMs = rawStartMs.coerceAtLeast(0L)
        val endMs = rawEndMs.coerceAtMost(maxMs)
        if (endMs < startMs) return null

        val description = segment.stringOrNull("description")?.trim().orEmpty()
        val label = description.ifEmpty { category.ifEmpty { "SponsorBlock" } }
        return TimelineMark(
            startMs = startMs,
            endMs = endMs,
            kind = kind,
            label = label,
            source = TimelineMarkSource.SponsorBlock,
        )
    }

    private fun categoryToKind(category: String): TimelineMarkKind = when (category) {
        "sponsor" -> TimelineMarkKind.Sponsor
        "selfpromo" -> TimelineMarkKind.SelfPromo
        "intro" -> TimelineMarkKind.Intro
        "outro" -> TimelineMarkKind.Outro
        "filler" -> TimelineMarkKind.Filler
        "interaction" -> TimelineMarkKind.Interaction
        "preview" -> TimelineMarkKind.Preview
        else -> TimelineMarkKind.Other
    }
}

/**
 * 官方 `player/v2` `view_points` 章节解析（docs/player-engine.md §12.1）。
 *
 * `from`/`to` 为秒，转为毫秒；`content` 作 label；`kind = Chapter`，`source = ViewPoints`。
 */
object ViewPointsParser {
    fun parse(viewPointsJson: String, durationMs: Long): List<TimelineMark> {
        if (viewPointsJson.isBlank()) return emptyList()
        val root = try {
            timelineJson.parseToJsonElement(viewPointsJson)
        } catch (_: Exception) {
            return emptyList()
        }
        val array = root as? JsonArray ?: return emptyList()
        val points = array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val from = obj.doubleOrNull("from") ?: return@mapNotNull null
            val to = obj.doubleOrNull("to") ?: return@mapNotNull null
            if (!from.isFinite() || !to.isFinite()) return@mapNotNull null
            ViewPoint(
                fromMs = (from * 1000.0).roundToLong(),
                toMs = (to * 1000.0).roundToLong(),
                content = obj.stringOrNull("content")?.trim().orEmpty(),
            )
        }
        return parse(points, durationMs)
    }

    fun parse(viewPoints: List<ViewPoint>, durationMs: Long): List<TimelineMark> {
        val maxMs = if (durationMs > 0L) durationMs else Long.MAX_VALUE
        return viewPoints.mapNotNull { point ->
            if (point.toMs < point.fromMs) return@mapNotNull null
            if (point.toMs < 0L || point.fromMs > maxMs) return@mapNotNull null
            val startMs = point.fromMs.coerceAtLeast(0L)
            val endMs = point.toMs.coerceAtMost(maxMs)
            if (endMs < startMs) return@mapNotNull null
            TimelineMark(
                startMs = startMs,
                endMs = endMs,
                kind = TimelineMarkKind.Chapter,
                label = point.content,
                source = TimelineMarkSource.ViewPoints,
            )
        }.sortedWith(compareBy({ it.startMs }, { it.endMs }))
    }

    data class ViewPoint(
        val fromMs: Long,
        val toMs: Long,
        val content: String,
    )
}

/**
 * 本地弹幕密度兜底（docs/player-engine.md §12.3）。
 */
data class LocalDanmakuDensityConfig(
    val bucketMs: Long = 5_000L,
    val minThreshold: Int = 6,
    val thresholdMultiplier: Double = 2.0,
    val maxMarks: Int = 8,
    val label: String = "弹幕高能",
) {
    companion object {
        const val DEFAULT_BUCKET_MS: Long = 5_000L
        const val DEFAULT_MIN_THRESHOLD: Int = 6
        const val DEFAULT_THRESHOLD_MULTIPLIER: Double = 2.0
        const val DEFAULT_MAX_MARKS: Int = 8
        const val DEFAULT_LABEL: String = "弹幕高能"
    }
}

/**
 * 按 5s 桶统计已拉取弹幕的 `progressMs`：
 *
 * - `threshold = max(6, ceil(桶均值 × 2))`；
 * - 合并相邻达标桶为区间；
 * - 按峰值降序取最多 8 条，最终按时间排序；
 * - 结果只做本机展示，不上传。
 */
object LocalDanmakuDensity {
    fun compute(
        progressMsList: List<Long>,
        durationMs: Long,
        config: LocalDanmakuDensityConfig = LocalDanmakuDensityConfig(),
    ): List<TimelineMark> {
        val bucketMs = config.bucketMs.coerceAtLeast(1L)
        val validProgress = progressMsList.filter { it >= 0L }
        if (validProgress.isEmpty()) return emptyList()

        val maxProgress = validProgress.max()
        val boundMs = if (durationMs > 0L) durationMs else maxProgress + bucketMs
        val bucketCount = ceilDiv(boundMs, bucketMs).coerceAtLeast(1L).toInt()
        val counts = IntArray(bucketCount)
        var total = 0
        for (progress in validProgress) {
            val index = (progress / bucketMs).toInt()
            if (index in counts.indices) {
                counts[index]++
                total++
            }
        }
        if (total == 0) return emptyList()

        val mean = total.toDouble() / bucketCount
        val threshold = thresholdFor(mean, config)

        val intervals = mutableListOf<BucketInterval>()
        var index = 0
        while (index < bucketCount) {
            if (counts[index] < threshold) {
                index++
                continue
            }
            val first = index
            var peak = counts[index]
            while (index + 1 < bucketCount && counts[index + 1] >= threshold) {
                index++
                if (counts[index] > peak) peak = counts[index]
            }
            val last = index
            intervals.add(
                BucketInterval(
                    startMs = first * bucketMs,
                    endMs = ((last + 1) * bucketMs).coerceAtMost(boundMs),
                    peak = peak,
                ),
            )
            index++
        }
        if (intervals.isEmpty()) return emptyList()

        return intervals
            .sortedWith(compareByDescending<BucketInterval> { it.peak }.thenBy { it.startMs })
            .take(config.maxMarks.coerceAtLeast(0))
            .sortedBy { it.startMs }
            .map { interval ->
                TimelineMark(
                    startMs = interval.startMs,
                    endMs = interval.endMs,
                    kind = TimelineMarkKind.HighEnergy,
                    label = config.label,
                    source = TimelineMarkSource.LocalDanmaku,
                )
            }
    }

    fun thresholdFor(mean: Double, config: LocalDanmakuDensityConfig = LocalDanmakuDensityConfig()): Int =
        max(config.minThreshold, ceil(mean * config.thresholdMultiplier).toInt())

    private fun ceilDiv(value: Long, divisor: Long): Long =
        if (value <= 0L) 0L else (value + divisor - 1L) / divisor

    private data class BucketInterval(
        val startMs: Long,
        val endMs: Long,
        val peak: Int,
    )
}

/**
 * 时间轴标记合并（docs/player-engine.md §12.4）。
 *
 * 来源优先级：SponsorBlock > ViewPoints > LocalDanmaku > Custom。
 */
object TimelineMarkMerger {
    const val MAX_MARKS: Int = 64
    private const val START_TOLERANCE_MS: Long = 1_000L

    fun merge(vararg sources: List<TimelineMark>): List<TimelineMark> = merge(sources.toList())

    fun merge(
        sources: List<List<TimelineMark>>,
        maxMarks: Int = MAX_MARKS,
    ): List<TimelineMark> {
        val valid = sources.flatten().filter { it.startMs >= 0L && it.endMs >= it.startMs }
        val sorted = valid.sortedWith(
            compareBy<TimelineMark>({ it.startMs }, { sourcePriority(it.source) }, { it.endMs }),
        )
        val accepted = mutableListOf<TimelineMark>()
        for (mark in sorted) {
            val conflicts = accepted.filter { conflicts(it, mark) }
            if (conflicts.isEmpty()) {
                accepted.add(mark)
                continue
            }
            val keepNew = conflicts.all { sourcePriority(mark.source) < sourcePriority(it.source) }
            if (keepNew) {
                accepted.removeAll(conflicts)
                accepted.add(mark)
            }
        }
        return accepted
            .sortedWith(compareBy<TimelineMark>({ it.startMs }, { sourcePriority(it.source) }, { it.endMs }))
            .take(maxMarks.coerceAtLeast(0))
    }

    private fun conflicts(existing: TimelineMark, candidate: TimelineMark): Boolean {
        if (existing.kind != candidate.kind) return false
        if (abs(existing.startMs - candidate.startMs) <= START_TOLERANCE_MS) return true
        val overlapStart = max(existing.startMs, candidate.startMs)
        val overlapEnd = min(existing.endMs, candidate.endMs)
        val overlap = overlapEnd - overlapStart
        if (overlap <= 0L) return false
        val minLength = min(existing.endMs - existing.startMs, candidate.endMs - candidate.startMs)
        if (minLength <= 0L) return false
        return overlap * 2L > minLength
    }

    private fun sourcePriority(source: TimelineMarkSource): Int = when (source) {
        TimelineMarkSource.SponsorBlock -> 0
        TimelineMarkSource.ViewPoints -> 1
        TimelineMarkSource.LocalDanmaku -> 2
        TimelineMarkSource.Custom -> 3
    }
}

/**
 * 组合一次视频的完整时间轴：仅在 SponsorBlock 与 view_points 均无 HighEnergy 时计算本地弹幕密度。
 */
object TimelineMarkAssembler {
    fun assemble(
        sponsorMarks: List<TimelineMark> = emptyList(),
        viewPoints: List<TimelineMark> = emptyList(),
        danmakuProgressMs: List<Long> = emptyList(),
        durationMs: Long,
        customMarks: List<TimelineMark> = emptyList(),
    ): List<TimelineMark> {
        val hasRemoteHighEnergy = (sponsorMarks + viewPoints).any { it.kind == TimelineMarkKind.HighEnergy }
        val localMarks = if (hasRemoteHighEnergy) {
            emptyList()
        } else {
            LocalDanmakuDensity.compute(danmakuProgressMs, durationMs)
        }
        return TimelineMarkMerger.merge(listOf(sponsorMarks, viewPoints, localMarks, customMarks))
    }
}

/**
 * 自动跳过决策状态：记录本次播放已跳过的片段与上次跳过时刻。
 */
data class AutoSkipKey(
    val startMs: Long,
    val endMs: Long,
    val kind: TimelineMarkKind,
    val source: TimelineMarkSource,
)

data class AutoSkipState(
    val skipped: Set<AutoSkipKey> = emptySet(),
    val lastSkipAtMs: Long? = null,
)

data class AutoSkipDecision(
    val mark: TimelineMark,
    val targetPositionMs: Long,
    val nextState: AutoSkipState,
)

/**
 * 自动跳过策略（纯决策，不执行 seek 等副作用）。
 *
 * - 默认 [enabledKinds] 为空集合，即全部分类关闭；
 * - 仅 SponsorBlock 的 skip 片段（kind 为 Sponsor/Intro/Outro/Filler/SelfPromo/Interaction/Preview）可跳过；
 * - HighEnergy/Chapter/LocalDanmaku/Custom 永不跳过；
 * - 每段每次播放只跳一次；跳过后 3s 保护窗口内不再触发。
 */
object AutoSkipPolicy {
    const val PROTECTION_WINDOW_MS: Long = 3_000L

    val ELIGIBLE_KINDS: Set<TimelineMarkKind> = setOf(
        TimelineMarkKind.Sponsor,
        TimelineMarkKind.Intro,
        TimelineMarkKind.Outro,
        TimelineMarkKind.Filler,
        TimelineMarkKind.SelfPromo,
        TimelineMarkKind.Interaction,
        TimelineMarkKind.Preview,
    )

    fun isEligible(mark: TimelineMark): Boolean =
        mark.source == TimelineMarkSource.SponsorBlock && mark.kind in ELIGIBLE_KINDS

    fun keyOf(mark: TimelineMark): AutoSkipKey = AutoSkipKey(
        startMs = mark.startMs,
        endMs = mark.endMs,
        kind = mark.kind,
        source = mark.source,
    )

    fun decide(
        positionMs: Long,
        marks: List<TimelineMark>,
        enabledKinds: Set<TimelineMarkKind>,
        state: AutoSkipState,
        nowMs: Long,
    ): AutoSkipDecision? {
        if (enabledKinds.isEmpty()) return null
        val lastSkipAt = state.lastSkipAtMs
        if (lastSkipAt != null) {
            val elapsed = nowMs - lastSkipAt
            if (elapsed in 0 until PROTECTION_WINDOW_MS) return null
        }
        val candidate = marks
            .asSequence()
            .filter { it.kind in enabledKinds && isEligible(it) }
            .filter { positionMs >= it.startMs && positionMs < it.endMs }
            .filter { keyOf(it) !in state.skipped }
            .minByOrNull { it.startMs }
            ?: return null
        val nextState = AutoSkipState(
            skipped = state.skipped + keyOf(candidate),
            lastSkipAtMs = nowMs,
        )
        return AutoSkipDecision(
            mark = candidate,
            targetPositionMs = candidate.endMs,
            nextState = nextState,
        )
    }
}

private fun JsonObject.stringOrNull(key: String): String? {
    val element: JsonElement = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    return primitive.content
}

private fun JsonObject.doubleOrNull(key: String): Double? {
    val element: JsonElement = this[key] ?: return null
    val primitive = element as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return primitive.doubleOrNull
}
