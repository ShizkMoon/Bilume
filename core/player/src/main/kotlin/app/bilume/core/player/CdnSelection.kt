package app.bilume.core.player

import java.net.URI

/**
 * CDN 候选来源（docs/player-engine.md §11.1）。
 */
enum class CdnOrigin { Primary, Backup }

enum class NetworkClass { Wifi, Cellular, Ethernet, Unknown }

/**
 * playurl 返回的完整签名 URL 候选。
 *
 * [url] 原样使用，不拼接路径、不改写 host/query/签名；[host] 仅用于统计与探测缓存键。
 */
data class CdnCandidate(
    val url: String,
    val host: String,
    val origin: CdnOrigin,
    val order: Int,
)

/**
 * 探测结果，只保存主机名、网络类型、成功/失败、延迟/吞吐与时间戳。
 */
data class CdnProbeRecord(
    val host: String,
    val network: NetworkClass,
    val ok: Boolean,
    val latencyMs: Long?,
    val bytesPerSec: Long?,
    val measuredAtMs: Long,
    /** 探测预算超时或被取消：结果未知，不写入缓存，排序时按未知处理。 */
    val timedOut: Boolean = false,
)

data class CdnSelectionContext(
    val enabled: Boolean,
    val network: NetworkClass,
    val nowMs: Long,
)

/**
 * CDN 优选策略参数（docs/player-engine.md §11.2）。
 */
data class CdnSelectionConfig(
    val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
    val maxProbeCandidates: Int = DEFAULT_MAX_PROBE_CANDIDATES,
    val probeBudgetMs: Long = DEFAULT_PROBE_BUDGET_MS,
    val signedUrlValidityMs: Long = DEFAULT_SIGNED_URL_VALIDITY_MS,
) {
    companion object {
        /** 探测缓存 TTL：10 分钟。 */
        const val DEFAULT_CACHE_TTL_MS: Long = 10 * 60_000L

        /** 单轮并行探测的备份候选上限。 */
        const val DEFAULT_MAX_PROBE_CANDIDATES: Int = 2

        /** 单轮探测总预算。 */
        const val DEFAULT_PROBE_BUDGET_MS: Long = 800L

        /** playurl 签名 URL 有效期约 120 分钟。 */
        const val DEFAULT_SIGNED_URL_VALIDITY_MS: Long = 120 * 60_000L
    }
}

/**
 * CDN 候选排序接口（docs/player-engine.md §11.1）。
 */
interface CdnCandidateSelector {
    /**
     * 返回候选排序；只能重排已有 URL，不得修改 host/path/query/签名。
     */
    fun order(
        candidates: List<CdnCandidate>,
        cached: List<CdnProbeRecord>,
        context: CdnSelectionContext,
    ): List<CdnCandidate>
}

/**
 * 纯函数探测预算、排序与失败回退策略，供 :core:data 与 :core:player-media3 复用。
 */
object CdnProbePolicy {
    /**
     * 是否允许主动探测。
     *
     * 仅在 Wi-Fi 与以太网下允许探测；蜂窝网络与未知网络类型始终返回 false，不提供开关覆盖。
     */
    fun shouldProbe(enabled: Boolean, network: NetworkClass): Boolean =
        enabled && (network == NetworkClass.Wifi || network == NetworkClass.Ethernet)

    fun shouldProbe(context: CdnSelectionContext): Boolean =
        shouldProbe(context.enabled, context.network)

    /** 首帧等待进行中探测结果的上限；不改变探测自身 800ms 总预算。 */
    const val DEFAULT_PROBE_WAIT_MS: Long = 500L

    /**
     * 是否需要等待探测结果再排序：启用优选、WiFi/Ethernet、存在候选，
     * 且当前网络仍有缺少有效缓存的待探测线路。
     */
    fun shouldAwaitProbe(
        candidates: List<CdnCandidate>,
        cached: List<CdnProbeRecord>,
        context: CdnSelectionContext,
        config: CdnSelectionConfig = CdnSelectionConfig(),
    ): Boolean = candidates.isNotEmpty() &&
        shouldProbe(context) &&
        planProbes(candidates, cached, context, config).isNotEmpty()

    /**
     * 规划本轮并发探测的备份候选：跳过 API 首选，跳过 TTL 内已有缓存的主机，按主机去重，最多 [config] 限制的条数。
     */
    fun planProbes(
        candidates: List<CdnCandidate>,
        cached: List<CdnProbeRecord>,
        context: CdnSelectionContext,
        config: CdnSelectionConfig = CdnSelectionConfig(),
    ): List<CdnCandidate> {
        if (!shouldProbe(context)) return emptyList()
        val apiOrdered = apiOrder(candidates)
        if (apiOrdered.size <= 1) return emptyList()
        val freshHosts = cached
            .filter { isFresh(it, context.network, context.nowMs, config.cacheTtlMs) }
            .mapTo(HashSet()) { it.host }
        return apiOrdered
            .drop(1)
            .filter { it.host !in freshHosts }
            .distinctBy { it.host }
            .take(config.maxProbeCandidates.coerceAtLeast(0))
    }

    /** 本轮探测截止时间。 */
    fun probeDeadlineMs(startedAtMs: Long, config: CdnSelectionConfig = CdnSelectionConfig()): Long =
        startedAtMs + config.probeBudgetMs

    fun remainingBudgetMs(deadlineMs: Long, nowMs: Long): Long =
        (deadlineMs - nowMs).coerceAtLeast(0L)

    fun isBudgetExhausted(deadlineMs: Long, nowMs: Long): Boolean =
        nowMs >= deadlineMs

    /** 按 API 原始顺序排列（[CdnCandidate.order] 升序，稳定）。 */
    fun apiOrder(candidates: List<CdnCandidate>): List<CdnCandidate> =
        candidates.sortedBy { it.order }

    /** 首帧起播固定使用 API 首选顺序；探测在后台进行，结果只影响后续切档或重建 MediaSource。 */
    fun firstFrameOrder(candidates: List<CdnCandidate>): List<CdnCandidate> = apiOrder(candidates)

    /**
     * 当前候选失败后的下一个候选；超过列表末尾返回 null，由调用方恢复 API 原顺序或上报错误。
     */
    fun nextCandidate(ordered: List<CdnCandidate>, failedUrl: String): CdnCandidate? {
        val index = ordered.indexOfFirst { it.url == failedUrl }
        if (index < 0) return null
        return ordered.getOrNull(index + 1)
    }

    /** 探测记录是否在 (host, network) 键与 TTL 内有效。 */
    fun isFresh(
        record: CdnProbeRecord,
        network: NetworkClass,
        nowMs: Long,
        ttlMs: Long = CdnSelectionConfig.DEFAULT_CACHE_TTL_MS,
    ): Boolean {
        if (record.timedOut) return false
        if (record.network != network) return false
        if (record.measuredAtMs > nowMs) return false
        return nowMs - record.measuredAtMs <= ttlMs
    }

    /** playurl 签名是否已超过有效期（约 120 分钟）。 */
    fun isSignedUrlExpired(
        playUrlFetchedAtMs: Long,
        nowMs: Long,
        config: CdnSelectionConfig = CdnSelectionConfig(),
    ): Boolean = nowMs - playUrlFetchedAtMs >= config.signedUrlValidityMs

    /** 同一主机、同一网络取最新一条有效记录。 */
    fun latestFreshRecords(
        cached: List<CdnProbeRecord>,
        network: NetworkClass,
        nowMs: Long,
        ttlMs: Long = CdnSelectionConfig.DEFAULT_CACHE_TTL_MS,
    ): Map<String, CdnProbeRecord> {
        val result = HashMap<String, CdnProbeRecord>()
        for (record in cached) {
            if (!isFresh(record, network, nowMs, ttlMs)) continue
            val existing = result[record.host]
            if (existing == null || record.measuredAtMs >= existing.measuredAtMs) {
                result[record.host] = record
            }
        }
        return result
    }
}

/**
 * 默认 CDN 候选选择器。
 *
 * 排序规则：
 * - 关闭优选或蜂窝网络：直接返回 API 顺序；
 * - 有效缓存内可达候选优先于未知候选，未知优先于不可达候选；
 * - 可达候选按延迟升序、吞吐降序排序，同类保持 API 原始顺序；
 * - 任何排序都只重排输入候选，不新增、不修改 URL。
 */
class DefaultCdnCandidateSelector(
    private val config: CdnSelectionConfig = CdnSelectionConfig(),
) : CdnCandidateSelector {
    override fun order(
        candidates: List<CdnCandidate>,
        cached: List<CdnProbeRecord>,
        context: CdnSelectionContext,
    ): List<CdnCandidate> {
        if (candidates.isEmpty()) return emptyList()
        if (!context.enabled || context.network == NetworkClass.Cellular) {
            return CdnProbePolicy.apiOrder(candidates)
        }
        val records = CdnProbePolicy.latestFreshRecords(
            cached = cached,
            network = context.network,
            nowMs = context.nowMs,
            ttlMs = config.cacheTtlMs,
        )
        return candidates.withIndex().sortedWith { a, b ->
            compareCandidates(a, b, records)
        }.map { it.value }
    }

    private fun compareCandidates(
        a: IndexedValue<CdnCandidate>,
        b: IndexedValue<CdnCandidate>,
        records: Map<String, CdnProbeRecord>,
    ): Int {
        val recordA = records[a.value.host]
        val recordB = records[b.value.host]
        val rankA = rankOf(recordA)
        val rankB = rankOf(recordB)
        if (rankA != rankB) return rankA.compareTo(rankB)
        if (rankA == RANK_REACHABLE) {
            val latencyA = recordA?.latencyMs ?: Long.MAX_VALUE
            val latencyB = recordB?.latencyMs ?: Long.MAX_VALUE
            if (latencyA != latencyB) return latencyA.compareTo(latencyB)
            val throughputA = recordA?.bytesPerSec ?: -1L
            val throughputB = recordB?.bytesPerSec ?: -1L
            if (throughputA != throughputB) return throughputB.compareTo(throughputA)
        }
        val orderCompare = a.value.order.compareTo(b.value.order)
        if (orderCompare != 0) return orderCompare
        return a.index.compareTo(b.index)
    }

    private fun rankOf(record: CdnProbeRecord?): Int = when {
        record == null || record.timedOut -> RANK_UNKNOWN
        record.ok -> RANK_REACHABLE
        else -> RANK_UNREACHABLE
    }

    private companion object {
        const val RANK_REACHABLE = 0
        const val RANK_UNKNOWN = 1
        const val RANK_UNREACHABLE = 2
    }
}

/**
 * (host, network) 键的探测结果缓存，TTL 10 分钟；不保存完整 URL。
 */
class CdnProbeCache(
    private val config: CdnSelectionConfig = CdnSelectionConfig(),
) {
    private val records = LinkedHashMap<Pair<String, NetworkClass>, CdnProbeRecord>()

    @Synchronized
    fun put(record: CdnProbeRecord) {
        if (record.timedOut) return
        val key = record.host to record.network
        val existing = records[key]
        if (existing == null || record.measuredAtMs >= existing.measuredAtMs) {
            records[key] = record
        }
    }

    @Synchronized
    fun get(host: String, network: NetworkClass, nowMs: Long): CdnProbeRecord? {
        val record = records[host to network] ?: return null
        if (!CdnProbePolicy.isFresh(record, network, nowMs, config.cacheTtlMs)) return null
        return record
    }

    @Synchronized
    fun snapshot(nowMs: Long): List<CdnProbeRecord> {
        records.entries.removeIf { (_, record) ->
            record.measuredAtMs > nowMs || nowMs - record.measuredAtMs > config.cacheTtlMs
        }
        return records.values.toList()
    }

    @Synchronized
    fun clear() {
        records.clear()
    }
}

/**
 * 从 playurl 的 baseUrl/backupUrl 构造候选：去重、只收 https、保留完整 URL 与签名参数。
 */
object CdnCandidates {
    fun fromPlayUrls(baseUrl: String, backupUrls: List<String>): List<CdnCandidate> {
        val urls = (listOf(baseUrl) + backupUrls)
            .filter { it.isNotBlank() && it.startsWith("https://", ignoreCase = true) }
            .distinct()
        return urls.mapIndexed { index, url ->
            val host = hostOf(url) ?: return@mapIndexed null
            CdnCandidate(
                url = url,
                host = host,
                origin = if (index == 0) CdnOrigin.Primary else CdnOrigin.Backup,
                order = index,
            )
        }.filterNotNull()
    }

    private fun hostOf(url: String): String? = try {
        URI(url).host?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}
