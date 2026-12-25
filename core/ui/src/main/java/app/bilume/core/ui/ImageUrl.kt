package app.bilume.core.ui

/**
 * B 站 CDN 图片地址辅助（docs/technical-design.md §5.5）。
 *
 * 纯函数：不访问网络、不依赖 Android API，可直接单测。[normalize] 只放行 http/https，
 * 并把 `//` 补全为 `https://`、把 `http://` 升级为 `https://`（SEC-02）。
 * 不写死任何 CDN 主机名；不支持尺寸后缀的主机由调用方用 [original] 回退原图一次。
 */
object BiliImageUrl {
    /** 头像默认请求边长（像素），对应 §5.5 的 96px 头像桶。 */
    const val DefaultAvatarSizePx: Int = 96

    private val COVER_BUCKETS = intArrayOf(320, 480, 720)

    /**
     * 规范化图片地址。
     *
     * @return 使用 https 的绝对地址；空白、非 http/https 协议或含空白/控制字符时返回 null。
     */
    fun normalize(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) {
            return if (trimmed.startsWith("//")) normalize("https:$trimmed") else null
        }
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val rest = trimmed.substring(schemeEnd + 3)
        if (rest.isEmpty()) return null
        if (rest.any { it.isWhitespace() || it.isISOControl() }) return null
        return "https://$rest"
    }

    /**
     * 封面地址：追加 `@<w>w_<h>h_1c.webp`，宽高按 16:10 比例。
     *
     * 目标像素先按 1.5 倍取整到 320/480/720 三档桶；地址已带 `@...` 尺寸后缀时替换该后缀，
     * 查询参数保留在后。
     */
    fun cover(raw: String?, targetWidthPx: Int): String? {
        val normalized = normalize(raw) ?: return null
        val width = coverBucket(targetWidthPx)
        val height = width * 10 / 16
        return withSizeSuffix(normalized, "${width}w_${height}h_1c.webp")
    }

    /**
     * 头像地址：追加 `@<n>w_<n>h_1c.webp`。
     */
    fun avatar(raw: String?, sizePx: Int = DefaultAvatarSizePx): String? {
        val normalized = normalize(raw) ?: return null
        val size = sizePx.coerceIn(1, 2048)
        return withSizeSuffix(normalized, "${size}w_${size}h_1c.webp")
    }

    /**
     * 原图地址：去掉已有尺寸后缀，保留协议与查询参数。
     *
     * 作为尺寸后缀加载失败时的一次回退；输入非法时返回 null。
     */
    fun original(raw: String?): String? {
        val normalized = normalize(raw) ?: return null
        val (base, suffix) = splitQuery(normalized)
        return stripSizeSuffix(base) + suffix
    }

    /** 把目标像素宽度的 1.5 倍归入 320/480/720 三档封面桶，最大 720。 */
    fun coverBucket(targetWidthPx: Int): Int {
        val desired = targetWidthPx.coerceAtLeast(0).toLong() * 3 / 2
        return COVER_BUCKETS.firstOrNull { it >= desired } ?: COVER_BUCKETS.last()
    }

    /** 指定封面桶宽度对应的 16:10 解码高度（320→200、480→300、720→450）。 */
    fun coverHeight(bucketWidthPx: Int): Int = bucketWidthPx.coerceAtLeast(0) * 10 / 16

    private fun withSizeSuffix(normalized: String, suffix: String): String {
        val (base, query) = splitQuery(normalized)
        return "${stripSizeSuffix(base)}@$suffix$query"
    }

    private fun splitQuery(url: String): Pair<String, String> {
        val index = url.indexOfAny(charArrayOf('?', '#'))
        return if (index >= 0) url.substring(0, index) to url.substring(index) else url to ""
    }

    private fun stripSizeSuffix(url: String): String {
        val hostStart = url.indexOf("://") + 3
        val pathStart = url.indexOf('/', startIndex = hostStart)
        if (pathStart < 0) return url
        val at = url.indexOf('@', startIndex = pathStart)
        return if (at >= 0) url.substring(0, at) else url
    }
}
