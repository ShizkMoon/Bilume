package app.bilume.core.network

import app.bilume.core.common.AppResult
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.CookieJar
import java.io.Closeable
import java.util.concurrent.TimeUnit
import kotlin.random.Random

data class HttpTimeouts(
    val connectTimeoutMs: Long = ProtocolConfig.CONNECT_TIMEOUT_MS,
    val requestTimeoutMs: Long = ProtocolConfig.REQUEST_TIMEOUT_MS,
    val socketTimeoutMs: Long = ProtocolConfig.SOCKET_TIMEOUT_MS,
)

data class RawResponse(
    val status: Int,
    val body: ByteArray,
    val contentType: String? = null,
) {
    fun bodyText(): String = body.toString(Charsets.UTF_8)
}

/**
 * 幂等 GET 重试策略：最多 2 次重试，退避 300ms、900ms，各自叠加 0..[jitterMaxMs] 抖动。
 */
data class RetryPolicy(
    val maxRetries: Int = ProtocolConfig.MAX_GET_RETRIES,
    val backoffMs: List<Long> = ProtocolConfig.GET_RETRY_BACKOFF_MS,
    val jitterMaxMs: Long = ProtocolConfig.GET_RETRY_JITTER_MAX_MS,
) {
    fun delayForRetry(retryIndex: Int, jitterMs: Long): Long {
        val base = backoffMs.getOrElse(retryIndex) { backoffMs.lastOrNull() ?: 0L }
        return base + jitterMs.coerceIn(0L, jitterMaxMs)
    }
}

/**
 * API 传输层（Ktor + OkHttp 引擎）。
 *
 * - 仅 GET 允许自动重试（网络/超时/5xx），POST 表单写操作不重试。
 * - 取消（[CancellationException]）立即向上抛出，不重试、不映射为错误。
 * - 非 2xx 与网络异常映射为 [app.bilume.core.common.AppError]。
 * - Cookie 由 Ktor OkHttp 引擎上的 [BiliCookieJar] 处理。
 */
class ApiClient(
    private val httpClient: HttpClient,
    private val retryPolicy: RetryPolicy = RetryPolicy(),
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val jitter: (Long) -> Long = { maxJitterMs ->
        if (maxJitterMs <= 0L) 0L else Random.nextLong(0L, maxJitterMs + 1L)
    },
    private val ownsHttpClient: Boolean = true,
) : Closeable {

    suspend fun get(
        url: String,
        params: List<Pair<String, String>> = emptyList(),
        headers: Map<String, String> = emptyMap(),
    ): AppResult<RawResponse> = execute(retryable = true) {
        httpClient.request {
            method = HttpMethod.Get
            url(url)
            params.forEach { (key, value) -> parameter(key, value) }
            mergedHeaders(headers, includeOrigin = false).forEach { (key, value) -> header(key, value) }
        }.toRawResponse()
    }

    suspend fun postForm(
        url: String,
        form: List<Pair<String, String>>,
        query: List<Pair<String, String>> = emptyList(),
        headers: Map<String, String> = emptyMap(),
    ): AppResult<RawResponse> = execute(retryable = false) {
        httpClient.submitForm(
            url = url,
            formParameters = parameters {
                form.forEach { (key, value) -> append(key, value) }
            },
        ) {
            query.forEach { (key, value) -> parameter(key, value) }
            mergedHeaders(headers, includeOrigin = true).forEach { (key, value) -> header(key, value) }
        }.toRawResponse()
    }

    private suspend fun execute(
        retryable: Boolean,
        request: suspend () -> RawResponse,
    ): AppResult<RawResponse> {
        var retryIndex = 0
        while (true) {
            val outcome: AppResult<RawResponse> = try {
                val response = request()
                if (response.status in 200..299) {
                    AppResult.Success(response)
                } else {
                    AppResult.Failure(BiliErrorMapper.mapHttpStatus(response.status, response.bodyText()))
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                AppResult.Failure(BiliErrorMapper.mapThrowable(throwable))
            }

            if (outcome is AppResult.Success) return outcome
            val failure = outcome as AppResult.Failure
            val shouldRetry = retryable &&
                retryIndex < retryPolicy.maxRetries &&
                failure.error.isRetryableTransportFailure()
            if (!shouldRetry) return outcome

            val delayMs = retryPolicy.delayForRetry(retryIndex, jitter(retryPolicy.jitterMaxMs))
            sleeper(delayMs)
            retryIndex++
        }
    }

    private suspend fun HttpResponse.toRawResponse(): RawResponse = RawResponse(
        status = status.value,
        body = bodyAsBytes(),
        contentType = headers[HttpHeaders.ContentType],
    )

    private fun mergedHeaders(extra: Map<String, String>, includeOrigin: Boolean): Map<String, String> {
        val merged = LinkedHashMap<String, String>()
        merged[HttpHeaders.UserAgent] = ProtocolConfig.DEFAULT_USER_AGENT
        merged["Referer"] = ProtocolConfig.DEFAULT_REFERER
        if (includeOrigin) merged[HttpHeaders.Origin] = ProtocolConfig.DEFAULT_ORIGIN
        for ((key, value) in extra) {
            val existing = merged.keys.firstOrNull { it.equals(key, ignoreCase = true) }
            if (existing != null) merged.remove(existing)
            merged[key] = value
        }
        return merged
    }

    override fun close() {
        if (ownsHttpClient) httpClient.close()
    }
}

/**
 * Hilt-free 工厂：:app 绑定与测试可复用同一套配置。
 */
object ApiClientFactory {
    /**
     * 构建 ApiClient 使用的 Ktor HttpClient。
     *
     * - 未传 [engine] 时使用 OkHttp 引擎：注入 [cookieJar]、关闭缓存与 OkHttp 自动重试（重试由 [ApiClient] 控制）。
     * - 测试可传入 MockEngine 等自定义引擎。
     */
    fun createHttpClient(
        cookieJar: CookieJar,
        engine: HttpClientEngine? = null,
        timeouts: HttpTimeouts = HttpTimeouts(),
        json: kotlinx.serialization.json.Json = BiliJson,
    ): HttpClient = if (engine == null) {
        HttpClient(OkHttp) {
            engine {
                config {
                    cookieJar(cookieJar)
                    cache(null)
                    retryOnConnectionFailure(false)
                    connectTimeout(timeouts.connectTimeoutMs, TimeUnit.MILLISECONDS)
                    readTimeout(timeouts.socketTimeoutMs, TimeUnit.MILLISECONDS)
                    writeTimeout(timeouts.socketTimeoutMs, TimeUnit.MILLISECONDS)
                }
            }
            installCommon(timeouts, json)
        }
    } else {
        HttpClient(engine) {
            installCommon(timeouts, json)
        }
    }

    private fun HttpClientConfig<*>.installCommon(timeouts: HttpTimeouts, json: kotlinx.serialization.json.Json) {
        expectSuccess = false
        install(ContentNegotiation) {
            json(json)
        }
        install(HttpTimeout) {
            connectTimeoutMillis = timeouts.connectTimeoutMs
            requestTimeoutMillis = timeouts.requestTimeoutMs
            socketTimeoutMillis = timeouts.socketTimeoutMs
        }
    }
}
