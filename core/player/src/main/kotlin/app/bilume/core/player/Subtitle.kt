package app.bilume.core.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.roundToLong

/**
 * 字幕轨元数据，来自 `player/wbi/v2` 的 `subtitle.subtitles[]`（docs/player-engine.md §7）。
 */
data class SubtitleTrack(
    val id: Long = 0,
    val lan: String,
    val lanDoc: String = "",
    val url: String,
)

/**
 * 字幕 cue，时间单位毫秒。
 */
data class SubtitleCue(
    val fromMs: Long,
    val toMs: Long,
    val content: String,
)

/**
 * B 站字幕 JSON 解析：`{ body: [{ from, to, content }] }`。
 */
object SubtitleParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(jsonText: String): List<SubtitleCue> {
        if (jsonText.isBlank()) return emptyList()
        val root = try {
            json.parseToJsonElement(jsonText)
        } catch (_: Exception) {
            return emptyList()
        }
        val body = (root as? JsonObject)?.get("body") as? JsonArray ?: return emptyList()
        return body.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val fromSec = obj.numberOrNull("from") ?: return@mapNotNull null
            val toSec = obj.numberOrNull("to") ?: return@mapNotNull null
            if (!fromSec.isFinite() || !toSec.isFinite()) return@mapNotNull null
            val fromMs = (fromSec * 1000.0).roundToLong()
            val toMs = (toSec * 1000.0).roundToLong()
            if (fromMs < 0L || toMs < fromMs) return@mapNotNull null
            val content = obj.stringOrNull("content")?.trim().orEmpty()
            if (content.isEmpty()) return@mapNotNull null
            SubtitleCue(fromMs = fromMs, toMs = toMs, content = content)
        }.sortedBy { it.fromMs }
    }

    /**
     * 字幕 URL 补全为 https：`//host/x.json` → `https://host/x.json`，`http://` → `https://`。
     */
    fun normalizeUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring("http://".length)
            else -> trimmed
        }
    }
}

/**
 * 字幕选择与当前 cue 查询（docs/player-engine.md §7）。
 *
 * 默认关闭；开启后优先 `zh-Hans`、`zh-CN`、`ai-zh`，其次任意中文，再其次首条可用字幕；
 * 记住上次语言，该语言不存在时回退默认序列。
 */
class SubtitleController(
    initialTracks: List<SubtitleTrack> = emptyList(),
    private val rememberedLan: String? = null,
) {
    private val _state = MutableStateFlow(SubtitleState())
    val state: StateFlow<SubtitleState> = _state.asStateFlow()

    init {
        if (initialTracks.isNotEmpty()) {
            setTracks(initialTracks)
        }
    }

    /** 更新可选字幕轨；保持已选语言（若仍存在）与开关状态。 */
    fun setTracks(tracks: List<SubtitleTrack>) {
        val normalized = tracks.map { it.copy(url = SubtitleParser.normalizeUrl(it.url)) }
        val current = _state.value
        val selected = normalized.firstOrNull { it.lan == current.selectedTrack?.lan }
            ?: selectPreferred(normalized, current.selectedTrack?.lan ?: rememberedLan)
        val sameTrack = selected?.lan == current.selectedTrack?.lan
        _state.value = current.copy(
            tracks = normalized,
            selectedTrack = selected,
            cues = if (sameTrack) current.cues else emptyList(),
            enabled = current.enabled && selected != null,
        )
    }

    /** 字幕默认关闭；开启时若无选中轨则按默认优先级选择。 */
    fun setEnabled(enabled: Boolean) {
        val current = _state.value
        val selected = current.selectedTrack ?: selectPreferred(current.tracks, rememberedLan)
        _state.value = current.copy(
            enabled = enabled && selected != null,
            selectedTrack = selected,
        )
    }

    /** 选择字幕语言并开启字幕；传 null 关闭字幕。 */
    fun selectLanguage(lan: String?) {
        val current = _state.value
        if (lan == null) {
            _state.value = current.copy(enabled = false)
            return
        }
        val track = current.tracks.firstOrNull { it.lan == lan } ?: return
        val changed = track.lan != current.selectedTrack?.lan
        _state.value = current.copy(
            selectedTrack = track,
            enabled = true,
            cues = if (changed) emptyList() else current.cues,
        )
    }

    fun setCues(lan: String, cues: List<SubtitleCue>) {
        val current = _state.value
        if (current.selectedTrack?.lan != lan) return
        _state.value = current.copy(cues = cues.sortedBy { it.fromMs })
    }

    fun setCuesJson(lan: String, jsonText: String) {
        setCues(lan, SubtitleParser.parse(jsonText))
    }

    /** 二分查找当前时刻的 cue；无匹配返回 null。 */
    fun cueAt(positionMs: Long): SubtitleCue? {
        val cues = _state.value.cues
        if (cues.isEmpty()) return null
        var low = 0
        var high = cues.size - 1
        var index = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].fromMs <= positionMs) {
                index = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (index < 0) return null
        val cue = cues[index]
        return if (positionMs < cue.toMs) cue else null
    }

    private fun selectPreferred(tracks: List<SubtitleTrack>, preferredLan: String?): SubtitleTrack? {
        if (tracks.isEmpty()) return null
        if (!preferredLan.isNullOrBlank()) {
            tracks.firstOrNull { it.lan == preferredLan }?.let { return it }
        }
        for (lan in PREFERRED_LANGUAGES) {
            tracks.firstOrNull { it.lan == lan }?.let { return it }
        }
        tracks.firstOrNull { isChinese(it) }?.let { return it }
        return tracks.first()
    }

    private fun isChinese(track: SubtitleTrack): Boolean {
        val lan = track.lan.lowercase()
        return lan.startsWith("zh") || lan.startsWith("ai-zh") || track.lanDoc.contains("中文")
    }

    private companion object {
        val PREFERRED_LANGUAGES = listOf("zh-Hans", "zh-CN", "ai-zh")
    }
}

data class SubtitleState(
    val tracks: List<SubtitleTrack> = emptyList(),
    val selectedTrack: SubtitleTrack? = null,
    val enabled: Boolean = false,
    val cues: List<SubtitleCue> = emptyList(),
) {
    val isAvailable: Boolean
        get() = tracks.isNotEmpty()
}

private fun JsonObject.numberOrNull(key: String): Double? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    return primitive.doubleOrNull
}

private fun JsonObject.stringOrNull(key: String): String? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    return primitive.content
}
