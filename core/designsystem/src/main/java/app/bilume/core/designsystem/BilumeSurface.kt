package app.bilume.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Tonal surface used as the base of pages, cards, and panels.
 *
 * Uses Material 3 tonal elevation only; no custom shadow, border, or gradient is added.
 *
 * @param color surface container color; defaults to `surface`.
 * @param shape clip shape; defaults to a plain rectangle, while cards pass `MaterialTheme.shapes.largeIncreased`.
 * @param tonalElevation tonal elevation for nested containers; 0dp at page level.
 */
@Composable
fun BilumeSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    color: Color = MaterialTheme.colorScheme.surface,
    tonalElevation: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        tonalElevation = tonalElevation,
        content = content,
    )
}

/**
 * Edge-to-edge page container.
 *
 * Applies the `surface` color and pads content by [contentWindowInsets] (status bars, navigation
 * bars, display cutout, and IME by default). Pages that host their own bottom sheet or player
 * chrome can pass a narrower inset.
 *
 * @param contentWindowInsets insets consumed by the page; defaults to `WindowInsets.safeDrawing`.
 */
@Composable
fun BilumePage(
    modifier: Modifier = Modifier,
    contentWindowInsets: WindowInsets = WindowInsets.safeDrawing,
    content: @Composable BoxScope.() -> Unit,
) {
    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(contentWindowInsets),
            content = content,
        )
    }
}
