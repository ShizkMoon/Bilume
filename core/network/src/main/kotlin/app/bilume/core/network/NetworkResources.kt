package app.bilume.core.network

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 共享网络资源所有者：一个 [Dispatcher]、一个 [ConnectionPool]、一个 [dns]（默认 [CachingDns]）。
 *
 * API、CDN、短链客户端通过 [okHttpClientBuilder] 派生各自客户端，共享连接池、调度器与 DNS 缓存，
 * 同时保留各自的 CookieJar、超时与重试策略。调用方负责在容器销毁时 [close]。
 *
 * 当 [NetworkResources] 由外部注入 [BiliNetwork] 时，所有权归注入方；[BiliNetwork.close] 不会释放它。
 */
class NetworkResources(
    val dns: Dns = CachingDns(),
    val dispatcher: Dispatcher = Dispatcher(),
    val connectionPool: ConnectionPool = ConnectionPool(),
    private val ownsResources: Boolean = true,
) : Closeable {

    private val closed = AtomicBoolean(false)

    /** 派生共享资源的 OkHttpClient.Builder；各客户端在其上覆盖 CookieJar、超时与拦截器。 */
    fun okHttpClientBuilder(): OkHttpClient.Builder =
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(connectionPool)
            .dns(dns)

    /** 网络切换后可调用：清空 DNS 正负缓存并阻止旧 in-flight 写回。 */
    fun invalidateDns() {
        (dns as? CachingDns)?.invalidate()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (!ownsResources) return
        dispatcher.executorService.shutdown()
        connectionPool.evictAll()
        invalidateDns()
    }
}
