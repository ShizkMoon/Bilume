package app.bilume.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
 * When the most recent pointer is a mouse or trackpad, a hovered clickable card switches its
 * container to `surfaceContainer` over 150ms without changing size, padding, or shadow. Touch and
 * stylus input never trigger the hover color; Reduce Motion switches it without an animation.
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
    contentPadding: PaddingValues = DefaultCardContentPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val contentModifier = remember(contentPadding) { Modifier.padding(contentPadding) }
    if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        val pressScale = BilumeMotion.pressScaleLayer(
            interactionSource = interactionSource,
            pressedScale = if (enabled) 0.985f else 1f,
        )
        val hovered by interactionSource.collectIsHoveredAsState()
        val hoverActive = isBilumeCardHoverActive(
            enabled = enabled,
            pointerSource = LocalPointerSource.current,
            hovered = hovered,
        )
        val targetColor = if (hoverActive) MaterialTheme.colorScheme.surfaceContainer else color
        val containerColor by animateColorAsState(
            targetValue = targetColor,
            animationSpec = if (rememberReduceMotion()) snap() else tween(150),
            label = "BilumeCardHoverColor",
        )
        val baseContentColor = contentColorFor(targetColor)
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
                .hoverable(interactionSource = interactionSource, enabled = enabled)
                .bilumeFocusBorder(shape),
            enabled = enabled,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            interactionSource = interactionSource,
        ) {
            Column(modifier = contentModifier, content = content)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = color,
        ) {
            Column(modifier = contentModifier, content = content)
        }
    }
}

private val DefaultCardContentPadding = PaddingValues(16.dp)

internal fun isBilumeCardHoverActive(
    enabled: Boolean,
    pointerSource: BilumePointerSource,
    hovered: Boolean,
): Boolean = enabled && hovered && pointerSource == BilumePointerSource.Mouse

private const val DisabledContentAlpha = 0.38f
