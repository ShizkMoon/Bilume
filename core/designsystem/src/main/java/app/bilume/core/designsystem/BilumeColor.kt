package app.bilume.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Contrast level for [BilumeTheme].
 *
 * Material3 1.5.0 has no built-in contrast parameter on its color scheme builders, so Bilume
 * derives all three levels locally: [Standard] targets WCAG AA text contrast (4.5:1), [Medium]
 * raises it to 7:1 and [High] to 10:1. Interactive outlines scale from 3:1 to 4.5:1 to 6:1.
 */
enum class BilumeContrast {
    Standard,
    Medium,
    High,
}

/**
 * Bilume color schemes.
 *
 * Material3 1.5.0 only exposes dynamic color schemes and [lightColorScheme]/[darkColorScheme].
 * The fallback brand palette is generated from [BrandSeed] in HSL and then passed through
 * [harmonize] so every text and UI pair meets the selected [BilumeContrast] target.
 */
object BilumeColors {
    /** Bilibili pink brand seed used when dynamic color is unavailable or disabled. */
    val BrandSeed: Color = Color(0xFFFB7299)

    /** Brand light scheme for the requested contrast level. */
    fun lightScheme(contrast: BilumeContrast = BilumeContrast.Standard): ColorScheme =
        harmonize(rawLightScheme(), contrast)

    /** Brand dark scheme for the requested contrast level. */
    fun darkScheme(contrast: BilumeContrast = BilumeContrast.Standard): ColorScheme =
        harmonize(rawDarkScheme(), contrast)

    /**
     * Applies the Bilume contrast policy to any [ColorScheme], including dynamic color schemes.
     *
     * Colors already meeting the target ratio are left untouched so dynamic palettes keep their
     * character. Only failing pairs are moved toward the nearest black or white extreme.
     */
    fun harmonize(scheme: ColorScheme, contrast: BilumeContrast): ColorScheme =
        scheme.harmonizeContrast(contrast)
}

private fun hsl(hue: Float, saturation: Float, lightness: Float): Color =
    Color.hsl(hue = hue, saturation = saturation, lightness = lightness)

private fun rawLightScheme(): ColorScheme {
    val primary = hsl(345f, 0.82f, 0.38f)
    return lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = hsl(345f, 0.90f, 0.90f),
        onPrimaryContainer = hsl(345f, 0.75f, 0.14f),
        inversePrimary = hsl(345f, 0.80f, 0.80f),
        secondary = hsl(350f, 0.20f, 0.40f),
        onSecondary = Color.White,
        secondaryContainer = hsl(350f, 0.40f, 0.90f),
        onSecondaryContainer = hsl(350f, 0.40f, 0.14f),
        tertiary = hsl(28f, 0.42f, 0.38f),
        onTertiary = Color.White,
        tertiaryContainer = hsl(28f, 0.70f, 0.88f),
        onTertiaryContainer = hsl(28f, 0.60f, 0.14f),
        background = hsl(345f, 0.45f, 0.98f),
        onBackground = hsl(345f, 0.30f, 0.10f),
        surface = hsl(345f, 0.45f, 0.98f),
        onSurface = hsl(345f, 0.30f, 0.10f),
        surfaceVariant = hsl(345f, 0.25f, 0.90f),
        onSurfaceVariant = hsl(345f, 0.18f, 0.30f),
        outline = hsl(345f, 0.12f, 0.48f),
        outlineVariant = hsl(345f, 0.15f, 0.80f),
        inverseSurface = hsl(345f, 0.15f, 0.19f),
        inverseOnSurface = hsl(345f, 0.20f, 0.95f),
        error = hsl(0f, 0.75f, 0.40f),
        onError = Color.White,
        errorContainer = hsl(0f, 0.90f, 0.92f),
        onErrorContainer = hsl(0f, 0.70f, 0.14f),
        surfaceTint = primary,
        scrim = Color.Black,
        surfaceBright = hsl(345f, 0.40f, 0.98f),
        surfaceContainerLowest = hsl(345f, 0.40f, 1.00f),
        surfaceContainerLow = hsl(345f, 0.40f, 0.96f),
        surfaceContainer = hsl(345f, 0.35f, 0.94f),
        surfaceContainerHigh = hsl(345f, 0.30f, 0.92f),
        surfaceContainerHighest = hsl(345f, 0.28f, 0.90f),
        surfaceDim = hsl(345f, 0.25f, 0.87f),
    )
}

private fun rawDarkScheme(): ColorScheme {
    val primary = hsl(345f, 0.85f, 0.78f)
    return darkColorScheme(
        primary = primary,
        onPrimary = hsl(345f, 0.75f, 0.18f),
        primaryContainer = hsl(345f, 0.75f, 0.30f),
        onPrimaryContainer = hsl(345f, 0.95f, 0.92f),
        inversePrimary = hsl(345f, 0.80f, 0.40f),
        secondary = hsl(350f, 0.30f, 0.80f),
        onSecondary = hsl(350f, 0.25f, 0.20f),
        secondaryContainer = hsl(350f, 0.25f, 0.30f),
        onSecondaryContainer = hsl(350f, 0.40f, 0.90f),
        tertiary = hsl(28f, 0.60f, 0.78f),
        onTertiary = hsl(28f, 0.50f, 0.18f),
        tertiaryContainer = hsl(28f, 0.45f, 0.30f),
        onTertiaryContainer = hsl(28f, 0.70f, 0.90f),
        background = hsl(345f, 0.25f, 0.06f),
        onBackground = hsl(345f, 0.25f, 0.92f),
        surface = hsl(345f, 0.25f, 0.06f),
        onSurface = hsl(345f, 0.25f, 0.92f),
        surfaceVariant = hsl(345f, 0.12f, 0.30f),
        onSurfaceVariant = hsl(345f, 0.15f, 0.82f),
        outline = hsl(345f, 0.15f, 0.62f),
        outlineVariant = hsl(345f, 0.12f, 0.30f),
        inverseSurface = hsl(345f, 0.20f, 0.92f),
        inverseOnSurface = hsl(345f, 0.20f, 0.18f),
        error = hsl(0f, 0.90f, 0.80f),
        onError = hsl(0f, 0.80f, 0.18f),
        errorContainer = hsl(0f, 0.70f, 0.30f),
        onErrorContainer = hsl(0f, 0.90f, 0.90f),
        surfaceTint = primary,
        scrim = Color.Black,
        surfaceBright = hsl(345f, 0.20f, 0.24f),
        surfaceContainerLowest = hsl(345f, 0.20f, 0.04f),
        surfaceContainerLow = hsl(345f, 0.20f, 0.10f),
        surfaceContainer = hsl(345f, 0.20f, 0.12f),
        surfaceContainerHigh = hsl(345f, 0.20f, 0.17f),
        surfaceContainerHighest = hsl(345f, 0.20f, 0.22f),
        surfaceDim = hsl(345f, 0.25f, 0.06f),
    )
}

private fun ColorScheme.harmonizeContrast(level: BilumeContrast): ColorScheme {
    val textRatio = when (level) {
        BilumeContrast.Standard -> 4.5
        BilumeContrast.Medium -> 7.0
        BilumeContrast.High -> 10.0
    }
    val uiRatio = when (level) {
        BilumeContrast.Standard -> 3.0
        BilumeContrast.Medium -> 4.5
        BilumeContrast.High -> 6.0
    }
    var s = this

    s = s.fixPair(s.onPrimary, s.primary, textRatio) { fg, bg -> copy(onPrimary = fg, primary = bg) }
    s = s.fixPair(s.primary, s.surface, textRatio) { fg, bg -> copy(primary = fg, surface = bg) }
    s = s.fixPair(s.onPrimaryContainer, s.primaryContainer, textRatio) { fg, bg ->
        copy(onPrimaryContainer = fg, primaryContainer = bg)
    }
    s = s.fixPair(s.onSecondary, s.secondary, textRatio) { fg, bg -> copy(onSecondary = fg, secondary = bg) }
    s = s.fixPair(s.onSecondaryContainer, s.secondaryContainer, textRatio) { fg, bg ->
        copy(onSecondaryContainer = fg, secondaryContainer = bg)
    }
    s = s.fixPair(s.onTertiary, s.tertiary, textRatio) { fg, bg -> copy(onTertiary = fg, tertiary = bg) }
    s = s.fixPair(s.onTertiaryContainer, s.tertiaryContainer, textRatio) { fg, bg ->
        copy(onTertiaryContainer = fg, tertiaryContainer = bg)
    }
    s = s.fixPair(s.onError, s.error, textRatio) { fg, bg -> copy(onError = fg, error = bg) }
    s = s.fixPair(s.error, s.surface, textRatio) { fg, bg -> copy(error = fg, surface = bg) }
    s = s.fixPair(s.onErrorContainer, s.errorContainer, textRatio) { fg, bg ->
        copy(onErrorContainer = fg, errorContainer = bg)
    }
    s = s.fixPair(s.onBackground, s.background, textRatio) { fg, bg -> copy(onBackground = fg, background = bg) }
    s = s.fixPair(s.onSurface, s.surface, textRatio) { fg, bg -> copy(onSurface = fg, surface = bg) }
    s = s.fixPair(s.onSurface, s.surfaceContainerHighest, textRatio) { fg, bg ->
        copy(onSurface = fg, surfaceContainerHighest = bg)
    }
    s = s.fixPair(s.onSurfaceVariant, s.surfaceVariant, textRatio) { fg, bg ->
        copy(onSurfaceVariant = fg, surfaceVariant = bg)
    }
    s = s.fixPair(s.onSurfaceVariant, s.surfaceContainerHighest, textRatio) { fg, bg ->
        copy(onSurfaceVariant = fg, surfaceContainerHighest = bg)
    }
    s = s.fixPair(s.inverseOnSurface, s.inverseSurface, textRatio) { fg, bg ->
        copy(inverseOnSurface = fg, inverseSurface = bg)
    }
    s = s.fixPair(s.inversePrimary, s.inverseSurface, textRatio) { fg, bg ->
        copy(inversePrimary = fg, inverseSurface = bg)
    }
    s = s.fixPair(s.primary, s.surfaceContainerHighest, textRatio) { fg, bg ->
        copy(primary = fg, surfaceContainerHighest = bg)
    }
    s = s.fixPair(s.outline, s.surface, uiRatio) { fg, bg -> copy(outline = fg, surface = bg) }
    s = s.fixPair(s.outline, s.surfaceContainerHighest, uiRatio) { fg, bg ->
        copy(outline = fg, surfaceContainerHighest = bg)
    }
    return s
}

private fun ColorScheme.fixPair(
    fg: Color,
    bg: Color,
    ratio: Double,
    build: ColorScheme.(fg: Color, bg: Color) -> ColorScheme,
): ColorScheme {
    val (adjustedFg, adjustedBg) = ensureContrast(fg, bg, ratio)
    return if (adjustedFg == fg && adjustedBg == bg) this else build(adjustedFg, adjustedBg)
}

internal fun ensureContrast(fg: Color, bg: Color, minRatio: Double): Pair<Color, Color> {
    if (contrastRatio(fg, bg) >= minRatio) return fg to bg

    val bgLuminance = relativeLuminance(bg.toArgbInt())
    val fgExtreme = if (bgLuminance > 0.179) Color.Black else Color.White
    val extremeFg = mix(fg, fgExtreme, 1f)
    if (contrastRatio(extremeFg, bg) >= minRatio) {
        return mix(fg, fgExtreme, minimumFraction(fg, fgExtreme, bg, minRatio)) to bg
    }

    val fgLuminance = relativeLuminance(fg.toArgbInt())
    val bgExtreme = if (fgLuminance > 0.179) Color.Black else Color.White
    val extremeBg = mix(bg, bgExtreme, 1f)
    if (contrastRatio(fg, extremeBg) >= minRatio) {
        return fg to mix(bg, bgExtreme, minimumFraction(bg, bgExtreme, fg, minRatio, bgIsBackground = true))
    }
    return extremeFg to extremeBg
}

private fun minimumFraction(
    from: Color,
    to: Color,
    counterpart: Color,
    minRatio: Double,
    bgIsBackground: Boolean = false,
): Float {
    var low = 0f
    var high = 1f
    repeat(24) {
        val mid = (low + high) / 2f
        val candidate = mix(from, to, mid)
        val ratio = if (bgIsBackground) contrastRatio(counterpart, candidate) else contrastRatio(candidate, counterpart)
        if (ratio >= minRatio) high = mid else low = mid
    }
    return high
}

private fun mix(from: Color, to: Color, fraction: Float): Color = Color(
    red = from.red + (to.red - from.red) * fraction,
    green = from.green + (to.green - from.green) * fraction,
    blue = from.blue + (to.blue - from.blue) * fraction,
    alpha = from.alpha + (to.alpha - from.alpha) * fraction,
)

internal fun contrastRatio(foreground: Color, background: Color): Double {
    val first = relativeLuminance(foreground.toArgbInt())
    val second = relativeLuminance(background.toArgbInt())
    val lighter = max(first, second)
    val darker = min(first, second)
    return (lighter + 0.05) / (darker + 0.05)
}

internal fun relativeLuminance(argb: Int): Double {
    val red = linearize((argb shr 16) and 0xFF)
    val green = linearize((argb shr 8) and 0xFF)
    val blue = linearize(argb and 0xFF)
    return 0.2126 * red + 0.7152 * green + 0.0722 * blue
}

private fun linearize(channel: Int): Double {
    val normalized = channel / 255.0
    return if (normalized <= 0.04045) normalized / 12.92 else ((normalized + 0.055) / 1.055).pow(2.4)
}

private fun Color.toArgbInt(): Int {
    val alpha = (this.alpha * 255f).roundToInt().coerceIn(0, 255)
    val red = (this.red * 255f).roundToInt().coerceIn(0, 255)
    val green = (this.green * 255f).roundToInt().coerceIn(0, 255)
    val blue = (this.blue * 255f).roundToInt().coerceIn(0, 255)
    return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
}
