package app.bilume.core.designsystem

import androidx.compose.ui.graphics.Color

/**
 * Fixed colors for media and code surfaces that never follow the light/dark theme.
 *
 * Every foreground/background pair targets at least 4.5:1 WCAG AA contrast on both pure-white
 * and pure-black video frames so the player chrome stays readable in either extreme.
 */
object BilumeFixedColors {
    /** Player video surface; pure black stays neutral under any frame. */
    val PlayerBackground: Color = Color.Black

    /** Player chrome icons, time text, and active seek elements. */
    val PlayerChrome: Color = Color.White

    /**
     * On-video scrim and control container, 55% black (`#8C000000`).
     *
     * Over a pure-white frame (`#FFFFFF`) it composites to `#737373`, giving white chrome about
     * 4.74:1; over a pure-black frame it stays above 21:1.
     */
    val PlayerScrim: Color = Color(0x8C000000)

    /**
     * Player control bar container. Uses the same 55% black target as [PlayerScrim] so white
     * controls keep at least 4.5:1 over a pure-white frame (the older 40% black value only
     * reached 2.85:1 there).
     */
    val PlayerControlContainer: Color = PlayerScrim

    /**
     * Duration and badge pill background, 60% black (`#99000000`).
     *
     * Over a pure-white frame it composites to `#666666`, giving white text about 5.74:1; over a
     * pure-black frame it stays 21:1.
     */
    val DurationBadgeScrim: Color = Color(0x99000000)

    /**
     * Media scrim behind badges, carousel gradients, and progress tracks, 55% black (`#8C000000`).
     *
     * Same value as [PlayerScrim], exposed under the Bilby media token name so shelf cards and
     * overlays read as media surfaces rather than player chrome.
     */
    val ScrimOnMedia: Color = Color(0x8C000000)

    /** Foreground text and icons drawn on top of media covers, always pure white. */
    val OnMedia: Color = Color.White

    /** QR code quiet zone and module background; always white regardless of theme. */
    val QrBackground: Color = Color.White

    /** QR code modules; black on [QrBackground] is 21:1, with the 4-module quiet zone preserved. */
    val QrForeground: Color = Color.Black
}
