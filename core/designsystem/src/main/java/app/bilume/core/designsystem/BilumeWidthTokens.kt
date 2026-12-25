package app.bilume.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared layout widths for responsive pages.
 *
 * Pages consume these tokens instead of repeating literal widths. Widths that depend on the
 * window use the content width provided by `AppScaffold` after the navigation rail has been
 * subtracted, never the raw window width.
 */
object BilumeWidthTokens {
    /** Single-column reading width for settings, history, rules and detail text. */
    val Reading: Dp = 720.dp

    /** List and conversation width without a side pane. */
    val List: Dp = 840.dp

    /** Wide browse grid cap for home and search results. */
    val Browse: Dp = 1280.dp

    /** Two-pane authentication layout cap. */
    val Auth: Dp = 1120.dp

    /** Maximum width for dialog content on wide windows. */
    val DialogMax: Dp = 560.dp

    /** Maximum width for sheet content on wide windows. */
    val SheetMax: Dp = 640.dp

    /** Search input and home search entry cap. */
    val SearchFieldMax: Dp = 560.dp

    /** Maximum width for inline state banners. */
    val InlineStateMax: Dp = Reading

    /** Guest profile column cap. */
    val GuestColumnMax: Dp = 560.dp

    /** Guest login card cap inside the guest column. */
    val GuestAccountCardMax: Dp = 480.dp

    /** Settings segmented control cap. */
    val SettingsSegmentedMax: Dp = 360.dp

    /** Settings dropdown field cap. */
    val SettingsDropdownMax: Dp = 480.dp

    /** Fixed profile sidebar width in the two-pane layout. */
    val ProfileSidebarWidth: Dp = 300.dp

    /** Minimum right-pane width when the profile layout uses two panes. */
    val ProfileSecondaryPaneMin: Dp = 360.dp

    /** Maximum width of the profile two-pane layout including horizontal padding. */
    val ProfileTwoPaneMax: Dp = 1320.dp

    /** Maximum width of the profile tab content in the two-pane layout. */
    val ProfileSecondaryMax: Dp = 960.dp

    /** Minimum content width for the messages two-pane layout. */
    val MessagesTwoPaneMin: Dp = 760.dp

    /** Maximum width of the messages conversation list pane. */
    val MessagesListPaneMax: Dp = 360.dp

    /** Minimum width of the messages thread pane. */
    val MessagesThreadPaneMin: Dp = 360.dp

    /** Fraction of content width used by the messages list pane. */
    const val MessagesListPaneFraction: Float = 0.34f

    /** Minimum width of a side pane opened by [BilumePaneSheet]. */
    val SidePaneMin: Dp = 320.dp

    /** Maximum width of a side pane opened by [BilumePaneSheet]. */
    val SidePaneMax: Dp = 460.dp

    /** Fraction of available width used by a side pane. */
    const val SidePaneWidthFraction: Float = 0.42f

    /** Single-column login card cap on compact and medium widths. */
    val LoginSingleColumnMax: Dp = 420.dp

    /** Minimum content width before the login page uses the two-pane brand layout. */
    val LoginTwoPaneMin: Dp = 720.dp

    /** Fraction of content width used by the home search entry before reaching its cap. */
    const val SearchPillWidthFraction: Float = 0.6f
}

/**
 * Width available to page content after the navigation rail and system insets are consumed.
 *
 * `AppScaffold` provides the measured content width. The default [Dp.Infinity] keeps standalone
 * previews and component tests that do not host the scaffold valid; [currentBilumeContentWidth]
 * resolves that default from the preview window configuration.
 */
val LocalBilumeContentWidth = compositionLocalOf<Dp> { Dp.Infinity }

/** Resolves the active content width, falling back to the window width outside `AppScaffold`. */
val currentBilumeContentWidth: Dp
    @Composable get() {
        val contentWidth = LocalBilumeContentWidth.current
        return if (contentWidth.value.isFinite()) {
            contentWidth
        } else {
            LocalConfiguration.current.screenWidthDp.dp
        }
    }

/** Maps an available content width to its [BilumeWidthClass]. */
fun bilumeContentWidthClass(contentWidth: Dp): BilumeWidthClass =
    BilumeWidthClass.fromWidthDp(contentWidth.value)

/**
 * Maps the measured content width to its width class, falling back to [fallback] when the
 * content width is unknown (for example in previews or tests without `AppScaffold`).
 */
fun bilumeContentWidthClass(contentWidth: Dp, fallback: BilumeWidthClass): BilumeWidthClass =
    if (contentWidth.value.isFinite()) bilumeContentWidthClass(contentWidth) else fallback

/** Width class derived from the content width after rail and insets, not the window width. */
val currentBilumeContentWidthClass: BilumeWidthClass
    @Composable get() {
        val contentWidth = LocalBilumeContentWidth.current
        return bilumeContentWidthClass(contentWidth, currentBilumeWidthClass)
    }

/**
 * Returns true when a primary pane plus a minimum secondary pane and gap fit in [contentWidth].
 *
 * All arguments are in dp. The comparison is inclusive so a pane at its exact minimum width
 * still fits.
 */
fun bilumeTwoPaneFits(
    contentWidth: Dp,
    primaryPaneWidth: Dp,
    secondaryPaneMinWidth: Dp,
    gap: Dp = 0.dp,
): Boolean = contentWidth >= primaryPaneWidth + secondaryPaneMinWidth + gap

/** Resolves the default side-pane width as clamp(320dp, available * 0.42, 460dp). */
fun bilumeSidePaneWidth(availableWidth: Dp): Dp =
    (availableWidth * BilumeWidthTokens.SidePaneWidthFraction).coerceIn(
        BilumeWidthTokens.SidePaneMin,
        BilumeWidthTokens.SidePaneMax,
    )
