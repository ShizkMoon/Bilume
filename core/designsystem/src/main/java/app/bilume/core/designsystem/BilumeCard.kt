package app.bilume.core.designsystem

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Bilume card container.
 *
 * Uses `surfaceContainerLow` with the `largeIncreased` shape (20dp) and 16dp inner padding by
 * default. Do not nest cards; nest tonal containers only when a block needs its own grouping.
 *
 * Clickable cards scale to 0.985 while pressed with the theme's fast spatial spec; the scale is
 * skipped when Reduce Motion is active or when the card is disabled, leaving only the ripple.
 * Disabled clickable cards dim their content to the Material 3 disabled alpha.
 *
 * @param onClick when non-null the whole card is clickable and announces its button role.
 * @param enabled disables click handling and press scale; ignored for non-clickable cards.
 * @param color container color; defaults to `surfaceContainerLow`.
 * @param shape clip shape; defaults to `MaterialTheme.shapes.largeIncreased`.
 */
@Composable
fun BilumeCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    shape: Shape = MaterialTheme.shapes.largeIncreased,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale = BilumeMotion.pressScaleLayer(
            interactionSource = interactionSource,
            pressedScale = if (enabled) 0.985f else 1f,
        )
        val baseContentColor = contentColorFor(color)
        val contentColor = if (enabled) {
            baseContentColor
        } else {
            val resolved = if (baseContentColor == Color.Unspecified) {
                LocalContentColor.current
            } else {
                baseContentColor
            }
            resolved.copy(alpha = DisabledContentAlpha)
        }
        Surface(
            onClick = onClick,
            modifier = modifier
                .then(pressScale)
                .bilumeFocusBorder(shape),
            enabled = enabled,
            shape = shape,
            color = color,
            contentColor = contentColor,
            interactionSource = interactionSource,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = color,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

private const val DisabledContentAlpha = 0.38f
