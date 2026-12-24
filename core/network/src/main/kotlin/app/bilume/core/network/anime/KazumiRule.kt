package app.bilume.core.network.anime

import app.bilume.core.network.boolOrNull
import app.bilume.core.network.stringOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Kazumi 规则 JSON 的解析结果摘要。
 */
data class KazumiRuleSummary(
    val name: String,
    val version: String,
    val author: String,
    val baseUrl: String,
    val searchUrl: String,
    val referer: String,
    val userAgent: String,
    val usePost: Boolean,
    val useWebview: Boolean,
    val searchList: String,
    val searchName: String,
    val searchResult: String,
    val chapterRoads: String,
    val chapterResult: String,
)

object KazumiRuleParser {
    private val ruleJson: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val ORIGIN_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://[^/?#]+)")

    fun parse(json: String): Result<KazumiRuleSummary> = runCatching {
        val root = try {
            ruleJson.parseToJsonElement(json.removePrefix("\uFEFF"))
        } catch (throwable: Throwable) {
            throw IllegalArgumentException("规则不是合法的 JSON", throwable)
        } as? JsonObject ?: throw IllegalArgumentException("规则不是 JSON 对象")

        fun required(field: String): String {
            val value = root.stringOrNull(field)?.trim()
            if (value.isNullOrEmpty()) {
                throw IllegalArgumentException("规则缺少字段: $field")
            }
            return value
        }

        val name = required("name")
        val searchUrl = required("searchURL")
        val searchList = required("searchList")
        val searchName = required("searchName")
        val searchResult = required("searchResult")
        val chapterResult = required("chapterResult")
        val rawBaseUrl = root.stringOrNull("baseURL")?.trim().orEmpty()
        val baseUrl = rawBaseUrl.ifBlank { deriveBaseUrl(searchUrl) }
        val author = root.stringOrNull("author")?.trim().orEmpty()
            .ifBlank { root.stringOrNull("user")?.trim().orEmpty() }
        val useWebview = root.boolOrNull("useWebview")
            ?: root.boolOrNull("useWebView")
            ?: false

        KazumiRuleSummary(
            name = name,
            version = root.stringOrNull("version")?.trim().orEmpty(),
            author = author,
            baseUrl = baseUrl,
            searchUrl = searchUrl,
            referer = root.stringOrNull("referer")?.trim().orEmpty(),
            userAgent = root.stringOrNull("userAgent")?.trim().orEmpty(),
            usePost = root.boolOrNull("usePost") ?: false,
            useWebview = useWebview,
            searchList = searchList,
            searchName = searchName,
            searchResult = searchResult,
            chapterRoads = root.stringOrNull("chapterRoads")?.trim().orEmpty(),
            chapterResult = chapterResult,
        )
    }

    private fun deriveBaseUrl(searchUrl: String): String {
        val origin = ORIGIN_REGEX.find(searchUrl.trim())?.groupValues?.getOrNull(1) ?: return ""
        return "$origin/"
    }
}
