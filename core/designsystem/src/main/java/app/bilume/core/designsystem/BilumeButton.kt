package app.bilume.core.designsystem

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Visual role of [BilumeButton]. */
enum class BilumeButtonStyle {
    /** Main action: filled button in the primary color. */
    Primary,

    /** Secondary action: filled tonal button. */
    Secondary,

    /** Destructive action: outlined button with error content color. */
    Destructive,
}

/**
 * Bilume text button.
 *
 * Maps to Material 3 Expressive buttons with the default button shape family: [Button] for
 * [BilumeButtonStyle.Primary], [FilledTonalButton] for [BilumeButtonStyle.Secondary], and
 * [OutlinedButton] with error content for [BilumeButtonStyle.Destructive]. The shape family
 * morphs between resting and pressed states. Material 3 keeps the 48dp minimum touch target.
 *
 * @param text visible button label; it may wrap under large font scales.
 * @param onClick invoked when the button is activated.
 * @param icon optional leading icon; decorative because [text] is always present.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: BilumeButtonStyle = BilumeButtonStyle.Primary,
    icon: ImageVector? = null,
) {
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            BilumeIcon(icon = icon, contentDescription = null, size = 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = MaterialTheme.typography.labelLargeEmphasized)
    }

    when (style) {
        BilumeButtonStyle.Primary -> Button(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            modifier = modifier.bilumeFocusBorder(ButtonDefaults.shape),
            enabled = enabled,
            content = content,
        )

        BilumeButtonStyle.Secondary -> FilledTonalButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            modifier = modifier.bilumeFocusBorder(ButtonDefaults.filledTonalShape),
            enabled = enabled,
            content = content,
        )

        BilumeButtonStyle.Destructive -> OutlinedButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            modifier = modifier.bilumeFocusBorder(ButtonDefaults.outlinedShape),
            enabled = enabled,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
            content = content,
        )
    }
}

/**
 * Bilume icon-only button with the Material 3 48dp minimum touch target.
 *
 * @param icon icon vector to draw.
 * @param contentDescription TalkBack label; pass `null` only when adjacent visible text names the
 * action.
 * @param tonal use a tonal container for secondary or selected actions.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tonal: Boolean = false,
) {
    if (tonal) {
        FilledTonalIconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier.bilumeFocusBorder(IconButtonDefaults.filledShape),
            enabled = enabled,
        ) {
            BilumeIcon(icon = icon, contentDescription = contentDescription)
        }
    } else {
        IconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier.bilumeFocusBorder(IconButtonDefaults.standardShape),
            enabled = enabled,
        ) {
            BilumeIcon(icon = icon, contentDescription = contentDescription)
        }
    }
}
