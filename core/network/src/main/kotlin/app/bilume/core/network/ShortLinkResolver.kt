package app.bilume.core.network

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import kotlinx.coroutines.CancellationException
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * b23.tv 短链解析器。
 *
 * 使用独立的无 Cookie OkHttpClient（[CookieJar.NO_COOKIES]，`followRedirects=true`），
 * 仅接受 `https://b23.tv/...` 与 `https://www.b23.tv/...`，最终落点必须位于
 * `bilibili.com` / `www.bilibili.com` / `m.bilibili.com`。
 */
internal class ShortLinkResolver(
    private val client: OkHttpClient = createOkHttpClient(),
) {
    fun resolve(rawUrl: String): AppResult<String> {
        val input = parseInput(rawUrl)
            ?: return AppResult.Failure(AppError.Parse(PATH, "短链地址不在白名单"))
        val request = Request.Builder()
            .url(input)
            .header("User-Agent", ProtocolConfig.DEFAULT_USER_AGENT)
            .header("Referer", ProtocolConfig.DEFAULT_REFERER)
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (response.code !in 200..399) {
                    return AppResult.Failure(
                        BiliErrorMapper.mapHttpStatus(response.code, response.body.string()),
                    )
                }
                val location = response.header("Location")
                val finalUrl = if (response.code in 300..399 && location != null) {
                    response.request.url.resolve(location)
                } else {
                    response.request.url
                }
                if (finalUrl == null || !isAllowedTarget(finalUrl)) {
                    return AppResult.Failure(
                        AppError.Parse(
                            PATH,
                            "短链落点主机不在白名单: ${finalUrl?.host ?: location.orEmpty()}",
                        ),
                    )
                }
                AppResult.Success(finalUrl.toString())
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            AppResult.Failure(BiliErrorMapper.mapThrowable(throwable))
        }
    }

    private fun parseInput(raw: String): HttpUrl? {
        if (raw.isEmpty() || raw.length > MAX_URL_LENGTH) return null
        if (raw.any { it.isISOControl() || it.isWhitespace() || it == '\\' }) return null
        val url = raw.toHttpUrlOrNull() ?: return null
        if (url.scheme != "https") return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (url.port != 443) return null
        val host = url.host.lowercase(Locale.ROOT)
        if (host != "b23.tv" && host != "www.b23.tv") return null
        if (url.encodedPath.isEmpty() || url.encodedPath == "/") return null
        return url
    }

    private fun isAllowedTarget(url: HttpUrl): Boolean {
        if (url.scheme != "https") return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        if (url.port != 443) return false
        return url.host.lowercase(Locale.ROOT) in ALLOWED_TARGET_HOSTS
    }

    companion object {
        private const val PATH = "shortLink"
        private const val MAX_URL_LENGTH = 2_048
        private val ALLOWED_TARGET_HOSTS = setOf(
            "bilibili.com",
            "www.bilibili.com",
            "m.bilibili.com",
        )

        fun createOkHttpClient(
            connectTimeoutMs: Long = ProtocolConfig.CONNECT_TIMEOUT_MS,
            readTimeoutMs: Long = ProtocolConfig.SOCKET_TIMEOUT_MS,
            writeTimeoutMs: Long = ProtocolConfig.SOCKET_TIMEOUT_MS,
            callTimeoutMs: Long = ProtocolConfig.REQUEST_TIMEOUT_MS,
            resources: NetworkResources? = null,
            dns: Dns? = null,
        ): OkHttpClient = (resources?.okHttpClientBuilder() ?: OkHttpClient.Builder())
            .apply { dns?.let { this.dns(it) } }
            .cookieJar(CookieJar.NO_COOKIES)
            .cache(null)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(false)
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(writeTimeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
    }
}
