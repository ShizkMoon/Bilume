package app.bilume.core.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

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
 * Milliseconds a loading state must persist before [BilumeSkeleton] becomes visible.
 *
 * Loads that finish faster than 200ms never draw a skeleton, so the page does not flash.
 */
const val BilumeSkeletonGateMillis: Long = 200L

/**
 * Returns true only after [loading] has stayed true for [delayMillis].
 *
 * Defaults to [BilumeSkeletonGateMillis] (200ms) so fast loads never flash placeholder content.
 * Use this to gate custom placeholders or to delay an entire skeleton block.
 *
 * @param loading whether the content is currently loading.
 * @param delayMillis gate duration in milliseconds; defaults to 200ms.
 */
@Composable
fun rememberSkeletonVisible(
    loading: Boolean,
    delayMillis: Long = BilumeSkeletonGateMillis,
): Boolean {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(loading, delayMillis) {
        if (loading) {
            delay(delayMillis)
            visible = true
        } else {
            visible = false
        }
    }
    return loading && visible
}

/**
 * Tonal skeleton placeholder with a restrained opacity pulse and a 200ms appear gate.
 *
 * The skeleton stays fully transparent for the first [showAfterMillis] (200ms) so loads shorter
 * than the gate never flash; it keeps its measured size during the gate. Uses
 * `surfaceContainerHigh` by default and never shimmers; the pulse is static when Reduce Motion is
 * active. Alpha is applied in the graphics layer so the pulse never changes layout size. Sizing
 * is provided by the caller's [modifier].
 *
 * @param modifier layout modifier that sets the placeholder size.
 * @param shape tonal shape; defaults to `MaterialTheme.shapes.medium`.
 * @param color placeholder color; defaults to `surfaceContainerHigh`.
 * @param showAfterMillis gate before the first visible frame; defaults to 200ms.
 */
@Composable
fun BilumeSkeleton(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    showAfterMillis: Long = BilumeSkeletonGateMillis,
) {
    val visible = rememberSkeletonVisible(loading = true, delayMillis = showAfterMillis)
    val reduceMotion = rememberReduceMotion()
    val pulse = if (reduceMotion) {
        null
    } else {
        rememberInfiniteTransition(label = "BilumeSkeletonPulse").animateFloat(
            initialValue = 1f,
            targetValue = SkeletonPulseMinAlpha,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = SkeletonPulseMillis, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "BilumeSkeletonAlpha",
        )
    }
    Box(
        modifier = modifier
            .graphicsLayer { alpha = if (visible) pulse?.value ?: 1f else 0f }
            .background(color = color, shape = shape),
    )
}

private const val SkeletonPulseMinAlpha = 0.6f
private const val SkeletonPulseMillis = 900

/**
 * Bilume snackbar host for transient failures and undo actions.
 *
 * Uses the Material 3 snackbar defaults: inverse surface pair and `extraSmall` shape. Avoids the
 * navigation bars and IME automatically, and adds [bottomOffset] for callers that position the
 * host above measured navigation chrome (for example the short bottom bar). Persistent or
 * blocking errors belong in [BilumeStateMessage], not in a snackbar.
 *
 * @param hostState snackbar queue to render.
 * @param modifier layout modifier applied before inset and offset padding.
 * @param bottomOffset extra bottom offset, typically the measured navigation chrome height;
 * defaults to 0dp.
 * @param windowInsets insets to avoid; defaults to the union of `navigationBars` and `ime`.
 */
@Composable
fun BilumeSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    bottomOffset: Dp = 0.dp,
    windowInsets: WindowInsets = WindowInsets.navigationBars.union(WindowInsets.ime),
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
            .windowInsetsPadding(windowInsets)
            .padding(bottom = bottomOffset),
    ) { data ->
        Snackbar(
            snackbarData = data,
            shape = SnackbarDefaults.shape,
            containerColor = SnackbarDefaults.color,
            contentColor = SnackbarDefaults.contentColor,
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

    /** 4dp grid primitive: fine gap inside components (text-to-badge, icon-to-label). */
    val FineGap = 4.dp

    /** 4dp grid primitive: compact gap inside components (small paddings and spacers). */
    val CompactGap = 8.dp
}
