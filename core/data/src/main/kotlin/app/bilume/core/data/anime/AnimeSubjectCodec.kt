package app.bilume.core.data.anime

import app.bilume.core.data.support.doubleOrNull
import app.bilume.core.data.support.longOrNull
import app.bilume.core.data.support.parseJsonObject
import app.bilume.core.data.support.stringList
import app.bilume.core.data.support.stringOr
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `anime_follows.payload` 的 [AnimeSubject] JSON 编解码。
 *
 * 缺失字段按默认值处理；缺少有效 id 或 JSON 损坏时返回 null，由调用方跳过该行。
 */
internal object AnimeSubjectCodec {
    fun encode(subject: AnimeSubject): String = buildJsonObject {
        put("id", subject.id)
        put("name", subject.name)
        put("nameCn", subject.nameCn)
        put("summary", subject.summary)
        put("coverUrl", subject.coverUrl)
        put("rating", subject.rating)
        put("rank", subject.rank)
        put("tags", buildJsonArray { subject.tags.forEach { add(it) } })
        put("totalEpisodes", subject.totalEpisodes)
        put("airDate", subject.airDate)
        put("airWeekday", subject.airWeekday)
        put("source", subject.source.name)
        put("subtitle", subject.subtitle)
        put("indexShow", subject.indexShow)
        put("badge", subject.badge)
        put("areas", buildJsonArray { subject.areas.forEach { add(it) } })
        put("externalId", subject.externalId)
    }.toString()

    fun decode(text: String): AnimeSubject? {
        val obj = parseJsonObject(text) ?: return null
        val id = obj.longOrNull("id") ?: return null
        if (id <= 0L) return null
        return AnimeSubject(
            id = id,
            name = obj.stringOr("name"),
            nameCn = obj.stringOr("nameCn"),
            summary = obj.stringOr("summary"),
            coverUrl = obj.stringOr("coverUrl"),
            rating = obj.doubleOrNull("rating"),
            rank = obj.longOrNull("rank")?.toInt(),
            tags = obj.stringList("tags"),
            totalEpisodes = obj.longOrNull("totalEpisodes")?.toInt(),
            airDate = obj.stringOr("airDate"),
            airWeekday = obj.longOrNull("airWeekday")?.toInt(),
            source = runCatching { AnimeSource.valueOf(obj.stringOr("source")) }
                .getOrDefault(AnimeSource.BANGUMI),
            subtitle = obj.stringOr("subtitle"),
            indexShow = obj.stringOr("indexShow"),
            badge = obj.stringOr("badge"),
            areas = obj.stringList("areas"),
            externalId = obj.stringOr("externalId"),
        )
    }
}
