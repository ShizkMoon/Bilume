package app.bilume.core.data.anime

import app.bilume.core.model.AnimeSubject

/**
 * 已追番条目及其本地观看进度。
 *
 * [followedAtSec] 与 [updatedAtSec] 为 Unix 秒；[lastEpisodeLabel] 为最近记录的剧集标签。
 */
data class FollowedAnime(
    val subject: AnimeSubject,
    val followedAtSec: Long,
    val lastEpisodeLabel: String = "",
    val updatedAtSec: Long = 0L,
)

/**
 * 本地保存的 Kazumi 规则元数据与原文。
 */
data class AnimeRule(
    val id: String,
    val name: String,
    val version: String = "",
    val author: String = "",
    val baseUrl: String = "",
    val enabled: Boolean = true,
    val updatedAtSec: Long = 0L,
    val rawJson: String = "",
)

/**
 * 规则站点搜索与剧集解析得到的一个可播放章节候选。
 */
data class RulePlayOption(
    val ruleId: String,
    val ruleName: String,
    val matchedTitle: String,
    val roadName: String,
    val chapterTitle: String,
    val pageUrl: String,
)

const val DANMAKU_PROVIDER_BILI: String = "bili"
const val DANMAKU_PROVIDER_DANDANPLAY: String = "dandanplay"

/**
 * 弹幕匹配候选。
 *
 * [provider] 为 [DANMAKU_PROVIDER_BILI] 时使用 [cid]/[bvid]；
 * 为 [DANMAKU_PROVIDER_DANDANPLAY] 时使用 [episodeId]，[cid] 可为 0。
 */
data class DanmakuCandidate(
    val cid: Long,
    val bvid: String,
    val title: String,
    val author: String = "",
    val viewCount: Long = 0L,
    val score: Double = 0.0,
    val provider: String = DANMAKU_PROVIDER_BILI,
    val episodeId: Long = 0L,
)

/** 已保存的 Emby 配置摘要；不含 API Key。 */
data class EmbySourceConfigSummary(
    val baseUrl: String,
    val userId: String,
    val userName: String = "",
    val serverName: String = "",
) {
    val configured: Boolean
        get() = baseUrl.isNotBlank() && userId.isNotBlank()
}

/** 已保存的弹弹play 配置摘要；不含 AppSecret。 */
data class DandanplaySourceConfigSummary(
    val appId: String,
    val enabled: Boolean = true,
) {
    val configured: Boolean
        get() = appId.isNotBlank()
}

/** 供播放层选择 MediaSource 的 Emby 媒体类型建议。 */
enum class EmbyPlayMediaType {
    Progressive,
    Hls,
}

/**
 * Emby 播放请求 DTO：播放层用 [url] 与 [headers] 发起请求，并依据 [mediaType] 选择 Progressive 或 Hls。
 * 认证信息只放在请求头，不出现在 URL 查询串中。
 */
data class EmbyPlayRequest(
    val url: String,
    val headers: Map<String, String>,
    val mediaType: EmbyPlayMediaType = EmbyPlayMediaType.Progressive,
)
