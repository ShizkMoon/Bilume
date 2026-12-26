package app.bilume.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CdnSelectionTest {

    private val selector = DefaultCdnCandidateSelector()

    @Test
    fun `disabled cdn selection keeps api order`() {
        val candidates = listOf(
            candidate("https://a.example.com/v.m4s", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://b.example.com/v.m4s", "b.example.com", CdnOrigin.Backup, 1),
            candidate("https://c.example.com/v.m4s", "c.example.com", CdnOrigin.Backup, 2),
        )
        val cached = listOf(
            record("c.example.com", NetworkClass.Wifi, ok = true, latencyMs = 10L, measuredAtMs = 1_000L),
        )

        val ordered = selector.order(
            candidates,
            cached,
            CdnSelectionContext(enabled = false, network = NetworkClass.Wifi, nowMs = 2_000L),
        )

        assertEquals(listOf("a.example.com", "b.example.com", "c.example.com"), ordered.map { it.host })
        assertEquals(
            listOf("a.example.com", "b.example.com", "c.example.com"),
            CdnProbePolicy.firstFrameOrder(candidates.reversed()).map { it.host },
        )
    }

    @Test
    fun `cellular never reorders and never probes regardless of enabled flag`() {
        val candidates = listOf(
            candidate("https://a.example.com/v.m4s", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://b.example.com/v.m4s", "b.example.com", CdnOrigin.Backup, 1),
        )
        val cached = listOf(
            record("b.example.com", NetworkClass.Cellular, ok = true, latencyMs = 5L, measuredAtMs = 1_000L),
            record("a.example.com", NetworkClass.Cellular, ok = false, latencyMs = null, measuredAtMs = 1_000L),
        )
        val context = CdnSelectionContext(enabled = true, network = NetworkClass.Cellular, nowMs = 2_000L)

        val ordered = selector.order(candidates, cached, context)

        assertEquals(listOf("a.example.com", "b.example.com"), ordered.map { it.host })
        assertFalse(CdnProbePolicy.shouldProbe(enabled = true, network = NetworkClass.Cellular))
        assertFalse(CdnProbePolicy.shouldProbe(context))
        assertTrue(CdnProbePolicy.shouldProbe(enabled = true, network = NetworkClass.Wifi))
        assertTrue(CdnProbePolicy.shouldProbe(enabled = true, network = NetworkClass.Ethernet))
        assertFalse(CdnProbePolicy.shouldProbe(enabled = true, network = NetworkClass.Unknown))
        assertFalse(CdnProbePolicy.shouldProbe(enabled = false, network = NetworkClass.Wifi))
        assertTrue(CdnProbePolicy.planProbes(candidates, cached, context).isEmpty())
    }

    @Test
    fun `reachable candidates rank before unknown and failed using latency then throughput then api order`() {
        val candidates = listOf(
            candidate("https://a.example.com/v.m4s", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://b.example.com/v.m4s", "b.example.com", CdnOrigin.Backup, 1),
            candidate("https://c.example.com/v.m4s", "c.example.com", CdnOrigin.Backup, 2),
            candidate("https://d.example.com/v.m4s", "d.example.com", CdnOrigin.Backup, 3),
            candidate("https://e.example.com/v.m4s", "e.example.com", CdnOrigin.Backup, 4),
            candidate("https://f.example.com/v.m4s", "f.example.com", CdnOrigin.Backup, 5),
        )
        val cached = listOf(
            record("a.example.com", NetworkClass.Wifi, ok = true, latencyMs = 40L, bytesPerSec = 1_000_000L, measuredAtMs = 1_000L),
            record("b.example.com", NetworkClass.Wifi, ok = false, latencyMs = null, measuredAtMs = 1_000L),
            record("c.example.com", NetworkClass.Wifi, ok = true, latencyMs = 20L, bytesPerSec = 500_000L, measuredAtMs = 1_000L),
            record("d.example.com", NetworkClass.Wifi, ok = true, latencyMs = 40L, bytesPerSec = 2_000_000L, measuredAtMs = 1_000L),
        )
        val context = CdnSelectionContext(enabled = true, network = NetworkClass.Wifi, nowMs = 2_000L)

        val ordered = selector.order(candidates, cached, context)

        // reachable: c(20ms), d(40ms, 2MB/s), a(40ms, 1MB/s); unknown: e, f in api order; failed: b
        assertEquals(
            listOf("c.example.com", "d.example.com", "a.example.com", "e.example.com", "f.example.com", "b.example.com"),
            ordered.map { it.host },
        )
        // 只重排已有候选，URL 原样保留
        assertEquals(candidates.map { it.url }.toSet(), ordered.map { it.url }.toSet())
        assertEquals(candidates.size, ordered.size)
        ordered.forEach { item -> assertTrue(candidates.any { it === item }) }
    }

    @Test
    fun `unknown cached state keeps api order`() {
        val candidates = listOf(
            candidate("https://a.example.com/v.m4s", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://b.example.com/v.m4s", "b.example.com", CdnOrigin.Backup, 1),
            candidate("https://c.example.com/v.m4s", "c.example.com", CdnOrigin.Backup, 2),
        )

        val ordered = selector.order(
            candidates,
            emptyList(),
            CdnSelectionContext(enabled = true, network = NetworkClass.Wifi, nowMs = 2_000L),
        )

        assertEquals(listOf("a.example.com", "b.example.com", "c.example.com"), ordered.map { it.host })
    }

    @Test
    fun `same host record applies to every candidate on that host and api order is stable`() {
        val candidates = listOf(
            candidate("https://a.example.com/one.m4s?x=1", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://a.example.com/two.m4s?x=2", "a.example.com", CdnOrigin.Backup, 1),
            candidate("https://b.example.com/one.m4s", "b.example.com", CdnOrigin.Backup, 2),
        )
        val cached = listOf(
            record("a.example.com", NetworkClass.Wifi, ok = true, latencyMs = 15L, measuredAtMs = 1_000L),
        )

        val ordered = selector.order(
            candidates,
            cached,
            CdnSelectionContext(enabled = true, network = NetworkClass.Wifi, nowMs = 2_000L),
        )

        assertEquals(
            listOf(
                "https://a.example.com/one.m4s?x=1",
                "https://a.example.com/two.m4s?x=2",
                "https://b.example.com/one.m4s",
            ),
            ordered.map { it.url },
        )
    }

    @Test
    fun `expired or wrong network records are ignored and ttl is ten minutes`() {
        val candidates = listOf(
            candidate("https://a.example.com/v.m4s", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://b.example.com/v.m4s", "b.example.com", CdnOrigin.Backup, 1),
        )
        val now = 10_000_000L
        val cached = listOf(
            record("b.example.com", NetworkClass.Wifi, ok = true, latencyMs = 5L, measuredAtMs = now - CdnSelectionConfig.DEFAULT_CACHE_TTL_MS - 1L),
            record("a.example.com", NetworkClass.Ethernet, ok = true, latencyMs = 5L, measuredAtMs = now),
        )

        val ordered = selector.order(
            candidates,
            cached,
            CdnSelectionContext(enabled = true, network = NetworkClass.Wifi, nowMs = now),
        )

        assertEquals(listOf("a.example.com", "b.example.com"), ordered.map { it.host })
        assertEquals(600_000L, CdnSelectionConfig.DEFAULT_CACHE_TTL_MS)
    }

    @Test
    fun `record exactly at ttl boundary is still fresh and latest record wins`() {
        val now = 10_000_000L
        val fresh = record("b.example.com", NetworkClass.Wifi, ok = true, latencyMs = 5L, measuredAtMs = now - CdnSelectionConfig.DEFAULT_CACHE_TTL_MS)
        val stale = record("b.example.com", NetworkClass.Wifi, ok = false, latencyMs = null, measuredAtMs = now - CdnSelectionConfig.DEFAULT_CACHE_TTL_MS - 500L)
        val candidates = listOf(
            candidate("https://a.example.com/v.m4s", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://b.example.com/v.m4s", "b.example.com", CdnOrigin.Backup, 1),
        )

        val ordered = selector.order(
            candidates,
            listOf(stale, fresh),
            CdnSelectionContext(enabled = true, network = NetworkClass.Wifi, nowMs = now),
        )

        assertEquals(listOf("b.example.com", "a.example.com"), ordered.map { it.host })
        assertTrue(CdnProbePolicy.isFresh(fresh, NetworkClass.Wifi, now, CdnSelectionConfig.DEFAULT_CACHE_TTL_MS))
        assertFalse(CdnProbePolicy.isFresh(stale, NetworkClass.Wifi, now, CdnSelectionConfig.DEFAULT_CACHE_TTL_MS))
    }

    @Test
    fun `probe plan skips primary, cached hosts and limits to two backups per host`() {
        val candidates = listOf(
            candidate("https://a.example.com/0.m4s", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://b.example.com/1.m4s", "b.example.com", CdnOrigin.Backup, 1),
            candidate("https://b.example.com/1b.m4s", "b.example.com", CdnOrigin.Backup, 2),
            candidate("https://c.example.com/2.m4s", "c.example.com", CdnOrigin.Backup, 3),
            candidate("https://d.example.com/3.m4s", "d.example.com", CdnOrigin.Backup, 4),
        )
        val cached = listOf(
            record("c.example.com", NetworkClass.Wifi, ok = true, latencyMs = 12L, measuredAtMs = 5_000L),
        )
        val context = CdnSelectionContext(enabled = true, network = NetworkClass.Wifi, nowMs = 6_000L)

        val planned = CdnProbePolicy.planProbes(candidates, cached, context)

        assertEquals(listOf("b.example.com", "d.example.com"), planned.map { it.host })
        assertTrue(planned.none { it.host == "a.example.com" })
        assertEquals(2, CdnSelectionConfig.DEFAULT_MAX_PROBE_CANDIDATES)
    }

    @Test
    fun `probe budget is 800ms and reports exhaustion at deadline`() {
        val startedAt = 1_000L
        val deadline = CdnProbePolicy.probeDeadlineMs(startedAt)

        assertEquals(1_800L, deadline)
        assertEquals(800L, CdnSelectionConfig.DEFAULT_PROBE_BUDGET_MS)
        assertEquals(300L, CdnProbePolicy.remainingBudgetMs(deadline, 1_500L))
        assertFalse(CdnProbePolicy.isBudgetExhausted(deadline, 1_799L))
        assertTrue(CdnProbePolicy.isBudgetExhausted(deadline, 1_800L))
        assertEquals(0L, CdnProbePolicy.remainingBudgetMs(deadline, 2_000L))
    }

    @Test
    fun `failure fallback walks ordered candidates once and signature validity is 120 minutes`() {
        val ordered = listOf(
            candidate("https://c.example.com/v.m4s", "c.example.com", CdnOrigin.Backup, 2),
            candidate("https://a.example.com/v.m4s", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://b.example.com/v.m4s", "b.example.com", CdnOrigin.Backup, 1),
        )

        assertEquals("https://a.example.com/v.m4s", CdnProbePolicy.nextCandidate(ordered, ordered[0].url)?.url)
        assertEquals("https://b.example.com/v.m4s", CdnProbePolicy.nextCandidate(ordered, ordered[1].url)?.url)
        assertNull(CdnProbePolicy.nextCandidate(ordered, ordered[2].url))
        assertNull(CdnProbePolicy.nextCandidate(ordered, "https://missing.example.com/v.m4s"))
        assertEquals(
            listOf("a.example.com", "b.example.com", "c.example.com"),
            CdnProbePolicy.apiOrder(ordered).map { it.host },
        )

        val fetchedAt = 50_000L
        assertEquals(7_200_000L, CdnSelectionConfig.DEFAULT_SIGNED_URL_VALIDITY_MS)
        assertFalse(CdnProbePolicy.isSignedUrlExpired(fetchedAt, fetchedAt + 7_199_999L))
        assertTrue(CdnProbePolicy.isSignedUrlExpired(fetchedAt, fetchedAt + 7_200_000L))
    }

    @Test
    fun `probe cache keys by host and network with ten minute ttl`() {
        val cache = CdnProbeCache()
        val wifiRecord = record("a.example.com", NetworkClass.Wifi, ok = true, latencyMs = 30L, measuredAtMs = 1_000L)
        val newer = wifiRecord.copy(latencyMs = 22L, measuredAtMs = 2_000L)

        cache.put(wifiRecord)
        cache.put(newer)
        cache.put(wifiRecord)

        assertEquals(newer, cache.get("a.example.com", NetworkClass.Wifi, 3_000L))
        assertNull(cache.get("a.example.com", NetworkClass.Cellular, 3_000L))
        assertNull(cache.get("b.example.com", NetworkClass.Wifi, 3_000L))
        assertNull(cache.get("a.example.com", NetworkClass.Wifi, 2_000L + 600_001L))
        assertEquals(listOf(newer), cache.snapshot(3_000L))
        assertTrue(cache.snapshot(2_000L + 600_001L).isEmpty())
    }

    @Test
    fun `timed out records are not cached and rank as unknown`() {
        val cache = CdnProbeCache()
        val reachable = record("a.example.com", NetworkClass.Wifi, ok = true, latencyMs = 100L, measuredAtMs = 900L)
        val timedOut = record(
            "b.example.com",
            NetworkClass.Wifi,
            ok = false,
            latencyMs = null,
            measuredAtMs = 1_000L,
            timedOut = true,
        )
        val failed = record("c.example.com", NetworkClass.Wifi, ok = false, latencyMs = null, measuredAtMs = 1_000L)

        cache.put(reachable)
        cache.put(timedOut)

        assertEquals(reachable, cache.get("a.example.com", NetworkClass.Wifi, 2_000L))
        assertNull(cache.get("b.example.com", NetworkClass.Wifi, 2_000L))
        assertEquals(listOf(reachable), cache.snapshot(2_000L))
        assertFalse(CdnProbePolicy.isFresh(timedOut, NetworkClass.Wifi, 2_000L))

        val candidates = listOf(
            candidate("https://a.example.com/v.m4s", "a.example.com", CdnOrigin.Primary, 0),
            candidate("https://b.example.com/v.m4s", "b.example.com", CdnOrigin.Backup, 1),
            candidate("https://c.example.com/v.m4s", "c.example.com", CdnOrigin.Backup, 2),
        )
        val ordered = selector.order(
            candidates,
            listOf(timedOut, failed, reachable),
            CdnSelectionContext(enabled = true, network = NetworkClass.Wifi, nowMs = 2_000L),
        )

        assertEquals(listOf("a.example.com", "b.example.com", "c.example.com"), ordered.map { it.host })
    }

    @Test
    fun `candidates from play urls keep exact signed urls and drop non https duplicates`() {
        val base = "https://upos-sz.bilivideo.com/v.m4s?e=123&uipk=5&nbs=1"
        val backup = "https://upos-hz.bilivideo.com/v.m4s?e=123&uipk=5&nbs=1"

        val candidates = CdnCandidates.fromPlayUrls(
            baseUrl = base,
            backupUrls = listOf("", backup, "http://upos.bilivideo.com/v.m4s", base),
        )

        assertEquals(
            listOf(
                CdnCandidate(base, "upos-sz.bilivideo.com", CdnOrigin.Primary, 0),
                CdnCandidate(backup, "upos-hz.bilivideo.com", CdnOrigin.Backup, 1),
            ),
            candidates,
        )
    }

    private fun candidate(url: String, host: String, origin: CdnOrigin, order: Int): CdnCandidate =
        CdnCandidate(url = url, host = host, origin = origin, order = order)

    private fun record(
        host: String,
        network: NetworkClass,
        ok: Boolean,
        latencyMs: Long?,
        measuredAtMs: Long,
        bytesPerSec: Long? = null,
        timedOut: Boolean = false,
    ): CdnProbeRecord = CdnProbeRecord(
        host = host,
        network = network,
        ok = ok,
        latencyMs = latencyMs,
        bytesPerSec = bytesPerSec,
        measuredAtMs = measuredAtMs,
        timedOut = timedOut,
    )
}
