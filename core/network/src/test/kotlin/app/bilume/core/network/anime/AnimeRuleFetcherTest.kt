package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AnimeRuleFetcherTest {
    private fun withServer(block: suspend (MockWebServer, HttpAnimeRuleFetcher) -> Unit) = runTest {
        val server = MockWebServer()
        server.start()
        try {
            block(server, HttpAnimeRuleFetcher(OkHttpClient()))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `fetch gets rule text with anime user agent and accept header`() = withServer { server, fetcher ->
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("\uFEFF{\"name\":\"rule\"}"),
        )

        val result = fetcher.fetch(server.url("/rules/libvio.json").toString())

        assertEquals(AppResult.Success("{\"name\":\"rule\"}"), result)
        val recorded = assertNotNull(server.takeRequest())
        assertEquals("GET", recorded.method)
        assertEquals("/rules/libvio.json", recorded.path)
        assertEquals(ANIME_USER_AGENT, recorded.getHeader("User-Agent"))
        assertEquals("application/json,text/plain,*/*", recorded.getHeader("Accept"))
    }

    @Test
    fun `fetch rejects non 2xx response`() = withServer { server, fetcher ->
        server.enqueue(MockResponse().setResponseCode(404).setBody("missing"))

        val result = fetcher.fetch(server.url("/rules/missing.json").toString())

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
        assertEquals(404, error.code)
        assertEquals("规则请求失败 (HTTP 404)", error.message)
        assertEquals(ApiErrorKind.NotFound, error.kind)
    }

    @Test
    fun `fetch rejects rule larger than one mebibyte`() = withServer { server, fetcher ->
        val oversized = "x".repeat(1_048_577)
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(oversized, 8192))

        val result = fetcher.fetch(server.url("/rules/big.json").toString())

        assertTrue(result is AppResult.Failure)
    }

    @Test
    fun `fetch rejects non http url without sending a request`() = withServer { server, fetcher ->
        val result = fetcher.fetch("file:///etc/rules.json")

        assertTrue(result is AppResult.Failure)
        assertEquals(0, server.requestCount)
    }
}
