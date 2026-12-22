package app.bilume.core.network

import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.Closeable
import java.util.concurrent.TimeUnit

/**
 * CDN / 图片 / 字幕客户端（OkHttp）。
 *
 * - 不安装 CookieJar（[CookieJar.NO_COOKIES]），任何情况下都不携带 Cookie。
 * - 统一附加 UA 与 `Referer: https://www.bilibili.com/`；调用方已设置时不覆盖。
 * - 无响应缓存；连接、读写超时与 API 请求分开设置（docs/technical-design.md §5.1）。
 */
class CdnClient(
    private val client: OkHttpClient = createOkHttpClient(),
) : Closeable {
    val okHttpClient: OkHttpClient
        get() = client

    fun newCall(request: Request): Call = client.newCall(request)

    fun get(url: String): Response = newCall(Request.Builder().url(url.toHttpUrl()).build()).execute()

    override fun close() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    companion object {
        fun createOkHttpClient(
            connectTimeoutMs: Long = ProtocolConfig.CDN_CONNECT_TIMEOUT_MS,
            readTimeoutMs: Long = ProtocolConfig.CDN_READ_TIMEOUT_MS,
            writeTimeoutMs: Long = ProtocolConfig.CDN_WRITE_TIMEOUT_MS,
            callTimeoutMs: Long = ProtocolConfig.CDN_CALL_TIMEOUT_MS,
            userAgent: String = ProtocolConfig.DEFAULT_USER_AGENT,
            referer: String = ProtocolConfig.DEFAULT_REFERER,
        ): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .cache(null)
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(writeTimeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder()
                if (original.header("User-Agent") == null) {
                    builder.header("User-Agent", userAgent)
                }
                if (original.header("Referer") == null) {
                    builder.header("Referer", referer)
                }
                chain.proceed(builder.build())
            }
            .build()
    }
}
