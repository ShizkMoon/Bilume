package app.bilume.core.network.anime

import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.runCatchingApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 一次 Kazumi 页面抓取请求。
 */
data class KazumiPageRequest(
    val url: String,
    val headers: Map<String, String>,
    val formBody: Map<String, String>? = null,
)

interface KazumiPageLoader {
    suspend fun load(request: KazumiPageRequest): AppResult<String>
}

class HttpKazumiPageLoader(private val httpClient: OkHttpClient) : KazumiPageLoader {
    override suspend fun load(request: KazumiPageRequest): AppResult<String> = runCatchingApp {
        withContext(Dispatchers.IO) {
            val httpUrl = request.url.trim().toHttpUrlOrNull()
                ?: throw AppException(AppError.Parse(PATH, "无效的页面地址"))
            if (httpUrl.scheme != "http" && httpUrl.scheme != "https") {
                throw AppException(AppError.Parse(PATH, "仅支持 http/https 地址"))
            }
            val builder = try {
                Request.Builder().url(httpUrl).apply {
                    request.headers.forEach { (name, value) -> header(name, value) }
                }
            } catch (throwable: Throwable) {
                throw AppException(AppError.Parse(PATH, throwable.message ?: "请求头无效"), throwable)
            }
            val formBody = request.formBody?.takeIf { it.isNotEmpty() }
            if (formBody != null) {
                val body = FormBody.Builder().apply {
                    formBody.forEach { (name, value) -> add(name, value) }
                }.build()
                builder.post(body)
            } else {
                builder.get()
            }
            val built = builder.build()
            httpClient.fetchBoundedText(
                request = built,
                maxBytes = MAX_PAGE_BYTES,
                path = PATH,
                errorPrefix = "页面请求失败",
            )
        }
    }

    companion object {
        private const val PATH = "kazumiPage"

        /** Kazumi 页面响应体上限：4 MiB，正常页面远小于该值；超限拒绝以防异常大响应占满内存。 */
        internal const val MAX_PAGE_BYTES: Long = 4L * 1024L * 1024L
    }
}
