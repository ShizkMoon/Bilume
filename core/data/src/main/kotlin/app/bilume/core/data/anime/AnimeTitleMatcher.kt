package app.bilume.core.data.anime

import app.bilume.core.model.AnimeSubject
import java.util.Locale
import kotlin.math.abs

/**
 * 番剧标题归一化与相似度匹配，供数据层和展示层共用。
 *
 * 去重时保留季/剧场版等后缀，仅通过归一化去空白标点并按词相似度比较；
 * 双方都有年份时，年份差超过 1 的候选不视为同一部番剧。
 */
object AnimeTitleMatcher {
    const val DEFAULT_MATCH_THRESHOLD: Double = 0.86
    const val YEAR_TOLERANCE: Int = 1

    fun normalizeTitle(text: String): String {
        val lowered = text.lowercase(Locale.ROOT)
        val out = StringBuilder(lowered.length)
        for (ch in lowered) {
            if (ch.isLetterOrDigit()) out.append(ch)
        }
        return out.toString()
    }

    fun titleSimilarity(query: String, candidate: String): Double =
        similarity(normalizeTitle(query), normalizeTitle(candidate))

    /**
     * 判断两个标题是否指向同一作品。
     *
     * 季、部、剧场版等后缀参与比较且不可省略；双方后缀不同的标题不合并。
     */
    fun titlesMatch(
        first: String,
        second: String,
        threshold: Double = DEFAULT_MATCH_THRESHOLD,
    ): Boolean {
        val firstNormalized = normalizeTitle(first)
        val secondNormalized = normalizeTitle(second)
        if (firstNormalized.isEmpty() || secondNormalized.isEmpty()) return false
        val a = canonicalizeTitle(firstNormalized)
        val b = canonicalizeTitle(secondNormalized)
        if (descriptorSignature(a, descriptorText(first)) != descriptorSignature(b, descriptorText(second))) {
            return false
        }
        if (a == b) return true
        return similarity(a, b) >= threshold
    }

    fun extractYear(airDate: String): Int? =
        YEAR_PATTERN.find(airDate.trim())?.groupValues?.getOrNull(1)?.toIntOrNull()

    fun <T> bestMatch(
        query: String,
        candidates: List<T>,
        titleOf: (T) -> String,
        yearOf: (T) -> Int? = { null },
        queryYear: Int? = null,
        threshold: Double = DEFAULT_MATCH_THRESHOLD,
    ): T? {
        if (query.isBlank()) return null
        var best: T? = null
        var bestScore = 0.0
        for (candidate in candidates) {
            if (!yearsCompatible(queryYear, yearOf(candidate))) continue
            val candidateTitle = titleOf(candidate)
            if (!titlesMatch(query, candidateTitle, threshold)) continue
            val score = canonicalSimilarity(query, candidateTitle)
            if (score > bestScore) {
                best = candidate
                bestScore = score
            }
        }
        return best
    }

    fun bestMatch(
        query: String,
        candidates: List<AnimeSubject>,
        queryYear: Int? = null,
        threshold: Double = DEFAULT_MATCH_THRESHOLD,
    ): AnimeSubject? = bestMatch(
        query = query,
        candidates = candidates,
        titleOf = { subject -> subject.primaryTitle() },
        yearOf = { subject -> extractYear(subject.airDate) },
        queryYear = queryYear,
        threshold = threshold,
    )

    fun yearsCompatible(yearA: Int?, yearB: Int?): Boolean {
        if (yearA == null || yearB == null) return true
        return abs(yearA - yearB) <= YEAR_TOLERANCE
    }

    private fun canonicalSimilarity(first: String, second: String): Double =
        similarity(canonicalizeTitle(normalizeTitle(first)), canonicalizeTitle(normalizeTitle(second)))

    private fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if (b.contains(a)) return 0.8 + 0.2 * (a.length.toDouble() / b.length)
        if (a.contains(b)) return 0.65 + 0.2 * (b.length.toDouble() / a.length)
        return diceCoefficient(a, b)
    }

    /**
     * 把季标记统一为 `seasonN`，让 `1st Season`、`Season 1` 与 `第一季` 参与同一套相似度比较。
     */
    private fun canonicalizeTitle(normalized: String): String {
        var result = CN_SEASON_PATTERN.replace(normalized) { match ->
            "season" + canonicalNumber(match.groupValues[1])
        }
        result = ORDINAL_SEASON_PATTERN.replace(result) { match ->
            "season" + canonicalNumber(match.groupValues[1])
        }
        result = PLAIN_SEASON_PATTERN.replace(result) { match ->
            "season" + canonicalNumber(match.groupValues[1])
        }
        return result
    }

    /** 保留词间空格，供英文描述符使用词边界匹配，避开 `Nova`、`Road` 这类词内子串。 */
    private fun descriptorText(text: String): String {
        val lowered = text.lowercase(Locale.ROOT)
        val out = StringBuilder(lowered.length)
        var pendingSpace = false
        for (ch in lowered) {
            if (ch.isLetterOrDigit()) {
                if (pendingSpace && out.isNotEmpty()) out.append(' ')
                out.append(ch)
                pendingSpace = false
            } else {
                pendingSpace = true
            }
        }
        return out.toString()
    }

    private fun diceCoefficient(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return 0.0
        val remaining = HashMap<String, Int>()
        for (index in 0 until a.length - 1) {
            val gram = a.substring(index, index + 2)
            remaining[gram] = (remaining[gram] ?: 0) + 1
        }
        var overlap = 0
        for (index in 0 until b.length - 1) {
            val gram = b.substring(index, index + 2)
            val count = remaining[gram] ?: 0
            if (count > 0) {
                overlap += 1
                remaining[gram] = count - 1
            }
        }
        return 2.0 * overlap / ((a.length - 1) + (b.length - 1))
    }

    private val YEAR_PATTERN = Regex("((?:19|20)\\d{2})")

    private val CN_SEASON_PATTERN = Regex("第([一二三四五六七八九十两0-9]+)季")
    private val ORDINAL_SEASON_PATTERN = Regex("([0-9]+)(?:st|nd|rd|th)season")
    private val PLAIN_SEASON_PATTERN = Regex("season([0-9]+)(?:st|nd|rd|th)?")
    private val SEASON_PATTERNS = listOf(
        Regex("第([一二三四五六七八九十两0-9]+)季") to "season",
        Regex("season([0-9]+)(?:st|nd|rd|th)?") to "season",
        Regex("([0-9]+)(?:st|nd|rd|th)season") to "season",
    )
    private val PART_PATTERNS = listOf(
        Regex("第([一二三四五六七八九十两0-9]+)部") to "part",
        Regex("part([0-9]+)") to "part",
    )
    private val EDITION_PATTERNS = listOf(
        Regex("剧场版|(?<![a-z])movie(?![a-z])") to "movie",
        Regex("总集篇|(?<![a-z])recap(?![a-z])") to "recap",
        Regex("完结篇|(?<![a-z])final\\s*season(?![a-z])") to "final",
        Regex("特别篇|(?<![a-z])special(?![a-z])") to "special",
        Regex("(?<![a-z])ova(?![a-z])") to "ova",
        Regex("(?<![a-z])oad(?![a-z])") to "oad",
    )

    private fun descriptorSignature(normalized: String, text: String): String {
        val markers = ArrayList<String>()
        for ((pattern, label) in SEASON_PATTERNS) {
            val value = pattern.find(normalized)?.groupValues?.getOrNull(1)
            if (value != null) {
                markers += "$label${canonicalNumber(value)}"
                break
            }
        }
        for ((pattern, label) in PART_PATTERNS) {
            val value = pattern.find(normalized)?.groupValues?.getOrNull(1)
            if (value != null) {
                markers += "$label${canonicalNumber(value)}"
                break
            }
        }
        for ((pattern, label) in EDITION_PATTERNS) {
            if (pattern.containsMatchIn(text)) {
                markers += label
                break
            }
        }
        return markers.joinToString("|")
    }

    private fun canonicalNumber(raw: String): String {
        raw.toIntOrNull()?.let { return it.toString() }
        val digits = mapOf(
            '一' to 1,
            '二' to 2,
            '两' to 2,
            '三' to 3,
            '四' to 4,
            '五' to 5,
            '六' to 6,
            '七' to 7,
            '八' to 8,
            '九' to 9,
        )
        if (raw == "十") return "10"
        val tenIndex = raw.indexOf('十')
        if (tenIndex >= 0) {
            val tens = if (tenIndex == 0) 1 else digits[raw[tenIndex - 1]] ?: return raw
            val ones = raw.substring(tenIndex + 1).firstOrNull()?.let { digits[it] } ?: 0
            return (tens * 10 + ones).toString()
        }
        return raw.mapNotNull { digits[it] }.joinToString("").ifEmpty { raw }
    }
}

private fun AnimeSubject.primaryTitle(): String = nameCn.trim().ifBlank { name.trim() }

fun normalizeTitle(text: String): String = AnimeTitleMatcher.normalizeTitle(text)

fun titleSimilarity(query: String, candidate: String): Double =
    AnimeTitleMatcher.titleSimilarity(query, candidate)

fun <T> bestMatch(
    query: String,
    candidates: List<T>,
    titleOf: (T) -> String,
    yearOf: (T) -> Int? = { null },
    queryYear: Int? = null,
    threshold: Double = AnimeTitleMatcher.DEFAULT_MATCH_THRESHOLD,
): T? = AnimeTitleMatcher.bestMatch(query, candidates, titleOf, yearOf, queryYear, threshold)

fun bestMatch(
    query: String,
    candidates: List<AnimeSubject>,
    queryYear: Int? = null,
    threshold: Double = AnimeTitleMatcher.DEFAULT_MATCH_THRESHOLD,
): AnimeSubject? = AnimeTitleMatcher.bestMatch(query, candidates, queryYear, threshold)
