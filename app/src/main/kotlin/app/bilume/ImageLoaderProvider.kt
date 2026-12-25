package app.bilume

import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import app.bilume.core.datastore.StoragePreferences
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/**
 * 全局 Coil ImageLoader 的唯一来源：磁盘上限 = 设置中的图片缓存上限，
 * 内存上限 = 磁盘上限的 1/4（最少 1 字节，上限为 0 时关闭缓存）。
 *
 * 上限变化时不重启进程：立即构建新的 ImageLoader 并通过 [SingletonImageLoader.setUnsafe]
 * 切换为全局实例；旧实例延迟关闭，等待在途图片请求完成。
 */
class ImageLoaderProvider(
    context: Context,
    private val okHttpClient: OkHttpClient,
    private val scope: CoroutineScope,
    private val retireDelayMs: Long = DEFAULT_RETIRE_DELAY_MS,
    private val diskDirectory: File = File(context.cacheDir, "image_cache"),
    initialLimitMb: Int = StoragePreferences.DEFAULT_IMAGE_CACHE_LIMIT_MB,
) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private var desiredLimitMb: Int = initialLimitMb.coerceIn(
        StoragePreferences.MIN_CACHE_LIMIT_MB,
        StoragePreferences.MAX_CACHE_LIMIT_MB,
    )
    private var current: ImageLoader? = null
    private var builtLimitMb: Int? = null

    fun setLimitMb(limitMb: Int) {
        val target = limitMb.coerceIn(
            StoragePreferences.MIN_CACHE_LIMIT_MB,
            StoragePreferences.MAX_CACHE_LIMIT_MB,
        )
        val retired: ImageLoader?
        synchronized(lock) {
            desiredLimitMb = target
            val existing = current ?: return
            if (builtLimitMb == target) return
            val next = build(target)
            current = next
            builtLimitMb = target
            SingletonImageLoader.setUnsafe(next)
            retired = existing
        }
        scheduleRetire(retired)
    }

    fun limitMb(): Int = synchronized(lock) { desiredLimitMb }

    fun get(): ImageLoader {
        synchronized(lock) {
            current?.let { return it }
            val created = build(desiredLimitMb)
            current = created
            builtLimitMb = desiredLimitMb
            return created
        }
    }

    fun usageBytes(): Long {
        val loader = synchronized(lock) { current }
        return loader?.diskCache?.size ?: directorySize(diskDirectory)
    }

    fun clearCache() {
        val loader = get()
        loader.memoryCache?.clear()
        val diskCache = loader.diskCache
        if (diskCache != null) {
            diskCache.clear()
        } else {
            // 上限为 0 时加载器不持有 DiskCache；直接删除旧缓存目录，避免清理后旧文件仍占空间。
            runCatching { diskDirectory.deleteRecursively() }
        }
    }

    fun shutdown() {
        val old = synchronized(lock) {
            val existing = current
            current = null
            builtLimitMb = null
            existing
        }
        old?.let { runCatching { it.shutdown() } }
    }

    private fun build(limitMb: Int): ImageLoader {
        val builder = ImageLoader.Builder(appContext)
            .components { add(OkHttpNetworkFetcherFactory(okHttpClient)) }
        if (limitMb <= 0) {
            builder.memoryCache(null)
            builder.diskCache(null)
        } else {
            val diskBytes = diskCacheBytesFor(limitMb)
            val memoryBytes = memoryCacheBytesFor(limitMb)
            builder.memoryCache(
                MemoryCache.Builder()
                    .maxSizeBytes(memoryBytes)
                    .build(),
            )
            builder.diskCache(
                DiskCache.Builder()
                    .directory(diskDirectory.toOkioPath())
                    .maxSizeBytes(diskBytes)
                    .build(),
            )
        }
        return builder.build()
    }

    private fun scheduleRetire(loader: ImageLoader?) {
        val retired = loader ?: return
        scope.launch {
            if (retireDelayMs > 0L) delay(retireDelayMs)
            runCatching { retired.shutdown() }
        }
    }

    private fun directorySize(directory: File): Long {
        if (!directory.exists()) return 0L
        var total = 0L
        directory.walkTopDown().forEach { file ->
            if (file.isFile) total += file.length()
        }
        return total
    }

    companion object {
        const val MEMORY_DISK_RATIO: Int = 4
        const val BYTES_PER_MB: Long = 1024L * 1024L
        const val DEFAULT_RETIRE_DELAY_MS: Long = 1_500L

        fun diskCacheBytesFor(limitMb: Int): Long =
            limitMb.coerceAtLeast(0) * BYTES_PER_MB

        fun memoryCacheBytesFor(limitMb: Int): Long {
            val diskBytes = diskCacheBytesFor(limitMb)
            if (diskBytes <= 0L) return 0L
            return (diskBytes / MEMORY_DISK_RATIO).coerceAtLeast(1L)
        }
    }
}
