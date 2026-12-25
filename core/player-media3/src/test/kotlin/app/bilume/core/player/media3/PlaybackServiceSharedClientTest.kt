package app.bilume.core.player.media3

import app.bilume.core.network.CdnClient
import app.bilume.core.network.NetworkResources
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackServiceSharedClientTest {

    @After
    fun clearProvider() {
        Media3CdnClientProvider.install(null)
    }

    @Test
    fun `service reuses shared client and does not close it on destroy`() {
        val resources = NetworkResources()
        val shared = CdnClient.shared(resources)
        Media3CdnClientProvider.install { shared }
        try {
            val controller = Robolectric.buildService(PlaybackService::class.java)
            controller.create()
            controller.destroy()

            assertFalse(resources.dispatcher.executorService.isShutdown)
            assertFalse(shared.okHttpClient.dispatcher.executorService.isShutdown)
        } finally {
            resources.close()
        }
    }
}
