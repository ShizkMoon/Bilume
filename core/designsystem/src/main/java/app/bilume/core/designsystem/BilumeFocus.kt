package app.bilume.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Draws a focus outline around a focusable component while it holds focus.
 *
 * The outline follows [shape], is inset inside the component bounds and draws over the content, so
 * layout size and placement stay unchanged. Focus changes invalidate only the draw phase.
 *
 * @param shape shape of the focusable component; the outline follows its corners.
 * @param color outline color; defaults to `MaterialTheme.colorScheme.primary`.
 * @param width outline stroke width; defaults to 2dp.
 */
@Composable
fun Modifier.bilumeFocusBorder(
    shape: Shape,
    color: Color = MaterialTheme.colorScheme.primary,
    width: Dp = 2.dp,
): Modifier {
    val focused = remember { mutableStateOf(false) }
    val decoration = remember(shape, color, width, focused) {
        Modifier
            .onFocusChanged { focused.value = it.isFocused }
            .drawWithContent {
                drawContent()
                if (focused.value) {
                    val stroke = width.toPx()
                    if (stroke > 0f) {
                        val outlineSize = Size(
                            width = (size.width - stroke).coerceAtLeast(0f),
                            height = (size.height - stroke).coerceAtLeast(0f),
                        )
                        val outline = shape.createOutline(outlineSize, layoutDirection, this)
                        translate(left = stroke / 2f, top = stroke / 2f) {
                            drawOutline(outline = outline, color = color, style = Stroke(width = stroke))
                        }
                    }
                }
            }
    }
    return this.then(decoration)
}

/**
 * Requests focus after the first frame when the component is composed in keyboard input mode.
 *
 * Touch and mouse input do not move focus, so taps never open the keyboard focus outline. Use it
 * on the first focus target of a screen reachable with a hardware keyboard or d-pad.
 *
 * @param focusRequester requester attached to the focus target.
 * @param enabled when false no focus is requested.
 */
@Composable
fun Modifier.bilumeInitialFocus(
    focusRequester: FocusRequester,
    enabled: Boolean = true,
): Modifier {
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(inputMode, enabled, focusRequester) {
        if (enabled && inputMode == InputMode.Keyboard) {
            withFrameNanos { }
            try {
                focusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // The target left composition before the first frame; nothing to focus.
            }
        }
    }
    return this.focusRequester(focusRequester)
}
