package app.bilume.core.player.media3

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.network.CdnClient
import app.bilume.core.player.PlayableMedia
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.RejectedExecutionException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Media3HlsNetworkTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `hls transport uses cache when ready and okhttp before cache init`() {
        val client = CdnClient()
        try {
            val runtime = Media3PlayerFactory.create(
                context = context,
                config = Media3PlayerConfig(),
                cdnClient = client,
                cacheDirectory = tempFolder.newFolder("cached"),
                io = DirectIo,
                manifestIo = DirectIo,
            )
            try {
                assertTrue(
                    runtime.baseDataSourceFactory(emptyMap()).createDataSource() is CacheDataSource,
                )
                assertNotNull(
                    runtime.hlsSourceFactory(mapOf("Referer" to "https://media.example/"))
                        .createMediaSource(MediaItem.fromUri("https://cdn.example/master.m3u8")),
                )
            } finally {
                runtime.close()
            }

            val manualIo = ManualIo()
            val runtimeWithoutCache = Media3PlayerFactory.create(
                context = context,
                config = Media3PlayerConfig(),
                cdnClient = client,
                cacheDirectory = tempFolder.newFolder("uncached"),
                io = manualIo,
                manifestIo = DirectIo,
            )
            try {
                assertTrue(
                    runtimeWithoutCache.baseDataSourceFactory(emptyMap())
                        .createDataSource() is OkHttpDataSource,
                )
            } finally {
                runtimeWithoutCache.close()
                manualIo.runAll()
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun `per media headers are isolated on shared hls transport`() {
        val requests = CopyOnWriteArrayList<Request>()
        val client = fakeCdnClient(requests)
        val manualIo = ManualIo()
        val runtime = Media3PlayerFactory.create(
            context = context,
            config = Media3PlayerConfig(
                userAgent = "BilumeTest/1.0",
                referer = "https://default.example/",
            ),
            cdnClient = client,
            cacheDirectory = tempFolder.newFolder("headers"),
            io = manualIo,
            manifestIo = DirectIo,
        )
        try {
            val first = runtime.baseDataSourceFactory(
                mapOf("Referer" to "https://media-a.example/", "X-Media" to "a"),
            ).createDataSource()
            val second = runtime.baseDataSourceFactory(
                mapOf("Referer" to "https://media-b.example/", "X-Media" to "b"),
            ).createDataSource()

            openAndClose(first, "https://cdn.example/a/master.m3u8")
            openAndClose(second, "https://cdn.example/b/master.m3u8")

            assertEquals(2, requests.size)
            assertEquals("https://media-a.example/", requests[0].header("Referer"))
            assertEquals("BilumeTest/1.0", requests[0].header("User-Agent"))
            assertEquals("a", requests[0].header("X-Media"))
            assertEquals("https://media-b.example/", requests[1].header("Referer"))
            assertEquals("BilumeTest/1.0", requests[1].header("User-Agent"))
            assertEquals("b", requests[1].header("X-Media"))
        } finally {
            runtime.close()
            manualIo.runAll()
            client.close()
        }
    }

    @Test
    fun `engine hls load goes through shared okhttp transport with media headers`() {
        val requests = CopyOnWriteArrayList<Request>()
        val client = fakeCdnClient(requests)
        val engine = Media3PlayerEngine(
            context = context,
            config = Media3PlayerConfig(
                userAgent = "BilumeTest/1.0",
                referer = "https://default.example/",
            ),
            cdnClient = client,
            cacheDirectory = tempFolder.newFolder("engine-hls"),
            io = DirectIo,
            manifestIo = DirectIo,
        )
        try {
            engine.load(
                PlayableMedia.Hls(
                    url = "https://cdn.example/master.m3u8",
                    headers = mapOf(
                        "Referer" to "https://media.example/",
                        "X-Media" to "hls",
                    ),
                ),
                0L,
                false,
            )
            waitUntil { requests.isNotEmpty() }

            assertTrue("HLS 请求必须经过共享 OkHttp 传输", requests.isNotEmpty())
            val request = requests.first()
            assertEquals("https://media.example/", request.header("Referer"))
            assertEquals("BilumeTest/1.0", request.header("User-Agent"))
            assertEquals("hls", request.header("X-Media"))
        } finally {
            engine.release()
            client.close()
        }
    }

    private fun openAndClose(dataSource: DataSource, url: String) {
        val spec = DataSpec.Builder().setUri(Uri.parse(url)).build()
        dataSource.open(spec)
        dataSource.close()
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!condition() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
    }

    private fun fakeCdnClient(requests: MutableList<Request>): CdnClient {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:10
            #EXT-X-MEDIA-SEQUENCE:0
            #EXTINF:10,
            segment0.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                requests += request
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/vnd.apple.mpegurl")
                    .body(playlist.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                    .build()
            }
            .build()
        return CdnClient(client)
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
        if (closed) throw RejectedExecutionException("ManualIo is shut down")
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
