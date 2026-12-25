package app.bilume

import android.content.Intent
import app.bilume.core.navigation.DownloadsRoute
import app.bilume.core.navigation.HomeRoute
import app.bilume.core.offline.DownloadNotifications
import app.bilume.navigation.DeepLinkEntry
import kotlin.test.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityLaunchEntryTest {

    @Test
    fun `download notification extra opens downloads above home`() {
        val intent = Intent(Intent.ACTION_MAIN)
            .putExtra(DownloadNotifications.EXTRA_OPEN_DOWNLOADS, true)

        assertEquals(
            DeepLinkEntry.Route(listOf(HomeRoute, DownloadsRoute)),
            parseLaunchEntry(intent),
        )
    }

    @Test
    fun `plain launch intent has no deep link`() {
        assertEquals(DeepLinkEntry.None, parseLaunchEntry(Intent(Intent.ACTION_MAIN)))
        assertEquals(DeepLinkEntry.None, parseLaunchEntry(null))
    }
}
