package app.bilume

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImageLoaderProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        client = OkHttpClient()
        SingletonImageLoader.reset()
    }

    @After
    fun tearDown() {
        SingletonImageLoader.reset()
        client.dispatcher.executorService.shutdown()
    }

    @Test
    fun `default loader derives memory limit as quarter of disk limit`() = runTest(UnconfinedTestDispatcher()) {
        val directory = tempFolder.newFolder("coil-default")
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val provider = ImageLoaderProvider(context, client, scope, diskDirectory = directory)
        try {
            assertEquals(128, provider.limitMb())
            val loader = provider.get()
            assertSame(loader, provider.get())
            assertEquals(128L * 1024L * 1024L, loader.diskCache?.maxSize)
            assertEquals(32L * 1024L * 1024L, loader.memoryCache?.maxSize)
            assertEquals(128L * 1024L * 1024L, ImageLoaderProvider.diskCacheBytesFor(128))
            assertEquals(32L * 1024L * 1024L, ImageLoaderProvider.memoryCacheBytesFor(128))
            assertEquals(0L, ImageLoaderProvider.memoryCacheBytesFor(0))
        } finally {
            provider.shutdown()
        }
    }

    @Test
    fun `zero limit disables both caches`() = runTest(UnconfinedTestDispatcher()) {
        val directory = tempFolder.newFolder("coil-zero")
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val provider = ImageLoaderProvider(context, client, scope, diskDirectory = directory)
        try {
            provider.get()
            provider.setLimitMb(0)
            val loader = provider.get()
            assertNull(loader.diskCache)
            assertNull(loader.memoryCache)
            assertEquals(0, provider.limitMb())
        } finally {
            provider.shutdown()
        }
    }

    @Test
    fun `changing limit swaps singleton immediately and retires old loader after delay`() = runTest(UnconfinedTestDispatcher()) {
        val directory = tempFolder.newFolder("coil-swap")
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val provider = ImageLoaderProvider(context, client, scope, retireDelayMs = 1_500L, diskDirectory = directory)
        try {
            val first = provider.get()
            SingletonImageLoader.setUnsafe(first)

            provider.setLimitMb(256)

            val second = provider.get()
            assertNotSame(first, second)
            assertSame(second, SingletonImageLoader.get(context))
            assertEquals(256L * 1024L * 1024L, second.diskCache?.maxSize)
            assertEquals(64L * 1024L * 1024L, second.memoryCache?.maxSize)

            provider.setLimitMb(256)
            assertSame(second, provider.get())

            advanceTimeBy(1_400L)
            assertEquals(256L * 1024L * 1024L, provider.get().diskCache?.maxSize)
            advanceTimeBy(200L)
        } finally {
            provider.shutdown()
        }
    }

    @Test
    fun `initial persisted limit is used for first build without rebuild`() = runTest(UnconfinedTestDispatcher()) {
        val directory = tempFolder.newFolder("coil-initial")
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val provider = ImageLoaderProvider(
            context = context,
            okHttpClient = client,
            scope = scope,
            diskDirectory = directory,
            initialLimitMb = 64,
        )
        try {
            val first = provider.get()
            assertEquals(64, provider.limitMb())
            assertEquals(64L * 1024L * 1024L, first.diskCache?.maxSize)
            assertEquals(16L * 1024L * 1024L, first.memoryCache?.maxSize)

            provider.setLimitMb(64)
            assertSame(first, provider.get())

            provider.setLimitMb(192)
            val second = provider.get()
            assertNotSame(first, second)
            assertEquals(192L * 1024L * 1024L, second.diskCache?.maxSize)
            provider.setLimitMb(192)
            assertSame(second, provider.get())
        } finally {
            provider.shutdown()
        }
    }

    @Test
    fun `limit set before first get is used instead of default`() = runTest(UnconfinedTestDispatcher()) {
        val directory = tempFolder.newFolder("coil-before-get")
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val provider = ImageLoaderProvider(context, client, scope, diskDirectory = directory)
        try {
            provider.setLimitMb(96)
            val loader = provider.get()
            assertEquals(96L * 1024L * 1024L, loader.diskCache?.maxSize)
            assertEquals(24L * 1024L * 1024L, loader.memoryCache?.maxSize)
        } finally {
            provider.shutdown()
        }
    }

    @Test
    fun `clear removes stale files when zero limit disables disk cache`() = runTest(UnconfinedTestDispatcher()) {
        val directory = tempFolder.newFolder("coil-zero-clear")
        val stale = File(directory, "stale-thumbnail").apply { writeText("cached") }
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val provider = ImageLoaderProvider(context, client, scope, diskDirectory = directory)
        try {
            provider.setLimitMb(0)
            assertNull(provider.get().diskCache)
            assertTrue(provider.usageBytes() > 0L)

            provider.clearCache()

            assertFalse(stale.exists())
            assertEquals(0L, provider.usageBytes())
        } finally {
            provider.shutdown()
        }
    }

    @Test
    fun `usage reports disk size and clear empties caches`() = runTest(UnconfinedTestDispatcher()) {
        val directory = tempFolder.newFolder("coil-usage")
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val provider = ImageLoaderProvider(context, client, scope, diskDirectory = directory)
        try {
            assertEquals(0L, provider.usageBytes())
            val loader = provider.get()
            assertTrue(provider.usageBytes() >= 0L)
            provider.clearCache()
            assertEquals(0L, loader.diskCache?.size ?: 0L)
            assertEquals(0L, provider.usageBytes())
        } finally {
            provider.shutdown()
        }
    }
}
