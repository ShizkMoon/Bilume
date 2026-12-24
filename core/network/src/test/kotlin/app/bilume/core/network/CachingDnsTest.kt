package app.bilume.core.network

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class CachingDnsTest {
    private val addressA: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    private val addressB: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 2))

    private fun delegate(block: (String) -> List<InetAddress>): Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = block(hostname)
    }

    @Test
    fun `successful lookup is cached until success ttl expires`() {
        val now = AtomicLong(1_000L)
        val calls = AtomicInteger(0)
        val dns = CachingDns(
            delegate = delegate {
                calls.incrementAndGet()
                listOf(addressA)
            },
            successTtlMs = 30_000L,
            failureTtlMs = 5_000L,
            clockMs = { now.get() },
        )
        assertEquals(listOf(addressA), dns.lookup("api.bilibili.com"))
        assertEquals(1, calls.get())

        now.addAndGet(29_999L)
        assertEquals(listOf(addressA), dns.lookup("api.bilibili.com"))
        assertEquals(1, calls.get())

        now.addAndGet(1L)
        assertEquals(listOf(addressA), dns.lookup("api.bilibili.com"))
        assertEquals(2, calls.get())
    }

    @Test
    fun `failure is negatively cached with hostname and refreshed after failure ttl`() {
        val now = AtomicLong(0L)
        val calls = AtomicInteger(0)
        val dns = CachingDns(
            delegate = delegate {
                calls.incrementAndGet()
                throw UnknownHostException("underlying")
            },
            successTtlMs = 30_000L,
            failureTtlMs = 5_000L,
            clockMs = { now.get() },
        )
        val first = assertFailsWith<UnknownHostException> { dns.lookup("broken.bilibili.com") }
        assertEquals("broken.bilibili.com", first.message)
        assertEquals(1, calls.get())

        now.addAndGet(4_999L)
        val cached = assertFailsWith<UnknownHostException> { dns.lookup("broken.bilibili.com") }
        assertEquals("broken.bilibili.com", cached.message)
        assertEquals(1, calls.get())

        now.addAndGet(1L)
        assertFailsWith<UnknownHostException> { dns.lookup("broken.bilibili.com") }
        assertEquals(2, calls.get())
    }

    @Test
    fun `returned list is an immutable copy that preserves every address`() {
        val mutable = mutableListOf(addressA, addressB)
        val dns = CachingDns(delegate = delegate { mutable }, clockMs = { 0L })

        val first = dns.lookup("multi.bilibili.com")
        assertEquals(2, first.size)
        assertEquals(listOf(addressA, addressB), first)
        assertFailsWith<UnsupportedOperationException> { (first as MutableList<InetAddress>).add(addressA) }

        val second = dns.lookup("multi.bilibili.com")
        assertEquals(first, second)
        assertNotSame(first, second)
        assertFailsWith<UnsupportedOperationException> { (second as MutableList<InetAddress>).clear() }
        assertEquals(listOf(addressA, addressB), mutable)
    }

    @Test
    fun `concurrent lookups of one hostname call delegate once`() {
        val calls = AtomicInteger(0)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val dns = CachingDns(
            delegate = delegate {
                calls.incrementAndGet()
                entered.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
                listOf(addressA, addressB)
            },
            clockMs = { 0L },
        )
        val pool = Executors.newFixedThreadPool(8)
        try {
            val start = CountDownLatch(1)
            val futures = (1..8).map {
                pool.submit<List<InetAddress>> {
                    start.await(5, TimeUnit.SECONDS)
                    dns.lookup("singleflight.bilibili.com")
                }
            }
            start.countDown()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            // 给等待者时间加入 in-flight 再放行 leader。
            Thread.sleep(50L)
            release.countDown()
            for (future in futures) {
                assertEquals(listOf(addressA, addressB), future.get(5, TimeUnit.SECONDS))
            }
            assertEquals(1, calls.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `leader failure is shared with waiters as UnknownHostException preserving hostname`() {
        val calls = AtomicInteger(0)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val dns = CachingDns(
            delegate = delegate {
                calls.incrementAndGet()
                entered.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
                throw UnknownHostException("upstream-detail")
            },
            clockMs = { 0L },
        )
        val pool = Executors.newFixedThreadPool(2)
        try {
            val start = CountDownLatch(1)
            val leader = pool.submit<List<InetAddress>> {
                start.await(5, TimeUnit.SECONDS)
                dns.lookup("down.bilibili.com")
            }
            start.countDown()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val waiter = pool.submit<List<InetAddress>> { dns.lookup("down.bilibili.com") }
            Thread.sleep(50L)
            release.countDown()

            for (future in listOf(leader, waiter)) {
                val failure = assertFailsWith<ExecutionException> { future.get(5, TimeUnit.SECONDS) }
                val cause = failure.cause
                assertTrue(cause is UnknownHostException, "unexpected cause: $cause")
                assertEquals("down.bilibili.com", cause.message)
            }
            assertEquals(1, calls.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `invalidate drops stale in-flight result instead of writing new cache`() {
        val calls = AtomicInteger(0)
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val dns = CachingDns(
            delegate = delegate {
                when (calls.incrementAndGet()) {
                    1 -> {
                        firstEntered.countDown()
                        assertTrue(releaseFirst.await(5, TimeUnit.SECONDS))
                        listOf(addressA)
                    }
                    else -> listOf(addressB)
                }
            },
            clockMs = { 0L },
        )
        val pool = Executors.newSingleThreadExecutor()
        try {
            val stale = pool.submit<List<InetAddress>> { dns.lookup("stale.bilibili.com") }
            assertTrue(firstEntered.await(5, TimeUnit.SECONDS))

            dns.invalidate()
            assertEquals(listOf(addressB), dns.lookup("stale.bilibili.com"))
            assertEquals(2, calls.get())

            releaseFirst.countDown()
            assertEquals(listOf(addressA), stale.get(5, TimeUnit.SECONDS))
            assertEquals(listOf(addressB), dns.lookup("stale.bilibili.com"))
            assertEquals(2, calls.get(), "stale leader must not overwrite newer cache entry")
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `invalidate clears both positive and negative cache entries`() {
        val clock = AtomicLong(0L)
        val calls = AtomicInteger(0)
        var fail = false
        val dns = CachingDns(
            delegate = delegate {
                calls.incrementAndGet()
                if (fail) throw UnknownHostException("fail")
                listOf(addressA)
            },
            clockMs = { clock.get() },
        )
        assertEquals(listOf(addressA), dns.lookup("host.bilibili.com"))
        assertEquals(1, calls.get())
        dns.invalidate()
        assertEquals(listOf(addressA), dns.lookup("host.bilibili.com"))
        assertEquals(2, calls.get())

        fail = true
        dns.invalidate()
        assertFailsWith<UnknownHostException> { dns.lookup("host.bilibili.com") }
        assertEquals(3, calls.get())
        dns.invalidate()
        assertFailsWith<UnknownHostException> { dns.lookup("host.bilibili.com") }
        assertEquals(4, calls.get())
    }

    @Test
    fun `lru evicts least recently used hostname beyond capacity`() {
        val perHostCalls = mutableMapOf<String, Int>()
        val dns = CachingDns(
            delegate = delegate { host ->
                perHostCalls[host] = (perHostCalls[host] ?: 0) + 1
                when (host) {
                    "a.test" -> listOf(addressA)
                    else -> listOf(addressB)
                }
            },
            maxEntries = 2,
            clockMs = { 0L },
        )
        assertEquals(listOf(addressA), dns.lookup("a.test"))
        assertEquals(listOf(addressB), dns.lookup("b.test"))
        assertEquals(listOf(addressA), dns.lookup("a.test"))
        assertEquals(listOf(addressB), dns.lookup("c.test"))
        assertEquals(mapOf("a.test" to 1, "b.test" to 1, "c.test" to 1), perHostCalls)

        assertEquals(listOf(addressA), dns.lookup("a.test"))
        assertEquals(1, perHostCalls["a.test"])
        assertEquals(listOf(addressB), dns.lookup("b.test"))
        assertEquals(2, perHostCalls["b.test"])
    }

    @Test
    fun `blank hostname fails without invoking delegate`() {
        val calls = AtomicInteger(0)
        val dns = CachingDns(
            delegate = delegate {
                calls.incrementAndGet()
                listOf(addressA)
            },
            clockMs = { 0L },
        )
        assertFailsWith<UnknownHostException> { dns.lookup("  ") }
        assertEquals(0, calls.get())
    }

    @Test
    fun `protocol defaults match documented dns cache policy`() {
        assertEquals(30_000L, ProtocolConfig.DNS_SUCCESS_TTL_MS)
        assertEquals(5_000L, ProtocolConfig.DNS_FAILURE_TTL_MS)
        assertEquals(64, ProtocolConfig.DNS_MAX_ENTRIES)
    }
}
