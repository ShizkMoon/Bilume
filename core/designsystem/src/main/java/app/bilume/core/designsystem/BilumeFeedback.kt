package app.bilume.core.designsystem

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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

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
    val inheritedPulse = LocalSkeletonPulseAlpha.current
    val reduceMotion = rememberReduceMotion()
    if (inheritedPulse == null && !reduceMotion) {
        BilumeSkeletonPulseProvider {
            BilumeSkeletonPlaceholder(modifier, shape, color, showAfterMillis)
        }
    } else {
        BilumeSkeletonPlaceholder(modifier, shape, color, showAfterMillis)
    }
}

@Composable
private fun BilumeSkeletonPlaceholder(
    modifier: Modifier,
    shape: Shape,
    color: Color,
    showAfterMillis: Long,
) {
    val visible = rememberSkeletonVisible(loading = true, delayMillis = showAfterMillis)
    val reduceMotion = rememberReduceMotion()
    val pulse = LocalSkeletonPulseAlpha.current
    val controller = pulse as? SharedSkeletonPulse
    DisposableEffect(controller, visible, reduceMotion) {
        if (controller != null && visible && !reduceMotion) {
            controller.acquire()
            onDispose { controller.release() }
        } else {
            onDispose {}
        }
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                alpha = when {
                    !visible -> 0f
                    reduceMotion || pulse == null -> 1f
                    else -> pulse.value
                }
            }
            .background(color = color, shape = shape),
    )
}

/**
 * 共享骨架脉冲透明度；所有 [BilumeSkeleton] 同步读取同一 0.6..1 的 alpha。
 *
 * 放在页面根部（或 [SkeletonGrid] 内部）时，所有骨架共享一个帧时钟与 alpha 状态；
 * 仅当至少一个可见骨架订阅时逐帧推进，空闲时不注册帧回调。
 * 每个骨架仅在 graphicsLayer lambda 内读取 alpha，不触发调用方重组。
 * Reduce Motion 下提供 `null`，骨架保持静态全不透明。
 */
val LocalSkeletonPulseAlpha = compositionLocalOf<State<Float>?> { null }

@Composable
fun BilumeSkeletonPulseProvider(content: @Composable () -> Unit) {
    if (LocalSkeletonPulseAlpha.current != null) {
        content()
        return
    }
    val reduceMotion = rememberReduceMotion()
    if (reduceMotion) {
        CompositionLocalProvider(LocalSkeletonPulseAlpha provides null, content = content)
        return
    }
    val pulse = remember { SharedSkeletonPulse() }
    LaunchedEffect(pulse) {
        snapshotFlow { pulse.activeCount > 0 }
            .distinctUntilChanged()
            .collectLatest { active ->
                if (!active) {
                    pulse.update(1f)
                } else {
                    var previousFrame = withFrameNanos { it }
                    var elapsedNanos = 0L
                    while (true) {
                        val frame = withFrameNanos { it }
                        elapsedNanos = (elapsedNanos + (frame - previousFrame))
                            .mod(SkeletonPulseHalfCycleNanos * 2)
                        previousFrame = frame
                        val fraction = if (elapsedNanos <= SkeletonPulseHalfCycleNanos) {
                            elapsedNanos.toFloat() / SkeletonPulseHalfCycleNanos
                        } else {
                            (SkeletonPulseHalfCycleNanos * 2 - elapsedNanos).toFloat() /
                                SkeletonPulseHalfCycleNanos
                        }
                        pulse.update(1f - (1f - SkeletonPulseMinAlpha) * fraction)
                    }
                }
            }
    }
    CompositionLocalProvider(LocalSkeletonPulseAlpha provides pulse, content = content)
}

/**
 * 单个共享时钟驱动的骨架透明度（0.6..1），仅在至少一个可见骨架订阅时逐帧推进。
 */
internal class SharedSkeletonPulse : State<Float> {
    private val alpha = mutableFloatStateOf(1f)
    private val consumers = mutableIntStateOf(0)

    override val value: Float
        get() = alpha.floatValue

    internal val activeCount: Int
        get() = consumers.intValue

    internal fun acquire() {
        consumers.intValue += 1
    }

    internal fun release() {
        consumers.intValue = (consumers.intValue - 1).coerceAtLeast(0)
    }

    internal fun update(value: Float) {
        alpha.floatValue = value
    }
}

private const val SkeletonPulseMinAlpha = 0.6f
private const val SkeletonPulseHalfCycleNanos = 1_000_000_000L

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
