package app.bilume.core.network

import app.bilume.core.player.CdnCandidate
import app.bilume.core.player.CdnProbePolicy
import app.bilume.core.player.CdnProbeRecord
import app.bilume.core.player.CdnSelectionContext
import app.bilume.core.player.CdnSelectionConfig
import app.bilume.core.player.NetworkClass
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request

/**
 * 用 CDN 候选的签名 URL 做小流量 Range GET 探测：记录响应延迟与吞吐，探测失败不抛异常。
 *
 * 蜂窝网络与关闭 CDN 优选时由 [CdnProbePolicy] 阻止探测；单次探测超时不会拖垮播放。
 */
class CdnSpeedTester(
    private val cdnClient: CdnClient,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val sampleBytes: Long = DEFAULT_SAMPLE_BYTES,
    private val config: CdnSelectionConfig = CdnSelectionConfig(),
) {
    fun probe(candidate: CdnCandidate, network: NetworkClass, timeoutMs: Long = config.probeBudgetMs): CdnProbeRecord {
        val startedAtMs = clockMs()
        val request = try {
            Request.Builder()
                .url(candidate.url)
                .header("Range", "bytes=0-${(sampleBytes - 1L).coerceAtLeast(0L)}")
                .build()
        } catch (_: IllegalArgumentException) {
            return failed(candidate.host, network, startedAtMs)
        }
        val budgetMs = timeoutMs.coerceAtLeast(1L)
        return try {
            val call = cdnClient.newCall(request)
            call.timeout().timeout(budgetMs, TimeUnit.MILLISECONDS)
            call.execute().use { response ->
                if (!response.isSuccessful) return failed(candidate.host, network, startedAtMs)
                val body = response.body ?: return failed(candidate.host, network, startedAtMs)
                val source = body.source()
                val buffer = okio.Buffer()
                var read = 0L
                while (read < sampleBytes) {
                    val chunk = source.read(buffer, sampleBytes - read)
                    if (chunk <= 0L) break
                    read += chunk
                }
                val elapsedMs = (clockMs() - startedAtMs).coerceAtLeast(1L)
                CdnProbeRecord(
                    host = candidate.host,
                    network = network,
                    ok = true,
                    latencyMs = elapsedMs,
                    bytesPerSec = if (read > 0L) read * 1000L / elapsedMs else null,
                    measuredAtMs = clockMs(),
                )
            }
        } catch (_: InterruptedIOException) {
            timedOut(candidate.host, network, clockMs())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: IOException) {
            failed(candidate.host, network, startedAtMs)
        } catch (_: RuntimeException) {
            failed(candidate.host, network, startedAtMs)
        }
    }

    /** 并行探测已由 [CdnProbePolicy.planProbes] 选出的候选，受总预算约束。 */
    suspend fun probeAll(
        candidates: List<CdnCandidate>,
        context: CdnSelectionContext,
    ): List<CdnProbeRecord> {
        if (!CdnProbePolicy.shouldProbe(context) || candidates.isEmpty()) return emptyList()
        val deadlineMs = CdnProbePolicy.probeDeadlineMs(context.nowMs, config)
        val remainingMs = (deadlineMs - clockMs()).coerceAtLeast(1L)
        return withContext(Dispatchers.IO) {
            coroutineScope {
                candidates.map { candidate ->
                    async {
                        withTimeoutOrNull(remainingMs) {
                            probe(candidate, context.network, remainingMs)
                        } ?: timedOut(candidate.host, context.network, clockMs())
                    }
                }.awaitAll()
            }
        }
    }

    private fun failed(host: String, network: NetworkClass, measuredAtMs: Long): CdnProbeRecord =
        CdnProbeRecord(
            host = host,
            network = network,
            ok = false,
            latencyMs = null,
            bytesPerSec = null,
            measuredAtMs = measuredAtMs,
        )

    private fun timedOut(host: String, network: NetworkClass, measuredAtMs: Long): CdnProbeRecord =
        CdnProbeRecord(
            host = host,
            network = network,
            ok = false,
            latencyMs = null,
            bytesPerSec = null,
            measuredAtMs = measuredAtMs,
            timedOut = true,
        )

    companion object {
        const val DEFAULT_SAMPLE_BYTES: Long = 64L * 1024L
    }
}
