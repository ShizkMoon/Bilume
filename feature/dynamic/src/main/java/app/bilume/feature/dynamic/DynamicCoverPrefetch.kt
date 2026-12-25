package app.bilume.feature.dynamic

import app.bilume.core.model.DynamicItem

/**
 * 动态卡片内可使用封面尺寸桶的图片位置；[nested] 表示位于转发引用块内，需要收缩目标宽度。
 */
internal data class DynamicCoverSlot(
    val url: String,
    val nested: Boolean,
)

/**
 * 提取动态卡片中按封面尺寸桶加载的图片：视频封面与文章封面。
 *
 * 转发内容最多展开一层；图片网格使用原始地址和布局约束，不在此预取范围内。
 */
internal fun DynamicCardUi.coverSlots(): List<DynamicCoverSlot> = when (val value = item) {
    is DynamicItem.Video -> value.video.coverSlot(nested = false)
    is DynamicItem.Article -> value.articleCoverSlot(nested = false)
    is DynamicItem.Forward -> if (value.originalUnavailable) {
        emptyList()
    } else {
        value.original?.nestedCoverSlots().orEmpty()
    }
    else -> emptyList()
}

private fun DynamicItem.nestedCoverSlots(): List<DynamicCoverSlot> = when (this) {
    is DynamicItem.Video -> video.coverSlot(nested = true)
    is DynamicItem.Article -> articleCoverSlot(nested = true)
    else -> emptyList()
}

private fun app.bilume.core.model.VideoSummary.coverSlot(nested: Boolean): List<DynamicCoverSlot> =
    if (coverUrl.isBlank()) emptyList() else listOf(DynamicCoverSlot(coverUrl, nested))

private fun DynamicItem.Article.articleCoverSlot(nested: Boolean): List<DynamicCoverSlot> {
    val value = coverUrl
    return if (value.isNullOrBlank()) emptyList() else listOf(DynamicCoverSlot(value, nested))
}
