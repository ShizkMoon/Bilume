package app.bilume.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Material 3 Expressive loading indicator centered in the available space.
 *
 * Use for short waits inside a section. Full-page loads use [BilumeStateMessage] with
 * [BilumeState.Loading].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeLoading(modifier: Modifier = Modifier) {
    LoadingIndicator(modifier = modifier)
}

/**
 * Static tonal skeleton placeholder.
 *
 * Uses `surfaceContainerHigh` by default and never shimmers; content fades in over the skeleton
 * once data arrives. Sizing is provided by the caller's [modifier].
 */
@Composable
fun BilumeSkeleton(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    Box(modifier = modifier.background(color = color, shape = shape))
}

/**
 * Bilume snackbar host for transient failures and undo actions.
 *
 * Uses the inverse surface pair and `medium` shape. Persistent or blocking errors belong in
 * [BilumeStateMessage], not in a snackbar.
 */
@Composable
fun BilumeSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        Snackbar(
            snackbarData = data,
            shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        )
    }
}

/**
 * Bilume layout tokens shared by pages and components.
 *
 * Use [BilumeWidthClass.horizontalPadding] for responsive page margins; these constants cover
 * the fixed spacing scale.
 */
object BilumeSpacing {
    /** Horizontal margin on Compact windows. */
    val CompactHorizontal = 16.dp

    /** Horizontal margin on Medium and wider windows. */
    val RegularHorizontal = 24.dp

    /** Inner padding for cards. */
    val CardPadding = 16.dp

    /** Gap between list items. */
    val ListItemGap = 12.dp

    /** Gap between sections. */
    val SectionGap = 24.dp

    /** Minimum touch target. */
    val TouchTarget = 48.dp

    /** Icon size in normal UI. */
    val Icon = 24.dp

    /** Icon size in empty and error states. */
    val StateIcon = 40.dp
}
