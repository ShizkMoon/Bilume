package app.bilume.core.network

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.Closeable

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
    private val shortLinkResolver: ShortLinkResolver,
    private val shortLinkClient: OkHttpClient,
    private val dispatcherProvider: DispatcherProvider,
) : Closeable {
    /**
     * 解析 `https://b23.tv/` 或 `https://www.b23.tv/` 短链为最终 B 站 URL。
     *
     * 使用独立无 Cookie 的 OkHttpClient 跟随重定向；输入与最终落点主机不在白名单时返回
     * [AppError.Parse]，网络与超时失败由 [BiliErrorMapper.mapThrowable] 映射。
     */
    suspend fun resolveShortLink(url: String): AppResult<String> =
        withContext(dispatcherProvider.io) { shortLinkResolver.resolve(url) }

    override fun close() {
        apiClient.close()
        cdnClient.close()
        shortLinkClient.dispatcher.executorService.shutdown()
        shortLinkClient.connectionPool.evictAll()
    }

    companion object {
        fun create(
            cookieStore: CookieStore = InMemoryCookieStore(),
            wbiKeyStore: WbiKeyStore = InMemoryWbiKeyStore(),
            dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
            engine: HttpClientEngine? = null,
            cdnClient: CdnClient = CdnClient(),
            timeouts: HttpTimeouts = HttpTimeouts(),
            retryPolicy: RetryPolicy = RetryPolicy(),
            sleeper: suspend (Long) -> Unit = { delay(it) },
            clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
            clockMillis: () -> Long = { System.currentTimeMillis() },
            onAuthRequired: (AppError) -> Unit = {},
            shortLinkClient: OkHttpClient = ShortLinkResolver.createOkHttpClient(),
        ): BiliNetwork {
            val cookieJar = BiliCookieJar(cookieStore, nowMs = clockMillis)
            val httpClient = ApiClientFactory.createHttpClient(
                cookieJar = cookieJar,
                engine = engine,
                timeouts = timeouts,
            )
            val apiClient = ApiClient(
                httpClient = httpClient,
                retryPolicy = retryPolicy,
                sleeper = sleeper,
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
            return BiliNetwork(
                cookieJar = cookieJar,
                wbiKeyStore = wbiKeyStore,
                apiClient = apiClient,
                cdnClient = cdnClient,
                api = api,
                shortLinkResolver = ShortLinkResolver(shortLinkClient),
                shortLinkClient = shortLinkClient,
                dispatcherProvider = dispatcherProvider,
            )
        }
    }
}
