package app.bilume.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 小型语义徽标：属性、状态或计数的 tonal 标签，不用于未读红点。
 *
 * 形状跟随主题 `extraLarge`（Full），文字用 `labelSmallEmphasized` 与等宽数字。
 * 未读角标只在“消息”导航项与会话列表使用 M3 Badge，不用本组件替代。
 *
 * @param text 徽标文字，例如“置顶”“大会员”。
 * @param containerColor 容器色；默认 `secondaryContainer`。
 * @param contentColor 文字色；默认 `onSecondaryContainer`。
 */
@Composable
fun SemanticBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmallEmphasized.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 用户等级徽标：`LV1`–`LV6` 的 tonal 标签。
 *
 * @param level 用户等级；小于 1 时不渲染，大于 6 按 6 显示。
 */
@Composable
fun LevelBadge(level: Int, modifier: Modifier = Modifier) {
    if (level <= 0) return
    SemanticBadge(
        text = "LV${level.coerceAtMost(6)}",
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    )
}
