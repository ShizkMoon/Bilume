package app.bilume.core.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 同 key 并发调用共享一次执行：首个调用执行 [block]，其余调用等待同一结果。
 *
 * leader 被取消时等待者重新竞争执行，避免把某个调用方的取消扩散给其他调用方；
 * 结果（含失败）随 in-flight 条目一起移除，不缓存。
 */
internal class SingleFlight<K, V> {
    private val lock = Any()
    private val inFlight = HashMap<K, CompletableDeferred<V>>()

    suspend fun run(key: K, block: suspend () -> V): V {
        while (true) {
            val deferred: CompletableDeferred<V>
            val isLeader: Boolean
            synchronized(lock) {
                val existing = inFlight[key]
                if (existing != null && !existing.isCancelled) {
                    deferred = existing
                    isLeader = false
                } else {
                    deferred = CompletableDeferred()
                    inFlight[key] = deferred
                    isLeader = true
                }
            }
            if (!isLeader) {
                try {
                    return deferred.await()
                } catch (cancellation: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            return try {
                val value = block()
                deferred.complete(value)
                value
            } catch (cancellation: CancellationException) {
                deferred.cancel()
                throw cancellation
            } catch (throwable: Throwable) {
                deferred.completeExceptionally(throwable)
                throw throwable
            } finally {
                synchronized(lock) {
                    if (inFlight[key] === deferred) inFlight.remove(key)
                }
            }
        }
    }
}
