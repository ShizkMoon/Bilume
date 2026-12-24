package app.bilume.core.network.anime

import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.model.RuleChapter
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.helper.W3CDom
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.NodeList
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.xml.xpath.XPath
import javax.xml.xpath.XPathConstants
import javax.xml.xpath.XPathExpressionException
import javax.xml.xpath.XPathFactory

internal const val DEFAULT_KAZUMI_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

/**
 * 用 Kazumi 规则（XPath 1.0 + 页面抓取）完成站点搜索与剧集列表解析。
 *
 * 仅实现搜索与剧集目录；取流所需的 WebView 由后续模块负责。
 */
class KazumiXPathEngine(private val pageLoader: KazumiPageLoader) {
    suspend fun search(ruleJson: String, keyword: String): AppResult<List<RuleSearchItem>> =
        runCatchingApp {
            val rule = parseRule(ruleJson, SEARCH_PATH)
            val prepared = buildSearchRequest(rule, keyword)
            val html = loadPage(
                KazumiPageRequest(
                    url = prepared.url,
                    headers = buildHeaders(rule),
                    formBody = prepared.formBody,
                ),
            )
            parseSearch(rule, prepared.url, html)
        }

    suspend fun chapters(ruleJson: String, detailUrl: String): AppResult<List<RuleChapterRoad>> =
        runCatchingApp {
            val rule = parseRule(ruleJson, CHAPTERS_PATH)
            val httpUrl = detailUrl.trim().toHttpUrlOrNull()
                ?.takeIf { it.scheme == "http" || it.scheme == "https" }
                ?: throw AppException(AppError.Parse(CHAPTERS_PATH, "无效的详情页地址"))
            val html = loadPage(
                KazumiPageRequest(
                    url = httpUrl.toString(),
                    headers = buildHeaders(rule),
                    formBody = null,
                ),
            )
            parseChapters(rule, httpUrl.toString(), html)
        }

    private fun parseRule(ruleJson: String, path: String): KazumiRuleSummary =
        KazumiRuleParser.parse(ruleJson).getOrElse { throwable ->
            throw AppException(AppError.Parse(path, throwable.message ?: "规则解析失败"), throwable)
        }

    private suspend fun loadPage(request: KazumiPageRequest): String = when (val result = pageLoader.load(request)) {
        is AppResult.Success -> result.value
        is AppResult.Failure -> throw AppException(result.error)
    }

    private fun buildHeaders(rule: KazumiRuleSummary): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = rule.userAgent.ifBlank { DEFAULT_KAZUMI_USER_AGENT }
        val referer = rule.referer.ifBlank { rule.baseUrl }
        if (referer.isNotBlank()) {
            headers["Referer"] = referer
        }
        headers["Accept-Language"] = "zh-CN,zh;q=0.9"
        return headers
    }

    private fun buildSearchRequest(rule: KazumiRuleSummary, keyword: String): PreparedSearchRequest {
        val encodedKeyword = URLEncoder.encode(keyword, StandardCharsets.UTF_8).replace("+", "%20")
        val replaced = rule.searchUrl.replace("@keyword", encodedKeyword)
        val httpUrl = replaced.toHttpUrlOrNull()
            ?: throw AppException(AppError.Parse(SEARCH_PATH, "无效的搜索地址"))
        if (httpUrl.scheme != "http" && httpUrl.scheme != "https") {
            throw AppException(AppError.Parse(SEARCH_PATH, "仅支持 http/https 搜索地址"))
        }
        if (!rule.usePost) {
            return PreparedSearchRequest(url = httpUrl.toString(), formBody = null)
        }
        val formBody = LinkedHashMap<String, String>()
        for (name in httpUrl.queryParameterNames) {
            formBody[name] = httpUrl.queryParameter(name) ?: ""
        }
        val urlWithoutQuery = httpUrl.newBuilder().query(null).build().toString()
        return PreparedSearchRequest(url = urlWithoutQuery, formBody = formBody)
    }

    private fun parseSearch(rule: KazumiRuleSummary, requestUrl: String, html: String): List<RuleSearchItem> {
        val baseForLinks = rule.baseUrl.ifBlank { requestUrl }
        val doc = parseHtml(html, baseForLinks)
        val xpath = newXPath()
        val itemNodes = selectNodes(xpath, rule.searchList, doc, SEARCH_PATH)
        val items = mutableListOf<RuleSearchItem>()
        for (index in 0 until itemNodes.length) {
            if (items.size >= MAX_SEARCH_RESULTS) break
            val node = itemNodes.item(index) ?: continue
            val title = extractText(xpath, rule.searchName, node, SEARCH_PATH)
            if (title.isEmpty()) continue
            val rawLink = extractLink(xpath, rule.searchResult, node, SEARCH_PATH) ?: continue
            val absoluteUrl = resolveHttpUrl(baseForLinks, rawLink) ?: continue
            items += RuleSearchItem(title = title, url = absoluteUrl)
        }
        return items
    }

    private fun parseChapters(rule: KazumiRuleSummary, detailUrl: String, html: String): List<RuleChapterRoad> {
        val baseForLinks = rule.baseUrl.ifBlank { detailUrl }
        val doc = parseHtml(html, baseForLinks)
        val xpath = newXPath()
        val roads = if (rule.chapterRoads.isBlank()) {
            val chapterNodes = selectNodes(
                xpath,
                relativizeXPath(rule.chapterResult),
                doc,
                CHAPTERS_PATH,
            )
            val chapters = collectChapters(chapterNodes, baseForLinks)
            if (chapters.isEmpty()) {
                emptyList()
            } else {
                listOf(RuleChapterRoad(name = DEFAULT_SINGLE_ROAD_NAME, chapters = chapters))
            }
        } else {
            val roadNodes = selectNodes(xpath, rule.chapterRoads, doc, CHAPTERS_PATH)
            val parsedRoads = mutableListOf<RuleChapterRoad>()
            for (index in 0 until roadNodes.length) {
                val roadNode = roadNodes.item(index) ?: continue
                val chapterNodes = selectNodes(
                    xpath,
                    relativizeXPath(rule.chapterResult),
                    roadNode,
                    CHAPTERS_PATH,
                )
                val chapters = collectChapters(chapterNodes, baseForLinks)
                if (chapters.isNotEmpty()) {
                    parsedRoads += RuleChapterRoad(
                        name = roadName(roadNode, parsedRoads.size),
                        chapters = chapters,
                    )
                }
            }
            parsedRoads
        }
        if (roads.isEmpty()) {
            throw AppException(AppError.Parse(CHAPTERS_PATH, "未找到剧集"))
        }
        return roads
    }

    private fun collectChapters(nodes: NodeList, baseForLinks: String): List<RuleChapter> {
        val chapters = mutableListOf<RuleChapter>()
        val seen = HashSet<String>()
        for (index in 0 until nodes.length) {
            if (chapters.size >= MAX_CHAPTERS_PER_ROAD) break
            val node = nodes.item(index) ?: continue
            val rawHref = hrefFromNode(node) ?: continue
            val absoluteUrl = resolveHttpUrl(baseForLinks, rawHref) ?: continue
            if (!seen.add(absoluteUrl)) continue
            val title = chapterText(node).ifBlank { "第${chapters.size + 1}集" }
            chapters += RuleChapter(title = title, url = absoluteUrl)
        }
        return chapters
    }

    private fun chapterText(node: Node): String = when (node.nodeType) {
        Node.ATTRIBUTE_NODE -> ""
        else -> normalizeWhitespace(node.textContent ?: "")
    }

    private fun parseHtml(html: String, baseUri: String): Document {
        val jsoupDocument = Jsoup.parse(html, baseUri)
        // 关闭命名空间感知，否则 HTML 元素位于 XHTML 命名空间下，规则里的 //div 等表达式无法匹配。
        return W3CDom().namespaceAware(false).fromJsoup(jsoupDocument)
    }

    private fun newXPath(): XPath = XPathFactory.newInstance().newXPath()

    private fun selectNodes(xpath: XPath, expression: String, context: Node, path: String): NodeList {
        val trimmed = expression.trim()
        if (trimmed.isEmpty()) return EMPTY_NODE_LIST
        return try {
            xpath.evaluate(trimmed, context, XPathConstants.NODESET) as? NodeList ?: EMPTY_NODE_LIST
        } catch (exception: XPathExpressionException) {
            throw AppException(AppError.Parse(path, "XPath 表达式无效: $trimmed"), exception)
        }
    }

    private fun tryEvaluateNodes(xpath: XPath, expression: String, context: Node): NodeList? = try {
        xpath.evaluate(expression, context, XPathConstants.NODESET) as? NodeList
    } catch (exception: XPathExpressionException) {
        null
    }

    private fun extractText(xpath: XPath, expression: String, context: Node, path: String): String {
        val normalized = relativizeXPath(expression)
        val nodes = tryEvaluateNodes(xpath, normalized, context)
        if (nodes != null) {
            for (index in 0 until nodes.length) {
                val text = nodeText(nodes.item(index))
                if (text.isNotEmpty()) return text
            }
            return ""
        }
        val value = try {
            xpath.evaluate(normalized, context)
        } catch (exception: XPathExpressionException) {
            throw AppException(AppError.Parse(path, "XPath 表达式无效: $normalized"), exception)
        }
        return normalizeWhitespace(value)
    }

    private fun extractLink(xpath: XPath, expression: String, context: Node, path: String): String? {
        val normalized = relativizeXPath(expression)
        val nodes = tryEvaluateNodes(xpath, normalized, context)
        if (nodes != null) {
            for (index in 0 until nodes.length) {
                val href = hrefFromNode(nodes.item(index))?.trim()
                if (!href.isNullOrEmpty()) return href
            }
            return null
        }
        val value = try {
            xpath.evaluate(normalized, context)
        } catch (exception: XPathExpressionException) {
            throw AppException(AppError.Parse(path, "XPath 表达式无效: $normalized"), exception)
        }
        return value?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun nodeText(node: Node): String {
        val raw = when (node.nodeType) {
            Node.ATTRIBUTE_NODE, Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> node.nodeValue ?: ""
            else -> node.textContent ?: ""
        }
        return normalizeWhitespace(raw)
    }

    private fun hrefFromNode(node: Node): String? {
        if (node.nodeType == Node.ATTRIBUTE_NODE) {
            return node.nodeValue?.trim()?.takeIf { it.isNotEmpty() }
        }
        val element = node as? Element ?: return null
        if (element.tagName.equals("a", ignoreCase = true)) {
            val href = element.getAttribute("href")?.trim()
            if (!href.isNullOrEmpty()) return href
        }
        val anchors = element.getElementsByTagName("a")
        for (index in 0 until anchors.length) {
            val anchor = anchors.item(index) as? Element ?: continue
            val href = anchor.getAttribute("href")?.trim()
            if (!href.isNullOrEmpty()) return href
        }
        return null
    }

    private fun resolveHttpUrl(baseUrl: String, rawHref: String): String? {
        val href = rawHref.trim()
        if (href.isEmpty() || href.startsWith("#") || href.startsWith("javascript:", ignoreCase = true)) {
            return null
        }
        val resolved = baseUrl.toHttpUrlOrNull()?.resolve(href) ?: href.toHttpUrlOrNull() ?: return null
        if (resolved.scheme != "http" && resolved.scheme != "https") return null
        return upgradeSameHostToHttps(resolved, baseUrl).toString()
    }

    /**
     * 站点在 https 页面里可能输出同域的 http 绝对链接（AGE 的搜索结果即如此）。
     * Android 默认禁止明文 HTTP，请求会在建连前直接抛出 UnknownServiceException；
     * 因此以规则 baseUrl 为 https 时，把同域默认端口的 http 链接升级为 https。
     */
    private fun upgradeSameHostToHttps(url: HttpUrl, baseUrl: String): HttpUrl {
        if (url.scheme != "http") return url
        val base = baseUrl.toHttpUrlOrNull() ?: return url
        if (base.scheme != "https" || !base.host.equals(url.host, ignoreCase = true)) return url
        if (url.port != HttpUrl.defaultPort("http")) return url
        return url.newBuilder().scheme("https").port(base.port).build()
    }

    private fun roadName(node: Node, fallbackIndex: Int): String {
        val element = node as? Element ?: return "线路${fallbackIndex + 1}"
        for (attribute in ROAD_TITLE_ATTRIBUTES) {
            val value = normalizeWhitespace(element.getAttribute(attribute))
            if (value.isNotEmpty()) return value
        }
        val heading = headingText(element)
        return heading ?: "线路${fallbackIndex + 1}"
    }

    private fun headingText(element: Element): String? {
        if (element.tagName.lowercase() in HEADING_TAGS) {
            val text = normalizeWhitespace(element.textContent ?: "")
            if (text.isNotEmpty()) return text
        }
        var child = element.firstChild
        while (child != null) {
            if (child is Element) {
                val tag = child.tagName.lowercase()
                val className = child.getAttribute("class").lowercase()
                if (tag in HEADING_TAGS || className in ROAD_TITLE_CLASSES) {
                    val text = normalizeWhitespace(child.textContent ?: "")
                    if (text.isNotEmpty()) return text
                }
            }
            child = child.nextSibling
        }
        for (tag in HEADING_TAGS) {
            val headings = element.getElementsByTagName(tag)
            for (index in 0 until headings.length) {
                val text = normalizeWhitespace((headings.item(index) as? Element)?.textContent ?: "")
                if (text.isNotEmpty()) return text
            }
        }
        // 部分规则用纯文本或非标题元素标注线路名，取第一个不含剧集链接的直属子元素文本。
        child = element.firstChild
        while (child != null) {
            if (child is Element && child.tagName.lowercase() != "a" && child.getElementsByTagName("a").length == 0) {
                val text = normalizeWhitespace(child.textContent ?: "")
                if (text.isNotEmpty() && text.length <= MAX_ROAD_TITLE_LENGTH) return text
            }
            child = child.nextSibling
        }
        return null
    }

    private fun normalizeWhitespace(text: String): String {
        if (text.isEmpty()) return ""
        val builder = StringBuilder(text.length)
        var pendingSpace = false
        for (char in text) {
            if (char.isWhitespace() || char == '\u00A0' || char == '\uFEFF') {
                pendingSpace = builder.isNotEmpty()
            } else {
                if (pendingSpace) {
                    builder.append(' ')
                    pendingSpace = false
                }
                builder.append(char)
            }
        }
        return builder.toString()
    }

    private data class PreparedSearchRequest(
        val url: String,
        val formBody: Map<String, String>?,
    )

    private object EmptyNodeList : NodeList {
        override fun getLength(): Int = 0

        override fun item(index: Int): Node? = null
    }

    companion object {
        private const val SEARCH_PATH = "kazumi.search"
        private const val CHAPTERS_PATH = "kazumi.chapters"
        private const val MAX_SEARCH_RESULTS = 30
        private const val MAX_CHAPTERS_PER_ROAD = 300
        private const val DEFAULT_SINGLE_ROAD_NAME = "线路1"
        private const val MAX_ROAD_TITLE_LENGTH = 50
        private val EMPTY_NODE_LIST: NodeList = EmptyNodeList
        private val HEADING_TAGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
        private val ROAD_TITLE_CLASSES = setOf("title", "road-title", "line-title", "source-title")
        private val ROAD_TITLE_ATTRIBUTES = listOf("title", "data-title")
    }
}

/**
 * Kazumi 子 XPath 常写成根路径 `//div/...`；在父节点范围内求值时改为 `.//div/...`，
 * 保留以单个 `/` 开头的绝对路径表达式。
 */
internal fun relativizeXPath(expression: String): String {
    val trimmed = expression.trim()
    return if (trimmed.startsWith("//")) ".$trimmed" else trimmed
}
