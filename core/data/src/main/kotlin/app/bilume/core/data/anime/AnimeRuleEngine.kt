package app.bilume.core.data.anime

import app.bilume.core.common.AppResult
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem

/**
 * Kazumi 规则搜索与剧集目录引擎抽象，隔离 core:data 对网络实现的直接依赖。
 */
interface AnimeRuleEngine {
    suspend fun search(ruleJson: String, keyword: String): AppResult<List<RuleSearchItem>>

    suspend fun chapters(ruleJson: String, detailUrl: String): AppResult<List<RuleChapterRoad>>
}
