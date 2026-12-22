package app.bilume.feature.search

/** 一段搜索标题文本，[highlighted] 为 true 时用主题主色强调匹配关键词。 */
data class HighlightSegment(
    val text: String,
    val highlighted: Boolean,
)

private val HTML_TAG = Regex("<[A-Za-z/!][^>]*>")
private val HTML_ENTITY = Regex("&(amp|lt|gt|quot|#39|nbsp);")

/**
 * 清理搜索接口返回的 HTML 片段：去掉标签并还原常见实体。
 *
 * 结果只作为纯文本交给 Compose 渲染，不解析 HTML、不执行脚本。
 */
fun sanitizeSearchText(raw: String): String {
    if (raw.isEmpty()) return ""
    val stripped = HTML_TAG.replace(raw, "")
    return HTML_ENTITY.replace(stripped) { match ->
        when (match.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "#39" -> "'"
            "nbsp" -> " "
            else -> match.value
        }
    }.trim()
}

/**
 * 按关键词切分展示文本，用于不区分大小写的高亮。
 *
 * 关键词按字面匹配，不解释正则；空关键词或空文本返回单段或空列表。
 */
fun highlightSegments(text: String, keyword: String): List<HighlightSegment> {
    if (text.isEmpty()) return emptyList()
    val needle = sanitizeSearchText(keyword).trim()
    if (needle.isEmpty()) return listOf(HighlightSegment(text, highlighted = false))
    val segments = mutableListOf<HighlightSegment>()
    var cursor = 0
    while (cursor < text.length) {
        val match = text.indexOf(needle, startIndex = cursor, ignoreCase = true)
        if (match < 0) break
        if (match > cursor) {
            segments += HighlightSegment(text.substring(cursor, match), highlighted = false)
        }
        segments += HighlightSegment(text.substring(match, match + needle.length), highlighted = true)
        cursor = match + needle.length
    }
    if (cursor < text.length) {
        segments += HighlightSegment(text.substring(cursor), highlighted = false)
    }
    return if (segments.isEmpty()) listOf(HighlightSegment(text, highlighted = false)) else segments
}
