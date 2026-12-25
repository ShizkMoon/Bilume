package app.bilume.core.player.media3

import java.io.File

/**
 * 当前进程的在线播放缓存（`cacheDir/media3`）上限。
 *
 * 设置页修改视频缓存上限时调用 [Media3CacheAdmin.applyStreamingLimit]：
 * 立即通知所有活跃缓存槽位的 LRU 驱逐器，并作为之后新缓存槽位的默认上限。
 */
internal object Media3StreamingCacheLimits {
    @Volatile
    private var overrideMaxBytes: Long? = null

    fun resolve(configMaxBytes: Long): Long = overrideMaxBytes ?: configMaxBytes

    fun update(maxBytes: Long) {
        overrideMaxBytes = maxBytes.coerceAtLeast(1L)
    }

    internal fun resetForTests() {
        overrideMaxBytes = null
    }
}

/** 在线播放缓存的设置页操作入口：调整上限、统计占用、安全清空。 */
object Media3CacheAdmin {
    /** 应用新的视频缓存上限（字节）；0 视为关闭缓存（上限 1 字节，立即清空）。 */
    fun applyStreamingLimit(maxBytes: Long) {
        val normalized = maxBytes.coerceAtLeast(1L)
        Media3StreamingCacheLimits.update(normalized)
        Media3CacheRegistry.updateMaxBytes(normalized)
    }

    /** 统计目录下文件总字节数；目录不存在时为 0。 */
    fun sizeBytes(directory: File): Long {
        if (!directory.exists()) return 0L
        var total = 0L
        directory.walkTopDown().forEach { file ->
            if (file.isFile) total += file.length()
        }
        return total
    }

    /**
     * 清空在线播放缓存目录。
     *
     * 有播放器正在使用该目录时返回 false（不破坏活跃读取）；否则删除磁盘文件并返回 true。
     * 离线下载缓存位于独立目录，不受影响。
     */
    fun clearStreamingCache(directory: File): Boolean =
        Media3CacheRegistry.clearDirectory(directory)
}
