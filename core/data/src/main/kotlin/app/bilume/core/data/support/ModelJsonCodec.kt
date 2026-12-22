package app.bilume.core.data.support

import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoPage
import app.bilume.core.model.VideoStat
import app.bilume.core.model.VideoSummary
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 视频领域模型与快照 payload 的独立 JSON DTO 编解码。
 *
 * 与网络 DTO 解耦：只保存展示所需字段，结构变化时由 codec 的版本字段拒绝旧数据。
 */
object VideoJsonCodec {
    fun encodeSummary(video: VideoSummary): JsonObject = buildJsonObject {
        put("bvid", video.bvid)
        put("aid", video.aid)
        put("cid", video.cid)
        put("title", video.title)
        put("coverUrl", video.coverUrl)
        put("durationSec", video.durationSec)
        put("up", encodeUser(video.up))
        put("stat", encodeStat(video.stat))
        put("publishedAtSec", video.publishedAtSec)
        put("description", video.description)
        put("progressMs", video.progressMs)
    }

    fun decodeSummary(obj: JsonObject): VideoSummary? {
        val bvid = obj.stringOrNull("bvid") ?: return null
        if (bvid.isBlank()) return null
        return VideoSummary(
            bvid = bvid,
            aid = obj.longOr("aid"),
            cid = obj.longOr("cid"),
            title = obj.stringOr("title"),
            coverUrl = obj.stringOr("coverUrl"),
            durationSec = obj.longOr("durationSec"),
            up = obj.objOrNull("up")?.let(::decodeUser) ?: UserSummary(),
            stat = obj.objOrNull("stat")?.let(::decodeStat) ?: VideoStat(),
            publishedAtSec = obj.longOr("publishedAtSec"),
            description = obj.stringOr("description"),
            progressMs = obj.longOr("progressMs"),
        )
    }

    fun encodeDetail(detail: VideoDetail): JsonObject = buildJsonObject {
        put("bvid", detail.bvid)
        put("aid", detail.aid)
        put("cid", detail.cid)
        put("title", detail.title)
        put("coverUrl", detail.coverUrl)
        put("description", detail.description)
        put("durationSec", detail.durationSec)
        put("publishedAtSec", detail.publishedAtSec)
        put("up", encodeUser(detail.up))
        put("stat", encodeStat(detail.stat))
        put("pages", buildJsonArray { detail.pages.forEach { add(encodePage(it)) } })
        put("related", buildJsonArray { detail.related.forEach { add(encodeSummary(it)) } })
        put("categoryName", detail.categoryName)
    }

    fun decodeDetail(obj: JsonObject): VideoDetail? {
        val bvid = obj.stringOrNull("bvid") ?: return null
        if (bvid.isBlank()) return null
        val pages = obj.arrOrEmpty("pages").mapNotNull { element ->
            (element as? JsonObject)?.let(::decodePage)
        }
        val related = obj.arrOrEmpty("related").mapNotNull { element ->
            (element as? JsonObject)?.let(::decodeSummary)
        }
        return VideoDetail(
            bvid = bvid,
            aid = obj.longOr("aid"),
            cid = obj.longOr("cid"),
            title = obj.stringOr("title"),
            coverUrl = obj.stringOr("coverUrl"),
            description = obj.stringOr("description"),
            durationSec = obj.longOr("durationSec"),
            publishedAtSec = obj.longOr("publishedAtSec"),
            up = obj.objOrNull("up")?.let(::decodeUser) ?: UserSummary(),
            stat = obj.objOrNull("stat")?.let(::decodeStat) ?: VideoStat(),
            pages = pages,
            related = related,
            categoryName = obj.stringOr("categoryName"),
        )
    }

    private fun encodeUser(user: UserSummary): JsonObject = buildJsonObject {
        put("mid", user.mid)
        put("name", user.name)
        put("avatarUrl", user.avatarUrl)
        put("level", user.level)
        put("isVip", user.isVip)
        put("vipLabel", user.vipLabel)
        put("sign", user.sign)
    }

    private fun decodeUser(obj: JsonObject): UserSummary = UserSummary(
        mid = obj.longOr("mid"),
        name = obj.stringOr("name"),
        avatarUrl = obj.stringOr("avatarUrl"),
        level = obj.intOr("level"),
        isVip = obj.boolOr("isVip"),
        vipLabel = obj.stringOrNull("vipLabel"),
        sign = obj.stringOr("sign"),
    )

    private fun encodeStat(stat: VideoStat): JsonObject = buildJsonObject {
        put("viewCount", stat.viewCount)
        put("danmakuCount", stat.danmakuCount)
        put("likeCount", stat.likeCount)
        put("coinCount", stat.coinCount)
        put("favoriteCount", stat.favoriteCount)
        put("shareCount", stat.shareCount)
        put("replyCount", stat.replyCount)
    }

    private fun decodeStat(obj: JsonObject): VideoStat = VideoStat(
        viewCount = obj.longOr("viewCount"),
        danmakuCount = obj.longOr("danmakuCount"),
        likeCount = obj.longOr("likeCount"),
        coinCount = obj.longOr("coinCount"),
        favoriteCount = obj.longOr("favoriteCount"),
        shareCount = obj.longOr("shareCount"),
        replyCount = obj.longOr("replyCount"),
    )

    private fun encodePage(page: VideoPage): JsonObject = buildJsonObject {
        put("cid", page.cid)
        put("page", page.page)
        put("title", page.title)
        put("durationSec", page.durationSec)
    }

    private fun decodePage(obj: JsonObject): VideoPage = VideoPage(
        cid = obj.longOr("cid"),
        page = obj.intOr("page", 1),
        title = obj.stringOr("title"),
        durationSec = obj.longOr("durationSec"),
    )
}

internal fun List<VideoSummary>.encodeJsonArray(): JsonArray =
    JsonArray(map { VideoJsonCodec.encodeSummary(it) })
