package app.bilume.core.designsystem

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

/**
 * Window width class defined by the Bilume design system.
 *
 * The class is derived from the window width in dp, not from device type or orientation.
 * Ranges are left-closed and right-open:
 *
 * | Class | Width (dp) |
 * |---|---|
 * | [Compact] | < 600 |
 * | [Medium] | 600–839 |
 * | [Expanded] | 840–1199 |
 * | [Large] | 1200–1599 |
 * | [XL] | >= 1600 |
 *
 * Split screen, rotation and freeform windows all resolve through [rememberBilumeWidthClass].
 */
enum class BilumeWidthClass {
    Compact,
    Medium,
    Expanded,
    Large,
    XL,
    ;

    /** Horizontal page padding: 16dp for [Compact], 24dp otherwise. */
    val horizontalPadding: Dp
        get() = if (this == Compact) 16.dp else 24.dp

    companion object {
        /** Inclusive lower bound for [Medium]. */
        const val MediumMinWidthDp: Float = 600f

        /** Inclusive lower bound for [Expanded]. */
        const val ExpandedMinWidthDp: Float = 840f

        /** Inclusive lower bound for [Large]. */
        const val LargeMinWidthDp: Float = 1200f

        /** Inclusive lower bound for [XL]. */
        const val XLMinWidthDp: Float = 1600f

        /** Resolves a width in dp to its [BilumeWidthClass]. */
        fun fromWidthDp(widthDp: Float): BilumeWidthClass = when {
            widthDp < MediumMinWidthDp -> Compact
            widthDp < ExpandedMinWidthDp -> Medium
            widthDp < LargeMinWidthDp -> Expanded
            widthDp < XLMinWidthDp -> Large
            else -> XL
        }

        /** Resolves an integer width in dp to its [BilumeWidthClass]. */
        fun fromWidthDp(widthDp: Int): BilumeWidthClass = fromWidthDp(widthDp.toFloat())
    }
}

/**
 * Provides the current [BilumeWidthClass] to the composition tree.
 *
 * [BilumeTheme] supplies the value from the current window metrics. The default is
 * [BilumeWidthClass.Compact] so previews and isolated component tests remain usable.
 */
val LocalBilumeWidthClass = staticCompositionLocalOf { BilumeWidthClass.Compact }

/**
 * Reads the current window metrics and returns its [BilumeWidthClass].
 *
 * Uses material3-adaptive `currentWindowAdaptiveInfo(supportLargeAndXLargeWidth = true)` so
 * Large and XL buckets are reported as well. Recomposition follows window size changes.
 *
 * The deprecated overload is intentional: DESIGN.md forbids the `V2` replacement, and
 * material3-adaptive 1.3.0 still computes the same window metrics internally.
 */
@Suppress("DEPRECATION")
@Composable
fun rememberBilumeWidthClass(): BilumeWidthClass {
    val adaptiveInfo = currentWindowAdaptiveInfo(supportLargeAndXLargeWidth = true)
    return bilumeWidthClassFor(adaptiveInfo.windowSizeClass)
}

internal fun bilumeWidthClassFor(windowSizeClass: WindowSizeClass): BilumeWidthClass =
    BilumeWidthClass.fromWidthDp(windowSizeClass.minWidthDp)
