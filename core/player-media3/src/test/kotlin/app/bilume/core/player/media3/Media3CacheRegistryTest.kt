package app.bilume.core.player.media3

import android.content.Context
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.network.CdnClient
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlayerState
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Media3CacheRegistryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val client = CdnClient()

    @After
    fun closeClient() {
        client.close()
    }

    private fun createRuntime(
        directory: File,
        io: Media3Io = DirectIo,
        manifestIo: Media3Io = DirectIo,
    ): Media3PlaybackRuntime =
        Media3PlayerFactory.create(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = client,
            cacheDirectory = directory,
            io = io,
            manifestIo = manifestIo,
        )

    @Test
    fun `two runtimes in one directory share a cache until the last one closes`() {
        val directory = tempFolder.newFolder("shared")
        val first = createRuntime(directory)
        val second = createRuntime(directory)
        try {
            val shared = first.cacheOrNull
            assertNotNull(shared)
            assertSame(shared, second.cacheOrNull)

            first.close()
            assertSame(shared, second.cacheOrNull)
            assertSame(shared, first.cacheOrNull)

            second.close()
            assertNull(first.cacheOrNull)
            assertNull(second.cacheOrNull)
        } finally {
            first.close()
            second.close()
        }
    }

    @Test
    fun `different directories keep independent caches`() {
        val first = createRuntime(tempFolder.newFolder("first"))
        val second = createRuntime(tempFolder.newFolder("second"))
        try {
            val firstCache = first.cacheOrNull
            val secondCache = second.cacheOrNull
            assertNotNull(firstCache)
            assertNotNull(secondCache)
            assertTrue(firstCache !== secondCache)

            first.close()
            assertNull(first.cacheOrNull)
            assertSame(secondCache, second.cacheOrNull)
        } finally {
            first.close()
            second.close()
        }
    }

    @Test
    fun `failed initialization retries on the next acquire and then shares the cache`() {
        val directory = File(tempFolder.root, "retry")
        directory.writeText("not a directory")
        val first = createRuntime(directory)
        try {
            assertNull(first.cacheOrNull)
            assertTrue(directory.delete())
            assertTrue(directory.mkdirs())

            val second = createRuntime(directory)
            try {
                val recovered = second.cacheOrNull
                assertNotNull(recovered)
                assertSame(recovered, first.cacheOrNull)

                first.close()
                assertSame(recovered, second.cacheOrNull)
                second.close()
                assertNull(second.cacheOrNull)
            } finally {
                second.close()
            }
        } finally {
            first.close()
        }
    }

    @Test
    fun `acquire during closing waits for the old cache to release before initializing`() {
        val directory = tempFolder.newFolder("closing")
        val firstIo = ManualIo()
        val secondIo = ManualIo()
        val first = createRuntime(directory, firstIo)
        firstIo.runAll()
        val original = first.cacheOrNull
        assertNotNull(original)
        try {
            first.close()
            val second = createRuntime(directory, secondIo)
            try {
                assertNull(second.cacheOrNull)
                firstIo.runAll()
                assertNull(second.cacheOrNull)
                secondIo.runAll()
                assertNotNull(second.cacheOrNull)
                assertNull(first.cacheOrNull)
            } finally {
                second.close()
                secondIo.runAll()
            }
        } finally {
            first.close()
            firstIo.runAll()
        }
    }

    @Test
    fun `two engines in one directory share the cache and release it on the last release`() {
        val directory = tempFolder.newFolder("engines")
        val first = Media3PlayerEngine(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = client,
            cacheDirectory = directory,
            io = DirectIo,
            manifestIo = DirectIo,
        )
        val second = Media3PlayerEngine(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = client,
            cacheDirectory = directory,
            io = DirectIo,
            manifestIo = DirectIo,
        )
        try {
            assertTrue(SimpleCache.isCacheFolderLocked(directory))
            first.load(
                PlayableMedia.Hls(url = "https://cdn.example.com/master.m3u8"),
                0L,
                false,
            )
            second.load(
                PlayableMedia.Progressive(
                    videoUrl = "https://cdn.example.com/v.mp4",
                    audioUrl = null,
                ),
                0L,
                false,
            )
            assertTrue(first.state.value is PlayerState.Preparing)
            assertTrue(second.state.value is PlayerState.Preparing)

            first.release()
            assertTrue(SimpleCache.isCacheFolderLocked(directory))
            second.release()
            assertFalse(SimpleCache.isCacheFolderLocked(directory))
        } finally {
            first.release()
            second.release()
        }
    }

    @Test
    fun `concurrent acquire and release keeps shared cache directory consistent`() {
        val directory = tempFolder.newFolder("concurrent")
        val workers = 4
        val iterations = 5
        val start = CountDownLatch(1)
        val failures = Collections.synchronizedList(mutableListOf<Throwable>())
        val pool = Executors.newFixedThreadPool(workers)
        try {
            repeat(workers) {
                pool.execute {
                    try {
                        start.await(5, TimeUnit.SECONDS)
                        repeat(iterations) {
                            val lease = Media3CacheRegistry.acquire(directory, DirectIo) {
                                Media3CacheHandle.create(context, directory, 1_000_000L)
                            }
                            try {
                                lease.cacheOrNull()
                            } finally {
                                lease.release(DirectIo)
                            }
                        }
                    } catch (throwable: Throwable) {
                        failures += throwable
                    }
                }
            }
            start.countDown()
            pool.shutdown()
            assertTrue("并发 acquire/release 超时", pool.awaitTermination(30, TimeUnit.SECONDS))
            assertTrue("并发 acquire/release 失败: $failures", failures.isEmpty())
            assertFalse(SimpleCache.isCacheFolderLocked(directory))
            assertTrue(Media3CacheAdmin.clearStreamingCache(directory))
        } finally {
            pool.shutdownNow()
        }
    }

    private object DirectIo : Media3Io {
        override fun submit(task: Runnable) {
            task.run()
        }

        override fun shutdown() = Unit
    }

    private class ManualIo : Media3Io {
        private val tasks = ArrayDeque<Runnable>()
        private var closed = false

        override fun submit(task: Runnable) {
            check(!closed) { "ManualIo is shut down" }
            tasks.addLast(task)
        }

        override fun shutdown() {
            closed = true
        }

        fun runAll() {
            while (tasks.isNotEmpty()) {
                tasks.removeFirst().run()
            }
        }
    }
}
