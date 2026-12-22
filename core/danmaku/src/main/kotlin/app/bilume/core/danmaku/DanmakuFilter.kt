package app.bilume.core.danmaku

/**
 * 弹幕过滤器（docs/danmaku-engine.md §4）。
 *
 * 构造时编译一次规则：关键词转小写后做子串匹配，正则直接编译。
 * 非法或超长的正则在构造时忽略并记入 [invalidPatterns]，不抛异常。
 */
class DanmakuFilter(config: DanmakuConfig) {

    private val blockedModes: Set<DanmakuMode> = config.blockedModes
    private val minWeight: Int = config.minWeight.coerceAtLeast(0)
    private val allowedPools: Set<Int> = config.allowedPools
    private val blockedColors: Set<Int>
    private val keywords: List<String>
    private val regexes: List<Regex>

    /**
     * 被忽略的正则原文（语法错误、空白或超过 [MAX_REGEX_LENGTH] 字符）。
     * 设置页可用它标红提示，引擎本身不展示。
     */
    val invalidPatterns: List<String>

    init {
        val colorSet = HashSet<Int>(config.blockedColors.size * 2)
        for (color in config.blockedColors) {
            colorSet.add(color and Danmaku.RGB_MASK)
        }
        blockedColors = colorSet

        val keywordList = ArrayList<String>(minOf(config.blockedKeywords.size, MAX_KEYWORDS))
        var keywordInputs = 0
        for (raw in config.blockedKeywords) {
            if (keywordInputs >= MAX_KEYWORDS) break
            keywordInputs++
            val normalized = raw.lowercase()
            if (normalized.isNotBlank()) keywordList.add(normalized)
        }
        keywords = keywordList

        val regexList = ArrayList<Regex>(minOf(config.blockedRegex.size, MAX_REGEXES))
        val invalid = ArrayList<String>()
        var regexInputs = 0
        for (pattern in config.blockedRegex) {
            if (regexInputs >= MAX_REGEXES) break
            regexInputs++
            if (pattern.isBlank() || pattern.length > MAX_REGEX_LENGTH) {
                invalid.add(pattern)
                continue
            }
            val compiled = try {
                Regex(pattern)
            } catch (_: IllegalArgumentException) {
                null
            }
            if (compiled == null) {
                invalid.add(pattern)
            } else {
                regexList.add(compiled)
            }
        }
        regexes = regexList
        invalidPatterns = invalid
    }

    /** 判断单条弹幕是否允许渲染与调度。 */
    fun allows(danmaku: Danmaku): Boolean {
        val mode = danmaku.mode
        if (mode == DanmakuMode.Unknown) return false
        if (mode in blockedModes) return false
        if (danmaku.weight < minWeight) return false
        if (danmaku.pool !in allowedPools) return false
        if (blockedColors.isNotEmpty() && (danmaku.colorRgb and Danmaku.RGB_MASK) in blockedColors) return false
        val content = danmaku.content
        if (content.isEmpty()) return false
        if (keywords.isNotEmpty()) {
            val lower = content.lowercase()
            for (index in keywords.indices) {
                if (lower.contains(keywords[index])) return false
            }
        }
        for (index in regexes.indices) {
            if (regexes[index].containsMatchIn(content)) return false
        }
        return true
    }

    companion object {
        const val MAX_KEYWORDS = 100
        const val MAX_REGEXES = 20
        const val MAX_REGEX_LENGTH = 64
    }
}
