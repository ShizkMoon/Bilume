package app.bilume.core.player.media3

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Media3StreamingCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Media3StreamingCacheLimits.resetForTests()
    }

    @After
    fun tearDown() {
        Media3StreamingCacheLimits.resetForTests()
    }

    @Test
    fun `lowering max bytes evicts least recently used spans immediately`() {
        val directory = tempFolder.newFolder("streaming")
        val handle = Media3CacheHandle.create(context, directory, 10_000L)
        assertNotNull(handle)
        handle!!
        try {
            writeCacheEntry(handle.cache, "https://cdn.example/old.mp4", 6_000)
            assertEquals(6_000L, handle.cache.cacheSpace)

            handle.updateMaxBytes(3_000L)

            assertTrue(handle.cache.cacheSpace <= 3_000L)
            assertTrue(handle.cache.keys.isEmpty())

            handle.updateMaxBytes(1L)
            assertEquals(0L, handle.cache.cacheSpace)
        } finally {
            handle.close()
        }
    }

    @Test
    fun `raising max bytes keeps cached spans and allows new writes`() {
        val directory = tempFolder.newFolder("grow")
        val handle = Media3CacheHandle.create(context, directory, 2_000L)
        assertNotNull(handle)
        handle!!
        try {
            writeCacheEntry(handle.cache, "https://cdn.example/a.mp4", 1_500)
            assertEquals(1_500L, handle.cache.cacheSpace)

            handle.updateMaxBytes(10_000L)
            assertEquals(1_500L, handle.cache.cacheSpace)

            writeCacheEntry(handle.cache, "https://cdn.example/b.mp4", 2_000)
            assertEquals(3_500L, handle.cache.cacheSpace)
        } finally {
            handle.close()
        }
    }

    @Test
    fun `streaming admin reports size and clears only idle streaming directory`() {
        val directory = tempFolder.newFolder("admin")
        val offlineDirectory = tempFolder.newFolder("offline")
        File(offlineDirectory, "manifest.mpd").writeText("<MPD/>")

        val client = app.bilume.core.network.CdnClient()
        val runtime = Media3PlayerFactory.create(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = client,
            cacheDirectory = directory,
            io = SyncIo,
            manifestIo = SyncIo,
        )
        val cache = runtime.cacheOrNull!!
        writeCacheEntry(cache, "https://cdn.example/a.mp4", 1_000)
        assertTrue(Media3CacheAdmin.sizeBytes(directory) > 0L)

        assertFalse(Media3CacheAdmin.clearStreamingCache(directory))
        assertTrue(directory.exists())

        runtime.close()
        client.close()
        assertTrue(Media3CacheAdmin.clearStreamingCache(directory))
        assertEquals(0L, Media3CacheAdmin.sizeBytes(directory))
        assertTrue(File(offlineDirectory, "manifest.mpd").exists())
    }

    @Test
    fun `applying streaming limit updates override for new caches and active registry`() {
        Media3CacheAdmin.applyStreamingLimit(5_000L)
        assertEquals(5_000L, Media3StreamingCacheLimits.resolve(999_999L))

        val directory = tempFolder.newFolder("limit")
        val client = app.bilume.core.network.CdnClient()
        val runtime = Media3PlayerFactory.create(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = client,
            cacheDirectory = directory,
            io = SyncIo,
            manifestIo = SyncIo,
        )
        try {
            val cache = runtime.cacheOrNull
            assertNotNull(cache)
            writeCacheEntry(cache!!, "https://cdn.example/a.mp4", 2_000)
            assertTrue(cache.cacheSpace > 0L)

            Media3CacheAdmin.applyStreamingLimit(1L)
            assertEquals(1L, Media3StreamingCacheLimits.resolve(999_999L))
            assertTrue(cache.cacheSpace <= 1L)
        } finally {
            runtime.close()
            client.close()
        }
    }

    @Test
    fun `configured cache max stays at default when no override exists`() {
        assertEquals(123_456L, Media3StreamingCacheLimits.resolve(123_456L))
        val handle = Media3CacheHandle.create(context, tempFolder.newFolder("configured"), 123_456L)
        assertNotNull(handle)
        handle!!.close()
    }

    private object SyncIo : Media3Io {
        override fun submit(task: Runnable) {
            task.run()
        }

        override fun shutdown() = Unit
    }

    private fun writeCacheEntry(cache: androidx.media3.datasource.cache.SimpleCache, url: String, size: Int) {
        val bytes = ByteArray(size) { index -> (index % 251).toByte() }
        val upstream = DataSource.Factory { ByteArrayDataSource(bytes) }
        val dataSource = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .createDataSourceForDownloading()
        val dataSpec = DataSpec(Uri.parse(url))
        dataSource.open(dataSpec)
        try {
            val buffer = ByteArray(8192)
            while (dataSource.read(buffer, 0, buffer.size) != -1) {
                // 读取到末尾以写入完整缓存片段
            }
        } finally {
            dataSource.close()
        }
    }
}
