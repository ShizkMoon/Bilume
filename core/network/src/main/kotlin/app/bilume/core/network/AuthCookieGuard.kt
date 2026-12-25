package app.bilume.core.network

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext

internal const val AUTH_EPOCH_HEADER = "X-Bilume-Auth-Epoch"

/**
 * 认证 epoch 守卫：会话切换（登录提交、登出、登录失效）递增 epoch，
 * 每个认证敏感请求在发出时捕获 epoch，响应 Cookie 写入前在同一把锁内校验。
 *
 * 校验与写入必须通过 [writeIfCurrent] 原子完成，保证失效请求的 Cookie 全部拒绝，
 * 不会在登出清空或新登录写入之后落库。
 */
class AuthCookieGuard {
    private val lock = Any()
    private var epoch: Long = 0L

    internal class EpochElement(
        val epoch: Long,
    ) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<EpochElement>
    }

    fun currentEpoch(): Long = synchronized(lock) { epoch }

    fun capture(): Long = currentEpoch()

    fun advance(): Long = synchronized(lock) {
        epoch += 1L
        epoch
    }

    fun advanceIfCurrent(expected: Long): Boolean = synchronized(lock) {
        if (epoch != expected) return false
        epoch += 1L
        true
    }

    /**
     * 把一次登录尝试/刷新流程绑定到启动时的 epoch；流程内请求即使在新会话开始后才发出，
     * 也按旧 epoch 校验并拒绝 Cookie 写入。
     */
    fun epochContext(epoch: Long): CoroutineContext = EpochElement(epoch)

    /**
     * 当前协程绑定了认证流程 epoch 时返回绑定的旧 epoch，否则取当前最新 epoch；
     * 用于网络层在发送请求/写回 JSON Cookie 前固定本次流程的校验值。
     */
    suspend fun sendingEpoch(): Long =
        currentCoroutineContext()[EpochElement]?.epoch ?: capture()

    /**
     * 当前 epoch 等于 [expected] 时执行 [block] 并返回其结果；否则不执行并返回 null。
     */
    fun <T> writeIfCurrent(expected: Long, block: () -> T): T? = synchronized(lock) {
        if (epoch != expected) {
            null
        } else {
            block()
        }
    }
}

/**
 * 请求发送时记录 guard epoch，并通过 [BiliCookieJar.withRequestEpoch] 绑定到本次 OkHttp 调用，
 * 使响应 Set-Cookie 写入与 epoch 校验在同一临界区完成。
 *
 * 认证流程绑定在协程上下文时，[ApiClient] 会把该 epoch 放入内部请求头，确保 OkHttp 线程
 * 也按流程启动时的 epoch 校验，而不是按当前最新 epoch 放行旧流程后发出的请求。
 */
internal class AuthCookieEpochInterceptor(
    private val jar: BiliCookieJar,
) : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val original = chain.request()
        val rawHeader = original.header(AUTH_EPOCH_HEADER)
        val request = if (rawHeader != null) {
            original.newBuilder().removeHeader(AUTH_EPOCH_HEADER).build()
        } else {
            original
        }
        val epoch = rawHeader?.toLongOrNull() ?: jar.authGuard.capture()
        return jar.withRequestEpoch(epoch) { chain.proceed(request) }
    }
}
