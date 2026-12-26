package app.bilume.core.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 首次起播的 CDN 候选排序：仅在 WiFi/Ethernet、存在候选且 probe cache 尚未覆盖待探测线路时，
 * 等待 [probeProvider] 最多 [waitTimeoutMs] 后按合并结果排序；其余情况立即排序。
 *
 * [probeProvider] 应绑定到独立作用域中已启动的探测，使等待超时不会取消探测本身；
 * 探测完成结果应写入缓存供后续选择使用。超时或探测异常时回退到已有缓存排序。
 */
suspend fun awaitCdnSelection(
    candidates: List<CdnCandidate>,
    cached: List<CdnProbeRecord>,
    context: CdnSelectionContext,
    probeProvider: (suspend () -> List<CdnProbeRecord>)?,
    clockMs: () -> Long = { context.nowMs },
    config: CdnSelectionConfig = CdnSelectionConfig(),
    selector: CdnCandidateSelector = DefaultCdnCandidateSelector(config),
    waitTimeoutMs: Long = CdnProbePolicy.DEFAULT_PROBE_WAIT_MS,
): List<CdnCandidate> {
    if (candidates.isEmpty()) return emptyList()
    val beforeWait = context.copy(nowMs = clockMs())
    if (probeProvider == null || !CdnProbePolicy.shouldAwaitProbe(candidates, cached, beforeWait, config)) {
        return selector.order(candidates, cached, beforeWait)
    }
    val probed = try {
        withTimeoutOrNull(waitTimeoutMs.coerceAtLeast(0L)) { probeProvider() }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }
    val afterWait = context.copy(nowMs = clockMs())
    val probedRecords = probed.orEmpty().filterNot { it.timedOut }
    val effective = if (probedRecords.isEmpty()) cached else cached + probedRecords
    return selector.order(candidates, effective, afterWait)
}
