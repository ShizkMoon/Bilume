package app.bilume.core.data.anime

import app.bilume.core.common.AppResult
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import app.bilume.core.network.anime.KazumiXPathEngine

/**
 * 将网络层的 [KazumiXPathEngine] 适配为 [AnimeRuleEngine]。
 */
class AnimeRuleEngineAdapter(
    private val engine: KazumiXPathEngine,
) : AnimeRuleEngine {
    override suspend fun search(ruleJson: String, keyword: String): AppResult<List<RuleSearchItem>> =
        engine.search(ruleJson, keyword)

    override suspend fun chapters(ruleJson: String, detailUrl: String): AppResult<List<RuleChapterRoad>> =
        engine.chapters(ruleJson, detailUrl)
}
