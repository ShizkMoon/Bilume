package app.bilume.core.network

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hilt-free 网络装配入口，供 :app 绑定与 core:auth 使用。
 *
 * ```kotlin
 * val network = BiliNetwork.create(cookieStore = datastoreSessionStore)
 * val api = network.api
 * val cdnOkHttp = network.cdnClient.okHttpClient // 供 Coil / Media3 复用（无 Cookie）
 * ```
 *
 * 调用方负责在容器销毁时 [close]。`T26` 未冻结接口不在此装配，需显式创建 [T26PendingApi]。
 */
class BiliNetwork private constructor(
    val cookieJar: BiliCookieJar,
    val wbiKeyStore: WbiKeyStore,
    val apiClient: ApiClient,
    val cdnClient: CdnClient,
    val api: BiliApi,
    val writeApi: BiliWriteApi,
    val networkResources: NetworkResources,
    internal val shortLinkClient: OkHttpClient,
    private val shortLinkResolver: ShortLinkResolver,
    private val dispatcherProvider: DispatcherProvider,
    private val ownsNetworkResources: Boolean,
    private val ownsShortLinkClient: Boolean,
) : Closeable {
    private val closed = AtomicBoolean(false)
    val authCookieGuard: AuthCookieGuard
        get() = cookieJar.authGuard
    /**
     * 解析 `https://b23.tv/` 或 `https://www.b23.tv/` 短链为最终 B 站 URL。
     *
     * 使用独立无 Cookie 的 OkHttpClient 跟随重定向；输入与最终落点主机不在白名单时返回
     * [AppError.Parse]，网络与超时失败由 [BiliErrorMapper.mapThrowable] 映射。
     */
    suspend fun resolveShortLink(url: String): AppResult<String> =
        withContext(dispatcherProvider.io) { shortLinkResolver.resolve(url) }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        cookieJar.flush()
        apiClient.close()
        cdnClient.close()
        if (ownsShortLinkClient) {
            shortLinkClient.dispatcher.executorService.shutdown()
            shortLinkClient.connectionPool.evictAll()
        }
        if (ownsNetworkResources) networkResources.close()
    }

    companion object {
        fun create(
            cookieStore: CookieStore = InMemoryCookieStore(),
            wbiKeyStore: WbiKeyStore = InMemoryWbiKeyStore(),
            dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
            engine: HttpClientEngine? = null,
            cdnClient: CdnClient? = null,
            timeouts: HttpTimeouts = HttpTimeouts(),
            retryPolicy: RetryPolicy = RetryPolicy(),
            sleeper: suspend (Long) -> Unit = { delay(it) },
            clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
            clockMillis: () -> Long = { System.currentTimeMillis() },
            onAuthRequired: (AppError, Long) -> Unit = { _, _ -> },
            shortLinkClient: OkHttpClient? = null,
            networkResources: NetworkResources? = null,
            dns: Dns? = null,
            authCookieGuard: AuthCookieGuard = AuthCookieGuard(),
        ): BiliNetwork {
            val resources = networkResources ?: NetworkResources(dns = dns ?: CachingDns())
            val cookieJar = BiliCookieJar(cookieStore, nowMs = clockMillis, authGuard = authCookieGuard)
            val httpClient = ApiClientFactory.createHttpClient(
                cookieJar = cookieJar,
                engine = engine,
                timeouts = timeouts,
                resources = resources,
            )
            val apiClient = ApiClient(
                httpClient = httpClient,
                retryPolicy = retryPolicy,
                sleeper = sleeper,
                clockMs = clockMillis,
                ownsHttpClient = true,
            )
            val api = KtorBiliApi(
                apiClient = apiClient,
                cookieJar = cookieJar,
                wbiKeyStore = wbiKeyStore,
                dispatcherProvider = dispatcherProvider,
                clockSeconds = clockSeconds,
                clockMillis = clockMillis,
                onAuthRequired = onAuthRequired,
            )
            val writeApi = KtorBiliWriteApi(
                apiClient = apiClient,
                cookieJar = cookieJar,
                dispatcherProvider = dispatcherProvider,
                clockSeconds = clockSeconds,
                onAuthRequired = onAuthRequired,
            )
            val resolvedCdn = cdnClient ?: CdnClient.shared(resources)
            val resolvedShortLinkClient = shortLinkClient ?: ShortLinkResolver.createOkHttpClient(resources = resources)
            val ownsShortLink = shortLinkClient != null &&
                resolvedShortLinkClient.dispatcher !== resources.dispatcher &&
                resolvedShortLinkClient.connectionPool !== resources.connectionPool
            return BiliNetwork(
                cookieJar = cookieJar,
                wbiKeyStore = wbiKeyStore,
                apiClient = apiClient,
                cdnClient = resolvedCdn,
                api = api,
                writeApi = writeApi,
                networkResources = resources,
                shortLinkClient = resolvedShortLinkClient,
                shortLinkResolver = ShortLinkResolver(resolvedShortLinkClient),
                dispatcherProvider = dispatcherProvider,
                ownsNetworkResources = networkResources == null,
                ownsShortLinkClient = ownsShortLink,
            )
        }
    }
}
