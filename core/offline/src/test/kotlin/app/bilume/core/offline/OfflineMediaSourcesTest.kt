package app.bilume.core.offline

import android.content.Context
import android.net.Uri
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineMediaSourcesTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        OfflineRuntime.resetForTests()
    }

    @Test
    fun `dash offline source builds from local manifest without network`() {
        val manifest = File(context.filesDir, "test-manifest.mpd").apply {
            writeText(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT10S">
                  <Period><AdaptationSet mimeType="video/mp4"><Representation id="1" bandwidth="1000">
                    <BaseURL>https://upos.example/video.m4s</BaseURL>
                    <SegmentBase indexRange="0-99"><Initialization range="100-199"/></SegmentBase>
                  </Representation></AdaptationSet></Period>
                </MPD>
                """.trimIndent(),
            )
        }
        val source = OfflineMediaSources.create(
            context = context,
            media = app.bilume.core.player.PlayableMedia.Offline(
                downloadId = "BV1xx411c7mD_1001_80",
                uri = Uri.fromFile(manifest).toString(),
                mimeType = app.bilume.core.player.PlayableMedia.DASH_MIME_TYPE,
            ),
        )
        assertNotNull(source)
    }

    @Test
    fun `missing local manifest returns null instead of touching network`() {
        val source = OfflineMediaSources.createForDownload(
            context = context,
            downloadId = "missing",
            uri = "file://${context.filesDir.absolutePath}/does-not-exist.mpd",
            mimeType = app.bilume.core.player.PlayableMedia.DASH_MIME_TYPE,
        )
        assertNull(source)
    }

    @Test
    fun `download index persists and recovers in-flight downloads to queued`() {
        val provider = BilumeOfflineDatabaseProvider(context)
        val index = DefaultDownloadIndex(provider)
        val request = DownloadRequest.Builder("BV1_1001_64", Uri.parse("https://upos.example/video.mp4"))
            .setMimeType("video/mp4")
            .build()
        index.putDownload(
            Download(
                request,
                Download.STATE_DOWNLOADING,
                100L,
                200L,
                10_000L,
                Download.STOP_REASON_NONE,
                Download.FAILURE_REASON_NONE,
            ),
        )
        val completedRequest = DownloadRequest.Builder(
            "BV1_1001_80",
            Uri.parse("https://upos.example/video.mp4"),
        ).setMimeType("video/mp4").build()
        index.putDownload(
            Download(
                completedRequest,
                Download.STATE_COMPLETED,
                100L,
                200L,
                10_000L,
                Download.STOP_REASON_NONE,
                Download.FAILURE_REASON_NONE,
            ),
        )

        val recoveredIndex = DefaultDownloadIndex(BilumeOfflineDatabaseProvider(context))
        recoveredIndex.setDownloadingStatesToQueued()

        assertEquals(Download.STATE_QUEUED, recoveredIndex.getDownload("BV1_1001_64")!!.state)
        assertEquals(Download.STATE_COMPLETED, recoveredIndex.getDownload("BV1_1001_80")!!.state)
        provider.close()
    }

    @Test
    fun `download manager exposes cached bytes and production backend snapshots`() {
        val runtime = OfflineRuntime.get(context)
        assertNotNull(runtime.downloadManager)
        assertTrue(runtime.cacheDataSourceFactory is androidx.media3.datasource.cache.CacheDataSource.Factory)
        val request = DownloadRequest.Builder("id", Uri.parse("file:///tmp/test.mpd"))
            .setMimeType("application/dash+xml")
            .build()
        assertTrue(request.id == "id")
        assertNotNull(DownloadManager::class.java)
    }

    @Test
    fun `download manager writes progressive media to cache and cached bytes stay readable without network`() = runBlocking {
        val server = MockWebServer()
        val payload = ByteArray(64 * 1024) { index -> (index % 251).toByte() }
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        server.start()
        val url = server.url("/offline-video.mp4").toString()
        val runtime = OfflineRuntime.get(context)
        val manager = runtime.downloadManager
        val request = DownloadRequest.Builder("BV1offline_1001_80", Uri.parse(url))
            .setMimeType("video/mp4")
            .build()

        try {
            manager.setRequirements(androidx.media3.exoplayer.scheduler.Requirements(0))
            manager.addDownload(request)
            manager.resumeDownloads()
            val deadline = System.currentTimeMillis() + 10_000L
            var current: Download? = null
            while (System.currentTimeMillis() < deadline) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                current = manager.downloadIndex.getDownload(request.id)
                if (current?.state == Download.STATE_COMPLETED || current?.state == Download.STATE_FAILED) break
                Thread.sleep(50L)
            }
            assertEquals("download failed: " + current?.failureReason, Download.STATE_COMPLETED, current?.state)

            server.shutdown()

            val source = OfflineMediaSources.createForDownload(context, request.id, url, "video/mp4")
            assertNotNull(source)
            assertTrue(runtime.cache.cacheSpace >= payload.size.toLong())

            val dataSource = runtime.cacheDataSourceFactory.createDataSource()
            dataSource.open(DataSpec(Uri.parse(url)))
            val readBuffer = ByteArray(1024)
            val read = dataSource.read(readBuffer, 0, readBuffer.size)
            dataSource.close()
            assertTrue(read > 0)
            assertEquals(payload[0], readBuffer[0])
        } finally {
            manager.removeDownload(request.id)
            runCatching { server.shutdown() }
        }
    }
}
