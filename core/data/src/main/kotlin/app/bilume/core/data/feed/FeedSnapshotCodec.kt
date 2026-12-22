package app.bilume.core.data.feed

import app.bilume.core.data.support.VideoJsonCodec
import app.bilume.core.data.support.arrOrNull
import app.bilume.core.data.support.boolOr
import app.bilume.core.data.support.parseJsonObject
import app.bilume.core.data.support.stringOrNull
import app.bilume.core.model.VideoCard
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 首页快照 payload 的独立 DTO 编解码（Room `feed_snapshots.payload`）。
 *
 * 版本不符、JSON 损坏或缺少卡片数组时返回 null，调用方应丢弃整行并重新拉取。
 */
object FeedSnapshotCodec {
    const val VERSION: Int = 1

    data class Payload(
        val cards: List<VideoCard>,
        val nextKey: String?,
        val end: Boolean,
    )

    fun encode(cards: List<VideoCard>, nextKey: String?, end: Boolean): String {
        val json = buildJsonObject {
            put("version", VERSION)
            put("nextKey", nextKey)
            put("end", end)
            put(
                "cards",
                JsonArray(cards.map { VideoJsonCodec.encodeSummary(it) }),
            )
        }
        return json.toString()
    }

    fun decode(text: String): Payload? {
        val root = parseJsonObject(text) ?: return null
        if (root["version"]?.toString()?.toIntOrNull() != VERSION) return null
        val array = root.arrOrNull("cards") ?: return null
        val cards = ArrayList<VideoCard>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: return null
            val card = VideoJsonCodec.decodeSummary(obj) ?: return null
            cards.add(card)
        }
        return Payload(
            cards = cards,
            nextKey = root.stringOrNull("nextKey"),
            end = root.boolOr("end"),
        )
    }
}
