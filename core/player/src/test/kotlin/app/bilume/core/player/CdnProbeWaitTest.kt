package app.bilume.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class CdnProbeWaitTest {

    private val candidates = listOf(
        candidate("https://primary.example/v.m4s", "primary.example", CdnOrigin.Primary, 0),
        candidate("https://fast.example/v.m4s", "fast.example", CdnOrigin.Backup, 1),
    )

    @Test
    fun `wifi cache miss waits for 100ms probe and uses new order`() = runTest {
        val start = testScheduler.currentTime
        val ordered = awaitCdnSelection(
            candidates = candidates,
            cached = emptyList(),
            context = context(NetworkClass.Wifi),
            probeProvider = {
                delay(100L)
                listOf(
                    record(
                        host = "fast.example",
                        network = NetworkClass.Wifi,
                        ok = true,
                        latencyMs = 10L,
                        measuredAtMs = 1_000L + testScheduler.currentTime,
                    ),
                )
            },
            clockMs = { 1_000L + testScheduler.currentTime },
        )

        assertEquals(100L, testScheduler.currentTime - start)
        assertEquals(listOf("fast.example", "primary.example"), ordered.map { it.host })
    }

    @Test
    fun `ethernet cache miss waits for probe result`() = runTest {
        val start = testScheduler.currentTime
        val ordered = awaitCdnSelection(
            candidates = candidates,
            cached = emptyList(),
            context = context(NetworkClass.Ethernet),
            probeProvider = {
                delay(80L)
                listOf(
                    record(
                        host = "fast.example",
                        network = NetworkClass.Ethernet,
                        ok = true,
                        latencyMs = 12L,
                        measuredAtMs = 1_000L + testScheduler.currentTime,
                    ),
                )
            },
            clockMs = { 1_000L + testScheduler.currentTime },
        )

        assertEquals(80L, testScheduler.currentTime - start)
        assertEquals(listOf("fast.example", "primary.example"), ordered.map { it.host })
    }

    @Test
    fun `wifi probe that takes 5s falls back to default order after about 500ms`() = runTest {
        val start = testScheduler.currentTime
        val ordered = awaitCdnSelection(
            candidates = candidates,
            cached = emptyList(),
            context = context(NetworkClass.Wifi),
            probeProvider = {
                delay(5_000L)
                listOf(
                    record(
                        host = "fast.example",
                        network = NetworkClass.Wifi,
                        ok = true,
                        latencyMs = 10L,
                        measuredAtMs = 1_000L + testScheduler.currentTime,
                    ),
                )
            },
            clockMs = { 1_000L + testScheduler.currentTime },
        )

        val elapsed = testScheduler.currentTime - start
        assertTrue(elapsed in 450L..550L, "elapsed=$elapsed")
        assertEquals(listOf("primary.example", "fast.example"), ordered.map { it.host })
    }

    @Test
    fun `non wifi networks return immediately without invoking probe`() = runTest {
        var probeCalls = 0
        for (network in listOf(NetworkClass.Cellular, NetworkClass.Unknown)) {
            val start = testScheduler.currentTime
            val ordered = awaitCdnSelection(
                candidates = candidates,
                cached = emptyList(),
                context = context(network),
                probeProvider = {
                    probeCalls++
                    delay(5_000L)
                    emptyList()
                },
                clockMs = { 1_000L + testScheduler.currentTime },
            )

            assertEquals(0L, testScheduler.currentTime - start)
            assertEquals(listOf("primary.example", "fast.example"), ordered.map { it.host })
        }
        assertEquals(0, probeCalls)
    }

    @Test
    fun `cache hit returns immediately without waiting for probe`() = runTest {
        var probeCalls = 0
        val cached = listOf(
            record(
                host = "fast.example",
                network = NetworkClass.Wifi,
                ok = true,
                latencyMs = 10L,
                measuredAtMs = 900L,
            ),
        )
        val start = testScheduler.currentTime
        val ordered = awaitCdnSelection(
            candidates = candidates,
            cached = cached,
            context = context(NetworkClass.Wifi),
            probeProvider = {
                probeCalls++
                delay(5_000L)
                emptyList()
            },
            clockMs = { 1_000L + testScheduler.currentTime },
        )

        assertEquals(0L, testScheduler.currentTime - start)
        assertEquals(0, probeCalls)
        assertEquals(listOf("fast.example", "primary.example"), ordered.map { it.host })
    }

    @Test
    fun `missing probe provider returns immediately`() = runTest {
        val start = testScheduler.currentTime
        val ordered = awaitCdnSelection(
            candidates = candidates,
            cached = emptyList(),
            context = context(NetworkClass.Wifi),
            probeProvider = null,
            clockMs = { 1_000L + testScheduler.currentTime },
        )

        assertEquals(0L, testScheduler.currentTime - start)
        assertEquals(listOf("primary.example", "fast.example"), ordered.map { it.host })
    }

    @Test
    fun `probe exception falls back without crashing`() = runTest {
        val start = testScheduler.currentTime
        val ordered = awaitCdnSelection(
            candidates = candidates,
            cached = emptyList(),
            context = context(NetworkClass.Wifi),
            probeProvider = { throw IllegalStateException("probe failed") },
            clockMs = { 1_000L + testScheduler.currentTime },
        )

        assertEquals(0L, testScheduler.currentTime - start)
        assertEquals(listOf("primary.example", "fast.example"), ordered.map { it.host })
    }

    private fun context(network: NetworkClass): CdnSelectionContext =
        CdnSelectionContext(enabled = true, network = network, nowMs = 1_000L)

    private fun candidate(url: String, host: String, origin: CdnOrigin, order: Int): CdnCandidate =
        CdnCandidate(url = url, host = host, origin = origin, order = order)

    private fun record(
        host: String,
        network: NetworkClass,
        ok: Boolean,
        latencyMs: Long?,
        measuredAtMs: Long,
        bytesPerSec: Long? = null,
    ): CdnProbeRecord = CdnProbeRecord(
        host = host,
        network = network,
        ok = ok,
        latencyMs = latencyMs,
        bytesPerSec = bytesPerSec,
        measuredAtMs = measuredAtMs,
    )
}
