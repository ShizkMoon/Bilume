package app.bilume.core.network

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicLong

/**
 * 带 TTL、负缓存与 single-flight 合并的 OkHttp DNS 缓存（纯 JVM）。
 *
 * - 成功结果缓存 [successTtlMs]，失败结果负缓存 [failureTtlMs]，容量上限 [maxEntries]（LRU）。
 * - 同一 hostname 的并发查找共享一次 [delegate] 调用；leader 失败时等待者收到同类型
 *   [UnknownHostException]（message 保留 hostname）。
 * - [invalidate] 清空正负缓存与 in-flight 表并递增 generation；旧 in-flight 晚到不会写回缓存。
 * - 返回不可变列表副本并保留全部地址，不破坏 OkHttp Happy Eyeballs。
 * - 线程安全；时钟可注入，便于测试 TTL 而不做真实等待。
 */
class CachingDns(
    private val delegate: Dns = Dns.SYSTEM,
    private val successTtlMs: Long = ProtocolConfig.DNS_SUCCESS_TTL_MS,
    private val failureTtlMs: Long = ProtocolConfig.DNS_FAILURE_TTL_MS,
    private val maxEntries: Int = ProtocolConfig.DNS_MAX_ENTRIES,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : Dns {

    init {
        require(maxEntries > 0) { "maxEntries must be positive: $maxEntries" }
    }

    private val lock = Any()
    private val generation = AtomicLong(0L)
    private val cache = object : LinkedHashMap<String, CacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
            size > maxEntries
    }
    private val inFlight = ConcurrentHashMap<String, Flight>()

    override fun lookup(hostname: String): List<InetAddress> {
        if (hostname.isBlank()) throw UnknownHostException("Hostname is empty")
        while (true) {
            cachedEntry(hostname)?.let { return it.toResult() }
            val currentGeneration = generation.get()
            val flight = Flight(currentGeneration)
            val existing = inFlight.putIfAbsent(hostname, flight)
            if (existing != null) {
                if (existing.generation == currentGeneration) return await(existing, hostname)
                inFlight.remove(hostname, existing)
                continue
            }
            try {
                // 在缓存未命中与登记 in-flight 之间可能有其他调用已完成写入，再查一次避免重复查询。
                val lateHit = cachedEntry(hostname)
                if (lateHit != null) {
                    completeFromEntry(hostname, flight, lateHit)
                    return lateHit.toResult()
                }
                return runLeader(hostname, flight)
            } finally {
                inFlight.remove(hostname, flight)
            }
        }
    }

    /** 清空正负缓存与 in-flight；进行中的旧 lookup 完成后不再写回缓存。 */
    fun invalidate() {
        synchronized(lock) {
            generation.incrementAndGet()
            cache.clear()
            inFlight.clear()
        }
    }

    private fun runLeader(hostname: String, flight: Flight): List<InetAddress> {
        val addresses: List<InetAddress> = try {
            val resolved = delegate.lookup(hostname)
            if (resolved.isEmpty()) throw UnknownHostException(hostname)
            immutableCopy(resolved)
        } catch (error: Error) {
            flight.future.completeExceptionally(error)
            throw error
        } catch (exception: Exception) {
            if (exception is InterruptedException) Thread.currentThread().interrupt()
            val failure = UnknownHostException(hostname).apply { initCause(exception) }
            storeFailure(hostname, flight)
            flight.future.completeExceptionally(failure)
            throw failure
        }
        storeSuccess(hostname, flight, addresses)
        flight.future.complete(addresses)
        return immutableCopy(addresses)
    }

    private fun completeFromEntry(hostname: String, flight: Flight, entry: CacheEntry) {
        when (entry) {
            is SuccessEntry -> flight.future.complete(entry.addresses)
            is FailureEntry -> flight.future.completeExceptionally(UnknownHostException(hostname))
        }
    }

    private fun await(flight: Flight, hostname: String): List<InetAddress> {
        return try {
            immutableCopy(flight.future.get())
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw UnknownHostException(hostname).apply { initCause(interrupted) }
        } catch (failed: ExecutionException) {
            when (val cause = failed.cause) {
                is Error -> throw cause
                is UnknownHostException -> throw UnknownHostException(hostname).apply { initCause(cause) }
                null -> throw UnknownHostException(hostname)
                else -> throw UnknownHostException(hostname).apply { initCause(cause) }
            }
        }
    }

    private fun cachedEntry(hostname: String): CacheEntry? {
        val now = clockMs()
        synchronized(lock) {
            val entry = cache[hostname] ?: return null
            if (now >= entry.expiresAtMs) {
                cache.remove(hostname)
                return null
            }
            return entry
        }
    }

    private fun CacheEntry.toResult(): List<InetAddress> = when (this) {
        is SuccessEntry -> immutableCopy(addresses)
        is FailureEntry -> throw UnknownHostException(hostname)
    }

    private fun storeSuccess(hostname: String, flight: Flight, addresses: List<InetAddress>) {
        if (successTtlMs <= 0L) return
        synchronized(lock) {
            if (generation.get() != flight.generation) return
            cache[hostname] = SuccessEntry(addresses, expiry(clockMs(), successTtlMs))
        }
    }

    private fun storeFailure(hostname: String, flight: Flight): Boolean {
        if (failureTtlMs <= 0L) return false
        synchronized(lock) {
            if (generation.get() != flight.generation) return false
            cache[hostname] = FailureEntry(hostname, expiry(clockMs(), failureTtlMs))
            return true
        }
    }

    private fun expiry(now: Long, ttlMs: Long): Long =
        if (now > Long.MAX_VALUE - ttlMs) Long.MAX_VALUE else now + ttlMs

    private fun immutableCopy(addresses: List<InetAddress>): List<InetAddress> =
        Collections.unmodifiableList(ArrayList(addresses))

    private class Flight(val generation: Long) {
        val future: CompletableFuture<List<InetAddress>> = CompletableFuture()
    }

    private sealed interface CacheEntry {
        val expiresAtMs: Long
    }

    private class SuccessEntry(
        val addresses: List<InetAddress>,
        override val expiresAtMs: Long,
    ) : CacheEntry

    private class FailureEntry(
        val hostname: String,
        override val expiresAtMs: Long,
    ) : CacheEntry
}
