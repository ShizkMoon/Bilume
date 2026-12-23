package app.bilume.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink

/** 富文本节点：纯文本或 http/https 链接。 */
@Immutable
sealed interface RichTextSegment {
    val text: String

    /** 普通文本，原样展示。 */
    @Immutable
    data class Plain(override val text: String) : RichTextSegment

    /** 链接文本，[url] 已通过 [sanitizeLinkUrl] 清洗。 */
    @Immutable
    data class Link(override val text: String, val url: String) : RichTextSegment
}

private const val MAX_LINK_LENGTH = 2048
private const val URL_STOP_CHARS = """\s<>"'\u0000-\u001F\u007F，。；：！？、（）【】《》「」『』“”‘’"""
private val URL_PATTERN = Regex("""https?://[^$URL_STOP_CHARS]+""", RegexOption.IGNORE_CASE)
private const val TRAILING_PUNCTUATION = ".,;:!?'\"）】》」』”’"
private const val FULL_WIDTH_TRAILING = "，。；：！？、"

/**
 * 清洗候选链接：只允许 http/https，拒绝空白、控制字符与带用户信息的地址，
 * 并去掉尾随标点与不成对的右括号。
 *
 * 返回值可直接交给调用方做站内跳转判断或外部浏览器/Custom Tabs 打开（SEC-04）。
 *
 * @return 规范化后的 http/https 地址；不合法时返回 null。
 */
fun sanitizeLinkUrl(raw: String): String? {
    val trimmed = trimTrailingPunctuation(raw.trim())
    if (trimmed.isEmpty() || trimmed.length > MAX_LINK_LENGTH) return null
    val schemeEnd = trimmed.indexOf("://")
    if (schemeEnd <= 0 || schemeEnd > 5) return null
    val scheme = trimmed.substring(0, schemeEnd).lowercase()
    if (scheme != "http" && scheme != "https") return null
    val remainder = trimmed.substring(schemeEnd + 3)
    if (remainder.isEmpty()) return null
    if (remainder.any { it.isWhitespace() || it.isISOControl() || it in "<>\"'`" }) return null
    val authorityEnd = remainder.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) remainder.length else it }
    val authority = remainder.substring(0, authorityEnd)
    if (authority.isEmpty() || '@' in authority) return null
    if (authority.startsWith('.') || authority.endsWith('.')) return null
    val url = "$scheme://$remainder"
    return if (url.length > MAX_LINK_LENGTH) null else url
}

/**
 * 把纯文本解析为文本与 http/https 链接节点。
 *
 * 不解析 HTML，不执行脚本，不加载 WebView；非 http/https 协议（javascript:、file: 等）
 * 保持为普通文本。相邻文本合并为一个 [RichTextSegment.Plain]。
 */
fun parseRichText(input: String): List<RichTextSegment> {
    if (input.isEmpty()) return emptyList()
    val segments = mutableListOf<RichTextSegment>()
    val plain = StringBuilder()
    var cursor = 0

    fun flushPlain() {
        if (plain.isNotEmpty()) {
            segments += RichTextSegment.Plain(plain.toString())
            plain.clear()
        }
    }

    URL_PATTERN.findAll(input).forEach { match ->
        if (match.range.first < cursor) return@forEach
        val cleaned = sanitizeLinkUrl(match.value)
        if (cleaned == null) return@forEach
        val consumedLength = consumedLinkLength(match.value)
        if (consumedLength <= 0) return@forEach
        if (match.range.first > cursor) {
            plain.append(input.substring(cursor, match.range.first))
        }
        flushPlain()
        val linkText = input.substring(match.range.first, match.range.first + consumedLength)
        segments += RichTextSegment.Link(text = linkText, url = cleaned)
        cursor = match.range.first + consumedLength
    }
    if (cursor < input.length) {
        plain.append(input.substring(cursor))
    }
    flushPlain()
    return segments
}

private fun consumedLinkLength(raw: String): Int = trimTrailingPunctuation(raw).length

private fun trimTrailingPunctuation(raw: String): String {
    var end = raw.length
    while (end > 0) {
        val ch = raw[end - 1]
        if (ch in TRAILING_PUNCTUATION || ch in FULL_WIDTH_TRAILING) {
            end--
            continue
        }
        if (ch == ')' || ch == ']' || ch == '}') {
            val open = when (ch) {
                ')' -> '('
                ']' -> '['
                else -> '{'
            }
            val candidate = raw.substring(0, end)
            if (candidate.count { it == ch } > candidate.count { it == open }) {
                end--
                continue
            }
        }
        break
    }
    return raw.substring(0, end)
}

/**
 * 纯文本富文本展示：http/https 链接高亮并可点击，其余内容按普通文本渲染。
 *
 * 链接文本来自原始输入，[RichTextSegment.Link.url] 已经过清洗。传入 [onLinkClick] 时由
 * 调用方处理站内 BV/av 跳转、域白名单与外部浏览器/Custom Tabs；未传时使用系统
 * `LinkAnnotation.Url` 打开链接。
 *
 * @param text 原始纯文本，可含换行与链接。
 * @param style 基础文字样式；默认 `bodyMedium`。
 * @param color 基础文字颜色；默认继承主题内容色。
 * @param linkColor 链接文字颜色；默认主题 `primary`。
 * @param maxLines 最大行数；超出时按 [overflow] 截断。
 * @param onLinkClick 链接点击回调，参数为清洗后的地址。
 * @param onTextLayout optional layout callback used by callers that need exact overflow state.
 */
@Composable
fun RichText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    onLinkClick: ((String) -> Unit)? = null,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val segments = remember(text) { parseRichText(text) }
    val annotated = remember(segments, linkColor, onLinkClick) {
        buildAnnotatedString {
            segments.forEach { segment ->
                when (segment) {
                    is RichTextSegment.Plain -> append(segment.text)
                    is RichTextSegment.Link -> {
                        val linkStyle = TextLinkStyles(
                            style = SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                            ),
                        )
                        if (onLinkClick != null) {
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = segment.url,
                                    styles = linkStyle,
                                    linkInteractionListener = { onLinkClick(segment.url) },
                                ),
                            ) {
                                append(segment.text)
                            }
                        } else {
                            withLink(
                                LinkAnnotation.Url(
                                    url = segment.url,
                                    styles = linkStyle,
                                ),
                            ) {
                                append(segment.text)
                            }
                        }
                    }
                }
            }
        }
    }
    Text(
        text = annotated,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        onTextLayout = onTextLayout ?: {},
    )
}
