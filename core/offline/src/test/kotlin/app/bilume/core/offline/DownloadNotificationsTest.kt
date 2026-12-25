package app.bilume.core.offline

import android.app.Notification
import android.content.Context
import android.net.Uri
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadNotificationsTest {

    @Test
    fun `download notification opens downloads screen through intent extra`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val request = DownloadRequest.Builder("BV1_1001_80", Uri.parse("https://upos.example/video.mp4"))
            .setMimeType("video/mp4")
            .build()
        val download = Download(
            request,
            Download.STATE_COMPLETED,
            100L,
            200L,
            10_000L,
            Download.STOP_REASON_NONE,
            Download.FAILURE_REASON_NONE,
        )

        val notification = DownloadNotifications.build(context, listOf(download), notMetRequirements = 0)

        val contentIntent = shadowOf(notification.contentIntent).savedIntent
        assertTrue(contentIntent.getBooleanExtra(DownloadNotifications.EXTRA_OPEN_DOWNLOADS, false))
        assertEquals(context.packageName, contentIntent.`package`)
    }
}
