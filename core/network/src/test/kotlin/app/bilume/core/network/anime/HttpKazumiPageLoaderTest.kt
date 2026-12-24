package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import java.util.concurrent.TimeUnit

class HttpKazumiPageLoaderTest {
    private fun withServer(block: suspend (MockWebServer, HttpKazumiPageLoader) -> Unit) = runTest {
        val server = MockWebServer()
        server.start()
        try {
            block(server, HttpKazumiPageLoader(OkHttpClient()))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `load sends get with caller headers and returns body`() = withServer { server, loader ->
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))

        val result = loader.load(
            KazumiPageRequest(
                url = server.url("/search?wd=abc").toString(),
                headers = mapOf(
                    "User-Agent" to "RuleUA/1.0",
                    "Referer" to "https://ref.example/",
                    "Accept-Language" to "zh-CN,zh;q=0.9",
                ),
            ),
        )

        assertEquals(AppResult.Success("<html>ok</html>"), result)
        val recorded = assertNotNull(server.takeRequest())
        assertEquals("GET", recorded.method)
        assertEquals("/search?wd=abc", recorded.path)
        assertEquals("RuleUA/1.0", recorded.getHeader("User-Agent"))
        assertEquals("https://ref.example/", recorded.getHeader("Referer"))
        assertEquals("zh-CN,zh;q=0.9", recorded.getHeader("Accept-Language"))
        assertEquals("", recorded.body.readUtf8())
    }

    @Test
    fun `load posts form body when form body is non empty`() = withServer { server, loader ->
        server.enqueue(MockResponse().setResponseCode(200).setBody("posted"))

        val result = loader.load(
            KazumiPageRequest(
                url = server.url("/search").toString(),
                headers = mapOf("User-Agent" to "RuleUA/1.0"),
                formBody = linkedMapOf("wd" to "进击 的巨人", "page" to "1"),
            ),
        )

        assertEquals(AppResult.Success("posted"), result)
        val recorded = assertNotNull(server.takeRequest())
        assertEquals("POST", recorded.method)
        assertEquals("/search", recorded.path)
        assertTrue(recorded.getHeader("Content-Type").orEmpty().startsWith("application/x-www-form-urlencoded"))
        assertEquals(
            "wd=%E8%BF%9B%E5%87%BB+%E7%9A%84%E5%B7%A8%E4%BA%BA&page=1",
            recorded.body.readUtf8(),
        )
    }

    @Test
    fun `load keeps get when form body map is empty`() = withServer { server, loader ->
        server.enqueue(MockResponse().setResponseCode(200).setBody("empty-form"))

        val result = loader.load(
            KazumiPageRequest(
                url = server.url("/search").toString(),
                headers = emptyMap(),
                formBody = emptyMap(),
            ),
        )

        assertEquals(AppResult.Success("empty-form"), result)
        val recorded = assertNotNull(server.takeRequest())
        assertEquals("GET", recorded.method)
    }

    @Test
    fun `load rejects non 2xx response`() = withServer { server, loader ->
        server.enqueue(MockResponse().setResponseCode(403).setBody("forbidden"))

        val result = loader.load(
            KazumiPageRequest(url = server.url("/page").toString(), headers = emptyMap()),
        )

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
        assertEquals(403, error.code)
        assertEquals("页面请求失败 (HTTP 403)", error.message)
        assertEquals(ApiErrorKind.Forbidden, error.kind)
    }

    @Test
    fun `load rejects non http url without sending a request`() = withServer { server, loader ->
        val result = loader.load(
            KazumiPageRequest(url = "ftp://example.com/page", headers = emptyMap()),
        )

        assertTrue(result is AppResult.Failure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `load rejects page larger than four mebibytes`() = withServer { server, loader ->
        val oversized = "x".repeat((HttpKazumiPageLoader.MAX_PAGE_BYTES + 1L).toInt())
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(oversized, 64 * 1024))

        val result = loader.load(
            KazumiPageRequest(url = server.url("/big").toString(), headers = emptyMap()),
        )

        val error = assertIs<AppError.Parse>(assertIs<AppResult.Failure>(result).error)
        assertEquals("kazumiPage", error.path)
        assertTrue(error.cause.contains("MiB"))
    }

    @Test
    fun `load cancels okhttp call when coroutine is cancelled during body read`() = runBlocking {
        val canceled = CompletableDeferred<Unit>()
        val client = OkHttpClient.Builder()
            .eventListener(
                object : EventListener() {
                    override fun canceled(call: Call) {
                        canceled.complete(Unit)
                    }
                },
            )
            .build()
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("<html>slow</html>")
                    .setBodyDelay(10, TimeUnit.SECONDS),
            )
            val loader = HttpKazumiPageLoader(client)
            val job = launch(Dispatchers.Default) {
                loader.load(KazumiPageRequest(url = server.url("/slow").toString(), headers = emptyMap()))
            }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))

            withTimeout(5_000L) { job.cancelAndJoin() }
            withTimeout(5_000L) { canceled.await() }
            assertTrue(job.isCancelled)
        } finally {
            server.shutdown()
        }
    }
}
