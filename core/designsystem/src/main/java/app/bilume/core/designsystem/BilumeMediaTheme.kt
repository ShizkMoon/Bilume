package app.bilume.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * 媒体表面作用域：在播放器、弹幕和全屏查看器内部提供 M3 深色配色方案。
 *
 * 播放器控件、遮罩和角标统一读取 `MaterialTheme.colorScheme`，不再使用固定黑白常量；
 * 深色方案保证浅色主题下遮罩上的 onSurface 文本和图标仍然可读。
 */
@Composable
fun BilumeMediaTheme(content: @Composable () -> Unit) {
    val current = MaterialTheme.colorScheme
    val scheme = remember(current.primary, current.secondary, current.tertiary) {
        darkColorScheme(
            primary = current.primary,
            secondary = current.secondary,
            tertiary = current.tertiary,
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
