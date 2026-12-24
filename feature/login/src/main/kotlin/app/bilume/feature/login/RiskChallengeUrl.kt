package app.bilume.feature.login

import java.net.URI
import java.net.URLDecoder

/** 从风控验证 URL 的 query 中提取 safecenter 参数。 */
internal data class RiskChallengeParams(
    val tmpToken: String,
    val requestId: String,
    val source: String,
)

internal fun parseRiskChallengeUrl(url: String?): RiskChallengeParams? {
    val raw = url?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val rawQuery = try {
        URI(raw).rawQuery
    } catch (_: Exception) {
        null
    } ?: return null
    val values = HashMap<String, String>()
    for (part in rawQuery.split('&')) {
        if (part.isEmpty()) continue
        val index = part.indexOf('=')
        val name = decode(if (index >= 0) part.substring(0, index) else part)
        val value = if (index >= 0) decode(part.substring(index + 1)) else ""
        values[name] = value
    }
    val tmpToken = values["tmp_token"]?.takeIf { it.isNotBlank() } ?: return null
    val requestId = values["request_id"]?.takeIf { it.isNotBlank() } ?: return null
    val source = values["source"]?.takeIf { it.isNotBlank() } ?: "risk"
    return RiskChallengeParams(tmpToken = tmpToken, requestId = requestId, source = source)
}

private fun decode(value: String): String = try {
    URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8.name())
} catch (_: Exception) {
    value
}
