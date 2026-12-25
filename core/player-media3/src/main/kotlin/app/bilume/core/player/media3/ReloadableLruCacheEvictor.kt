package app.bilume.core.player.media3

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor

/**
 * 可运行时调整上限的 LRU 驱逐器：内部委托 [LeastRecentlyUsedCacheEvictor]。
 *
 * 修改上限时重建委托并把缓存中仍存在的 span 按最后访问时间重新注入，
 * 新的上限立即驱逐超出部分，无需关闭播放器或重启进程。
 */
internal class ReloadableLruCacheEvictor(initialMaxBytes: Long) : CacheEvictor {
    private var maxBytes: Long = normalized(initialMaxBytes)
    private var delegate: LeastRecentlyUsedCacheEvictor = LeastRecentlyUsedCacheEvictor(maxBytes)

    override fun requiresCacheSpanTouches(): Boolean = delegate.requiresCacheSpanTouches()

    override fun onCacheInitialized() {
        delegate.onCacheInitialized()
    }

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        delegate.onStartFile(cache, key, position, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        delegate.onSpanAdded(cache, span)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        delegate.onSpanRemoved(cache, span)
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        delegate.onSpanTouched(cache, oldSpan, newSpan)
    }

    fun updateMaxBytes(cache: Cache, newMaxBytes: Long) {
        synchronized(cache) {
            val normalized = normalized(newMaxBytes)
            if (normalized == maxBytes) return
            maxBytes = normalized
            val next = LeastRecentlyUsedCacheEvictor(normalized)
            next.onCacheInitialized()
            val spans = ArrayList<CacheSpan>()
            for (key in cache.keys.toList()) {
                spans.addAll(cache.getCachedSpans(key))
            }
            delegate = next
            for (span in spans) {
                val stillCached = cache.getCachedSpans(span.key).any { current ->
                    current.position == span.position && current.length == span.length
                }
                if (stillCached) next.onSpanAdded(cache, span)
            }
        }
    }

    private fun normalized(value: Long): Long = value.coerceAtLeast(1L)
}
