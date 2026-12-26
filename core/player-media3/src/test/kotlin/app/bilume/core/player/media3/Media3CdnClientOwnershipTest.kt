package app.bilume.core.player.media3

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.network.CdnClient
import app.bilume.core.network.NetworkResources
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Media3CdnClientOwnershipTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun clearProvider() {
        Media3CdnClientProvider.install(null)
    }

    @Test
    fun `injected cdn client is borrowed and stays open after release`() {
        val client = CdnClient()
        val executor = client.okHttpClient.dispatcher.executorService
        val engine = Media3PlayerEngine(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = client,
            cacheDirectory = tempFolder.newFolder(),
            io = DirectIo,
            manifestIo = DirectIo,
        )
        try {
            assertSame(client, engine.cdnClientForTest)
            engine.release()
            assertFalse(executor.isShutdown)
        } finally {
            engine.release()
            client.close()
        }
        assertTrue(executor.isShutdown)
    }

    @Test
    fun `engine created default cdn client is closed on release`() {
        val engine = Media3PlayerEngine(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = null,
            cacheDirectory = tempFolder.newFolder(),
            io = DirectIo,
            manifestIo = DirectIo,
        )
        val executor = engine.cdnClientForTest.okHttpClient.dispatcher.executorService
        assertFalse(executor.isShutdown)

        engine.release()
        engine.release()

        assertTrue(executor.isShutdown)
    }

    @Test
    fun `engines created through factory reuse shared client and do not close it`() {
        val resources = NetworkResources()
        val shared = CdnClient.shared(resources)
        val first = Media3PlayerEngineFactory.create(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = shared,
            cacheDirectory = tempFolder.newFolder("first"),
        )
        val second = Media3PlayerEngineFactory.create(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = shared,
            cacheDirectory = tempFolder.newFolder("second"),
        )
        try {
            assertSame(shared, first.cdnClientForTest)
            assertSame(shared, second.cdnClientForTest)

            first.release()
            second.release()

            assertFalse(resources.dispatcher.executorService.isShutdown)
            assertFalse(shared.okHttpClient.dispatcher.executorService.isShutdown)
        } finally {
            first.release()
            second.release()
            resources.close()
        }
    }

    @Test
    fun `shared client provider exposes installed client until cleared`() {
        val client = CdnClient()
        try {
            assertNull(Media3CdnClientProvider.currentOrNull())

            Media3CdnClientProvider.install { client }
            assertSame(client, Media3CdnClientProvider.currentOrNull())

            Media3CdnClientProvider.install(null)
            assertNull(Media3CdnClientProvider.currentOrNull())
        } finally {
            client.close()
        }
    }

    private object DirectIo : Media3Io {
        override fun submit(task: Runnable) {
            task.run()
        }

        override fun shutdown() = Unit
    }
}
