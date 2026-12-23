package app.bilume.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** Pane layout requested by the destination currently shown inside the shell. */
enum class AppPaneMode {
    SinglePane,
    TwoPane,
}

/**
 * Mutable pane mode shared between the shell and feature screens.
 *
 * Defaults to [AppPaneMode.SinglePane]. A feature that takes over a short Medium window with a
 * two-pane layout sets [paneMode] to [AppPaneMode.TwoPane] while it is shown. Pane mode no longer
 * changes the navigation chrome: two-pane content only renders on secondary routes, which hide
 * the chrome, so the Medium window always uses the collapsed rail.
 */
@Stable
class AppPaneModeState(initial: AppPaneMode = AppPaneMode.SinglePane) {
    var paneMode: AppPaneMode by mutableStateOf(initial)

    internal companion object {
        val Saver: Saver<AppPaneModeState, Int> = Saver(
            save = { it.paneMode.ordinal },
            restore = { ordinal ->
                AppPaneModeState(AppPaneMode.entries.getOrElse(ordinal) { AppPaneMode.SinglePane })
            },
        )
    }
}

@Composable
fun rememberAppPaneModeState(initial: AppPaneMode = AppPaneMode.SinglePane): AppPaneModeState =
    rememberSaveable(saver = AppPaneModeState.Saver) { AppPaneModeState(initial) }

/** Provides the shell's [AppPaneModeState] to feature content composed inside the shell. */
val LocalAppPaneModeState = staticCompositionLocalOf<AppPaneModeState?> { null }
