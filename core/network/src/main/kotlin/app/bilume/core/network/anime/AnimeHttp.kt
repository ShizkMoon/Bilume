package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.network.BiliErrorMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Executor

internal fun animeHttpErrorKind(status: Int): ApiErrorKind = when (status) {
    401 -> ApiErrorKind.Unauthorized
    403 -> ApiErrorKind.Forbidden
    404 -> ApiErrorKind.NotFound
    429 -> ApiErrorKind.RateLimited
    in 500..599 -> ApiErrorKind.Server
    else -> ApiErrorKind.Unknown
}

internal fun animeHttpException(status: Int, prefix: String): AppException = AppException(
    AppError.Api(
        code = status,
        message = "$prefix (HTTP $status)",
        kind = animeHttpErrorKind(status),
    ),
)

internal fun Throwable.toAnimeAppException(): AppException = when (this) {
    is AppException -> this
    else -> AppException(BiliErrorMapper.mapThrowable(this), this)
}

private val RESPONSE_READ_EXECUTOR: Executor = Dispatchers.IO.asExecutor()

/**
 * 执行请求并在协程取消时取消 OkHttp [Call]；响应体读取派发到 IO 线程，不阻塞 OkHttp 回调线程。
 * 非 2xx 不读取响应体；响应体超过 [maxBytes] 时返回 [AppError.Parse]；网络异常按现有映射归类。
 */
internal suspend fun OkHttpClient.fetchBoundedText(
    request: Request,
    maxBytes: Long,
    path: String,
    errorPrefix: String,
): String = suspendCancellableCoroutine { continuation ->
    val call = newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(e.toAnimeAppException())
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) {
                    response.close()
                    return
                }
                try {
                    RESPONSE_READ_EXECUTOR.execute {
                        val outcome = try {
                            Result.success(readBoundedResponse(response, maxBytes, path, errorPrefix))
                        } catch (throwable: Throwable) {
                            Result.failure(throwable)
                        }
                        if (!continuation.isActive) return@execute
                        outcome.fold(
                            onSuccess = { continuation.resume(it) },
                            onFailure = { continuation.resumeWithException(it.toAnimeAppException()) },
                        )
                    }
                } catch (throwable: Throwable) {
                    response.close()
                    if (continuation.isActive) {
                        continuation.resumeWithException(throwable.toAnimeAppException())
                    }
                }
            }
        },
    )
}

private fun readBoundedResponse(
    response: Response,
    maxBytes: Long,
    path: String,
    errorPrefix: String,
): String = response.use { resp ->
    if (resp.code !in 200..299) {
        throw animeHttpException(resp.code, errorPrefix)
    }
    val body = resp.body
    if (body.contentLength() > maxBytes) throw oversizeResponse(path, maxBytes)
    val bytes = body.byteStream().use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) throw oversizeResponse(path, maxBytes)
            output.write(buffer, 0, read)
        }
        output.toByteArray()
    }
    bytes.toString(Charsets.UTF_8)
}

private fun oversizeResponse(path: String, maxBytes: Long): AppException = AppException(
    AppError.Parse(path, "响应超过 ${maxBytes / (1024 * 1024)} MiB 限制"),
)
