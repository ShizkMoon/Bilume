package app.bilume.core.network

import app.bilume.core.common.AppResult
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.parameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.Closeable
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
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
    val retryAfterRaw: String? = null,
) {
    fun bodyText(): String = body.toString(Charsets.UTF_8)

    /** 只解码前缀字节，避免为错误摘要解析超大响应体。 */
    fun bodySnippet(maxChars: Int = 200): String {
        if (body.isEmpty() || maxChars <= 0) return ""
        val maxBytes = (maxChars * 4).coerceAtMost(body.size)
        return body.decodeToString(startIndex = 0, endIndex = maxBytes).take(maxChars)
    }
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
 * - 412/429 不自动重试：记录共享冷却窗口（尊重 Retry-After，封顶 10s），
 *   后续请求在窗口内先等待再发出，等待可被取消。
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
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val ownsHttpClient: Boolean = true,
) : Closeable {

    private val riskLock = Any()
    private var riskCooldownUntilMs = 0L
    private var consecutiveRiskHits = 0

    suspend fun get(
        url: String,
        params: List<Pair<String, String>> = emptyList(),
        headers: Map<String, String> = emptyMap(),
    ): AppResult<RawResponse> {
        val authEpoch = currentCoroutineContext()[AuthCookieGuard.EpochElement]?.epoch
        return execute(retryable = true) {
            httpClient.request {
                method = HttpMethod.Get
                url(url)
                params.forEach { (key, value) -> parameter(key, value) }
                mergedHeaders(headers, includeOrigin = false).forEach { (key, value) -> header(key, value) }
                if (authEpoch != null) header(AUTH_EPOCH_HEADER, authEpoch.toString())
            }.toRawResponse()
        }
    }

    suspend fun postForm(
        url: String,
        form: List<Pair<String, String>>,
        query: List<Pair<String, String>> = emptyList(),
        headers: Map<String, String> = emptyMap(),
        includeOrigin: Boolean = true,
    ): AppResult<RawResponse> {
        val authEpoch = currentCoroutineContext()[AuthCookieGuard.EpochElement]?.epoch
        return execute(retryable = false) {
            httpClient.submitForm(
                url = url,
                formParameters = parameters {
                    form.forEach { (key, value) -> append(key, value) }
                },
            ) {
                query.forEach { (key, value) -> parameter(key, value) }
                mergedHeaders(headers, includeOrigin = includeOrigin).forEach { (key, value) -> header(key, value) }
                if (authEpoch != null) header(AUTH_EPOCH_HEADER, authEpoch.toString())
            }.toRawResponse()
        }
    }

    /** JSON POST，用于动态点赞等要求 JSON 请求体的写端点；写操作不自动重试。 */
    suspend fun postJson(
        url: String,
        body: String,
        query: List<Pair<String, String>> = emptyList(),
        headers: Map<String, String> = emptyMap(),
        includeOrigin: Boolean = true,
    ): AppResult<RawResponse> {
        val authEpoch = currentCoroutineContext()[AuthCookieGuard.EpochElement]?.epoch
        return execute(retryable = false) {
            httpClient.request {
                method = HttpMethod.Post
                url(url)
                query.forEach { (key, value) -> parameter(key, value) }
                mergedHeaders(headers, includeOrigin = includeOrigin).forEach { (key, value) -> header(key, value) }
                if (authEpoch != null) header(AUTH_EPOCH_HEADER, authEpoch.toString())
                contentType(ContentType.Application.Json)
                setBody(body)
            }.toRawResponse()
        }
    }

    private suspend fun execute(
        retryable: Boolean,
        request: suspend () -> RawResponse,
    ): AppResult<RawResponse> {
        var retryIndex = 0
        while (true) {
            awaitRiskCooldown()
            val outcome: AppResult<RawResponse> = try {
                val response = request()
                if (response.status in 200..299) {
                    resetRiskBackoff()
                    AppResult.Success(response)
                } else {
                    if (response.status == HTTP_RISK_CONTROL || response.status == HTTP_TOO_MANY_REQUESTS) {
                        registerRiskCooldown(response)
                    }
                    AppResult.Failure(BiliErrorMapper.mapHttpStatus(response.status, response.bodySnippet()))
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
        retryAfterRaw = headers[HttpHeaders.RetryAfter],
    )

    private suspend fun awaitRiskCooldown() {
        val waitMs = synchronized(riskLock) {
            (riskCooldownUntilMs - clockMs()).coerceAtMost(ProtocolConfig.RISK_CONTROL_MAX_COOLDOWN_MS)
        }
        if (waitMs > 0L) sleeper(waitMs)
    }

    private fun registerRiskCooldown(response: RawResponse) {
        val now = clockMs()
        val retryAfterMs = parseRetryAfterMs(response.retryAfterRaw, now)
        synchronized(riskLock) {
            consecutiveRiskHits = (consecutiveRiskHits + 1).coerceAtMost(30)
            val backoffMs = if (retryAfterMs != null) {
                retryAfterMs.coerceAtMost(ProtocolConfig.RISK_CONTROL_MAX_COOLDOWN_MS)
            } else {
                val shift = (consecutiveRiskHits - 1).coerceIn(0, 30)
                (ProtocolConfig.RISK_CONTROL_BASE_COOLDOWN_MS shl shift)
                    .coerceAtMost(ProtocolConfig.RISK_CONTROL_MAX_COOLDOWN_MS)
            }
            val until = now + backoffMs
            if (until > riskCooldownUntilMs) riskCooldownUntilMs = until
        }
    }

    private fun resetRiskBackoff() {
        synchronized(riskLock) { consecutiveRiskHits = 0 }
    }

    private fun parseRetryAfterMs(raw: String?, nowMs: Long): Long? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        trimmed.toLongOrNull()?.let { seconds ->
            if (seconds <= 0L) return 0L
            val cappedSeconds = seconds.coerceAtMost(Long.MAX_VALUE / 1_000L)
            return cappedSeconds * 1_000L
        }
        return try {
            val targetMs = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
            (targetMs - nowMs).coerceAtLeast(0L)
        } catch (_: DateTimeParseException) {
            null
        }
    }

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

    private companion object {
        const val HTTP_RISK_CONTROL = 412
        const val HTTP_TOO_MANY_REQUESTS = 429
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
        resources: NetworkResources? = null,
        dns: Dns? = null,
        dispatcher: Dispatcher? = null,
        connectionPool: ConnectionPool? = null,
        preconfigured: OkHttpClient? = null,
    ): HttpClient = if (engine == null) {
        val okHttpClient = preconfigured ?: createOkHttpClient(
            cookieJar = cookieJar,
            timeouts = timeouts,
            resources = resources,
            dns = dns,
            dispatcher = dispatcher,
            connectionPool = connectionPool,
        )
        HttpClient(OkHttp) {
            engine {
                // OkHttpConfig.preconfigured 让 Ktor 复用已注入共享 Dispatcher/连接池/DNS 的客户端。
                // Ktor 会对 preconfigured 再 newBuilder()，共享资源按引用保留；HttpTimeout 仍由 Ktor 每请求应用。
                this.preconfigured = okHttpClient
            }
            installCommon(timeouts)
        }
    } else {
        HttpClient(engine) {
            installCommon(timeouts)
        }
    }

    /**
     * 构建 API 专用 OkHttpClient（带 [cookieJar] 与 API 超时）。
     *
     * 传入 [resources] 或其 [dns]/[dispatcher]/[connectionPool] 时共享这些资源；显式参数优先于 [resources]。
     */
    internal fun createOkHttpClient(
        cookieJar: CookieJar,
        timeouts: HttpTimeouts = HttpTimeouts(),
        resources: NetworkResources? = null,
        dns: Dns? = null,
        dispatcher: Dispatcher? = null,
        connectionPool: ConnectionPool? = null,
    ): OkHttpClient {
        val builder = resources?.okHttpClientBuilder() ?: OkHttpClient.Builder()
        (cookieJar as? BiliCookieJar)?.let { builder.addInterceptor(AuthCookieEpochInterceptor(it)) }
        dns?.let { builder.dns(it) }
        dispatcher?.let { builder.dispatcher(it) }
        connectionPool?.let { builder.connectionPool(it) }
        return builder
            .cookieJar(cookieJar)
            .cache(null)
            .retryOnConnectionFailure(false)
            .connectTimeout(timeouts.connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeouts.socketTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeouts.socketTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun HttpClientConfig<*>.installCommon(timeouts: HttpTimeouts) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = timeouts.connectTimeoutMs
            requestTimeoutMillis = timeouts.requestTimeoutMs
            socketTimeoutMillis = timeouts.socketTimeoutMs
        }
    }
}
