package app.bilume.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Most recent pointer kind seen by the app root.
 *
 * Used to scope hover affordances to mouse and trackpad input: touch and stylus never leave a
 * hover state behind, so components can gate color changes on [BilumePointerSource.Mouse].
 */
enum class BilumePointerSource {
    Touch,
    Stylus,
    Mouse,
    Unknown,
}

/**
 * Maps a Compose [PointerType] to the design-system pointer source.
 *
 * Eraser folds into [BilumePointerSource.Stylus] because both are pen input.
 */
internal fun bilumePointerSourceFor(type: PointerType): BilumePointerSource = when (type) {
    PointerType.Touch -> BilumePointerSource.Touch
    PointerType.Stylus,
    PointerType.Eraser,
    -> BilumePointerSource.Stylus
    PointerType.Mouse -> BilumePointerSource.Mouse
    else -> BilumePointerSource.Unknown
}

/**
 * The most recent pointer kind observed by [BilumePointerSourceRoot].
 *
 * Defaults to [BilumePointerSource.Unknown] outside the root so isolated previews and tests keep
 * working without hover.
 */
val LocalPointerSource: ProvidableCompositionLocal<BilumePointerSource> =
    compositionLocalOf { BilumePointerSource.Unknown }

/**
 * Root container that records the latest pointer kind at [PointerEventPass.Initial] and provides
 * it through [LocalPointerSource].
 *
 * Observing at the initial pass runs before child handlers can consume the event, so hover state
 * stays accurate even when a child claims the gesture.
 */
@Composable
fun BilumePointerSourceRoot(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    var pointerSource by remember { mutableStateOf(BilumePointerSource.Unknown) }
    Box(
        modifier = modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pointerType = event.changes.firstOrNull()?.type ?: PointerType.Unknown
                    val next = bilumePointerSourceFor(pointerType)
                    if (next != pointerSource) {
                        pointerSource = next
                    }
                }
            }
        },
    ) {
        CompositionLocalProvider(LocalPointerSource provides pointerSource) {
            content()
        }
    }
}
