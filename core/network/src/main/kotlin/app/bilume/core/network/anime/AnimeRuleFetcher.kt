package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.runCatchingApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream

/**
 * 拉取 Kazumi 规则 JSON 原始文本。
 */
interface AnimeRuleFetcher {
    suspend fun fetch(url: String): AppResult<String>
}

class HttpAnimeRuleFetcher(private val httpClient: OkHttpClient) : AnimeRuleFetcher {
    override suspend fun fetch(url: String): AppResult<String> = runCatchingApp {
        withContext(Dispatchers.IO) {
            val httpUrl = url.trim().toHttpUrlOrNull()
                ?: throw AppException(AppError.Parse(PATH, "无效的规则地址"))
            if (httpUrl.scheme != "http" && httpUrl.scheme != "https") {
                throw AppException(AppError.Parse(PATH, "仅支持 http/https 地址"))
            }
            val request = Request.Builder()
                .url(httpUrl)
                .header("User-Agent", ANIME_USER_AGENT)
                .header("Accept", "application/json,text/plain,*/*")
                .get()
                .build()
            val bytes = try {
                httpClient.newCall(request).execute().use { response ->
                    if (response.code !in 200..299) {
                        throw animeHttpException(response.code, "规则请求失败")
                    }
                    readBounded(response.body)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                throw throwable.toAnimeAppException()
            }
            bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        }
    }

    private fun readBounded(body: ResponseBody): ByteArray {
        if (body.contentLength() > MAX_RULE_BYTES) {
            throw oversizeException()
        }
        val output = ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_RULE_BYTES) {
                    throw oversizeException()
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    private fun oversizeException(): AppException = AppException(
        AppError.Api(
            code = 413,
            message = "规则文件超过 1 MiB 限制",
            kind = ApiErrorKind.Unknown,
        ),
    )

    companion object {
        private const val PATH = "animeRule"
        private const val MAX_RULE_BYTES = 1_048_576L
    }
}
