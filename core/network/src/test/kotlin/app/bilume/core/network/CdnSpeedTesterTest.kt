package app.bilume.core.network

import app.bilume.core.player.CdnCandidate
import app.bilume.core.player.CdnOrigin
import app.bilume.core.player.CdnProbeCache
import app.bilume.core.player.CdnSelectionContext
import app.bilume.core.player.CdnSelectionConfig
import app.bilume.core.player.NetworkClass
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CdnSpeedTesterTest {

    @Test
    fun `probe records latency and throughput from ranged response`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody(Buffer().write(ByteArray(2_048) { 1 })),
        )
        server.start()
        val client = CdnClient()
        try {
            val tester = CdnSpeedTester(
                cdnClient = client,
                clockMs = { 1_000L },
                sampleBytes = 2_048L,
                config = CdnSelectionConfig(probeBudgetMs = 2_000L),
            )
            val url = server.url("/video.m4s?sign=abc").toString()
            val record = tester.probe(CdnCandidate(url, "127.0.0.1", CdnOrigin.Primary, 0), NetworkClass.Wifi)

            assertTrue(record.ok)
            assertEquals("127.0.0.1", record.host)
            assertEquals(NetworkClass.Wifi, record.network)
            assertTrue((record.bytesPerSec ?: 0L) > 0L)
            val request = server.takeRequest()
            assertEquals("bytes=0-2047", request.getHeader("Range"))
        } finally {
            client.close()
            server.shutdown()
        }
    }

    @Test
    fun `probe maps http error to failed record`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(403))
        server.start()
        val client = CdnClient()
        try {
            val record = CdnSpeedTester(client, clockMs = { 500L }).probe(
                CdnCandidate(server.url("/denied").toString(), "127.0.0.1", CdnOrigin.Backup, 1),
                NetworkClass.Ethernet,
            )
            assertFalse(record.ok)
            assertEquals(500L, record.measuredAtMs)
            assertEquals(NetworkClass.Ethernet, record.network)
        } finally {
            client.close()
            server.shutdown()
        }
    }

    @Test
    fun `probeAll skips disabled and cellular contexts without requests`() = runTest {
        val server = MockWebServer()
        server.start()
        val client = CdnClient()
        try {
            val tester = CdnSpeedTester(client, clockMs = { 1_000L })
            val candidate = CdnCandidate(server.url("/a").toString(), "127.0.0.1", CdnOrigin.Primary, 0)

            val disabled = tester.probeAll(
                listOf(candidate),
                CdnSelectionContext(enabled = false, network = NetworkClass.Wifi, nowMs = 1_000L),
            )
            val cellular = tester.probeAll(
                listOf(candidate),
                CdnSelectionContext(enabled = true, network = NetworkClass.Cellular, nowMs = 1_000L),
            )

            assertTrue(disabled.isEmpty())
            assertTrue(cellular.isEmpty())
            assertEquals(0, server.requestCount)
        } finally {
            client.close()
            server.shutdown()
        }
    }

    @Test
    fun `probeAll returns timeout record within 800ms budget when response blocks and does not cache failure`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeadersDelay(3, TimeUnit.SECONDS)
                .setBody(Buffer().write(ByteArray(2_048) { 1 })),
        )
        server.start()
        val client = CdnClient()
        try {
            val tester = CdnSpeedTester(cdnClient = client, clockMs = { 1_000L })
            val cache = CdnProbeCache()
            val startedAt = System.currentTimeMillis()
            val records = tester.probeAll(
                listOf(CdnCandidate(server.url("/slow").toString(), "127.0.0.1", CdnOrigin.Backup, 0)),
                CdnSelectionContext(enabled = true, network = NetworkClass.Wifi, nowMs = 1_000L),
            )
            val elapsed = System.currentTimeMillis() - startedAt

            assertEquals(1, records.size)
            val record = records.single()
            assertFalse(record.ok)
            assertTrue(record.timedOut)
            assertFalse(record.host.isBlank())
            records.forEach(cache::put)
            assertTrue(cache.snapshot(1_000L).isEmpty())
            assertTrue(elapsed in 700L..2_000L, "expected timeout near 800ms budget, elapsed=$elapsed")
        } finally {
            client.close()
            server.shutdown()
        }
    }

    @Test
    fun `probe timeout covers blocking body reads`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody(Buffer().write(ByteArray(2_048) { 1 }))
                .setBodyDelay(2, TimeUnit.SECONDS),
        )
        server.start()
        val client = CdnClient()
        try {
            val tester = CdnSpeedTester(cdnClient = client, clockMs = { 1_000L })
            val startedAt = System.currentTimeMillis()
            val record = tester.probe(
                CdnCandidate(server.url("/slow-body").toString(), "127.0.0.1", CdnOrigin.Backup, 0),
                NetworkClass.Wifi,
                timeoutMs = 200L,
            )
            val elapsed = System.currentTimeMillis() - startedAt

            assertFalse(record.ok)
            assertTrue(record.timedOut)
            assertTrue(elapsed < 1_500L, "expected timeout near 200ms budget, elapsed=$elapsed")
        } finally {
            client.close()
            server.shutdown()
        }
    }

    @Test
    fun `probeAll probes enabled wifi candidates`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(206).setBody("0123456789"))
        server.start()
        val client = CdnClient()
        try {
            val tester = CdnSpeedTester(client, clockMs = { 1_000L }, sampleBytes = 10L)
            val records = tester.probeAll(
                listOf(CdnCandidate(server.url("/b").toString(), "127.0.0.1", CdnOrigin.Backup, 0)),
                CdnSelectionContext(enabled = true, network = NetworkClass.Wifi, nowMs = 1_000L),
            )
            assertEquals(1, records.size)
            assertTrue(records.single().ok)
            assertEquals(1, server.requestCount)
        } finally {
            client.close()
            server.shutdown()
        }
    }
}
