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
     * character. Failing foreground tokens move toward black or white; background and container
     * tokens are never modified.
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
        primaryContainer = hsl(345f, 0.75f, 0.28f),
        onPrimaryContainer = hsl(345f, 0.95f, 0.92f),
        inversePrimary = hsl(345f, 0.80f, 0.40f),
        secondary = hsl(350f, 0.30f, 0.80f),
        onSecondary = hsl(350f, 0.25f, 0.20f),
        secondaryContainer = hsl(350f, 0.25f, 0.28f),
        onSecondaryContainer = hsl(350f, 0.40f, 0.90f),
        tertiary = hsl(28f, 0.60f, 0.78f),
        onTertiary = hsl(28f, 0.50f, 0.18f),
        tertiaryContainer = hsl(28f, 0.45f, 0.24f),
        onTertiaryContainer = hsl(28f, 0.70f, 0.90f),
        background = hsl(345f, 0.25f, 0.06f),
        onBackground = hsl(345f, 0.25f, 0.92f),
        surface = hsl(345f, 0.25f, 0.06f),
        onSurface = hsl(345f, 0.25f, 0.92f),
        surfaceVariant = hsl(345f, 0.12f, 0.26f),
        onSurfaceVariant = hsl(345f, 0.15f, 0.82f),
        outline = hsl(345f, 0.15f, 0.62f),
        outlineVariant = hsl(345f, 0.12f, 0.30f),
        inverseSurface = hsl(345f, 0.20f, 0.92f),
        inverseOnSurface = hsl(345f, 0.20f, 0.18f),
        error = hsl(0f, 0.90f, 0.80f),
        onError = hsl(0f, 0.80f, 0.18f),
        errorContainer = hsl(0f, 0.70f, 0.28f),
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
    // Every surface token a foreground can be drawn on, including the container ladder.
    val surfaces = listOf(
        surface,
        background,
        surfaceBright,
        surfaceDim,
        surfaceContainerLowest,
        surfaceContainerLow,
        surfaceContainer,
        surfaceContainerHigh,
        surfaceContainerHighest,
    )
    var s = this

    // Accent tokens that are also used as foreground text and icons on surfaces.
    s = s.fixForeground(s.primary, surfaces, textRatio) { copy(primary = it) }
    s = s.fixForeground(s.secondary, surfaces, textRatio) { copy(secondary = it) }
    s = s.fixForeground(s.tertiary, surfaces, textRatio) { copy(tertiary = it) }
    s = s.fixForeground(s.error, surfaces, textRatio) { copy(error = it) }

    // Content colors drawn on their paired containers.
    s = s.fixForeground(s.onPrimary, listOf(s.primary), textRatio) { copy(onPrimary = it) }
    s = s.fixForeground(s.onPrimaryContainer, listOf(s.primaryContainer), textRatio) {
        copy(onPrimaryContainer = it)
    }
    s = s.fixForeground(s.onSecondary, listOf(s.secondary), textRatio) { copy(onSecondary = it) }
    s = s.fixForeground(s.onSecondaryContainer, listOf(s.secondaryContainer), textRatio) {
        copy(onSecondaryContainer = it)
    }
    s = s.fixForeground(s.onTertiary, listOf(s.tertiary), textRatio) { copy(onTertiary = it) }
    s = s.fixForeground(s.onTertiaryContainer, listOf(s.tertiaryContainer), textRatio) {
        copy(onTertiaryContainer = it)
    }
    s = s.fixForeground(s.onError, listOf(s.error), textRatio) { copy(onError = it) }
    s = s.fixForeground(s.onErrorContainer, listOf(s.errorContainer), textRatio) {
        copy(onErrorContainer = it)
    }
    s = s.fixForeground(s.onBackground, listOf(s.background), textRatio) { copy(onBackground = it) }
    s = s.fixForeground(s.onSurface, surfaces, textRatio) { copy(onSurface = it) }
    s = s.fixForeground(s.onSurfaceVariant, surfaces + s.surfaceVariant, textRatio) {
        copy(onSurfaceVariant = it)
    }
    s = s.fixForeground(s.inverseOnSurface, listOf(s.inverseSurface), textRatio) {
        copy(inverseOnSurface = it)
    }
    s = s.fixForeground(s.inversePrimary, listOf(s.inverseSurface), textRatio) {
        copy(inversePrimary = it)
    }
    s = s.fixForeground(s.outline, surfaces, uiRatio) { copy(outline = it) }
    return s
}

private fun ColorScheme.fixForeground(
    foreground: Color,
    backgrounds: List<Color>,
    minRatio: Double,
    build: ColorScheme.(Color) -> ColorScheme,
): ColorScheme {
    val adjusted = ensureForegroundContrast(foreground, backgrounds, minRatio)
    return if (adjusted == foreground) this else build(adjusted)
}

/**
 * Moves [foreground] toward black or white until it reaches [minRatio] against every background
 * in [backgrounds]. Returns the extreme color when the backgrounds themselves cap the ratio.
 */
private fun ensureForegroundContrast(
    foreground: Color,
    backgrounds: List<Color>,
    minRatio: Double,
): Color {
    if (backgrounds.all { contrastRatio(foreground, it) >= minRatio }) return foreground
    val blackWorst = backgrounds.minOf { contrastRatio(Color.Black, it) }
    val whiteWorst = backgrounds.minOf { contrastRatio(Color.White, it) }
    val extreme = if (blackWorst >= whiteWorst) Color.Black else Color.White
    if (maxOf(blackWorst, whiteWorst) < minRatio) return mix(foreground, extreme, 1f)

    var low = 0f
    var high = 1f
    repeat(24) {
        val mid = (low + high) / 2f
        val candidate = mix(foreground, extreme, mid)
        if (backgrounds.all { contrastRatio(candidate, it) >= minRatio }) high = mid else low = mid
    }
    // Channel quantization can round the boundary fraction a step short of the target.
    var fraction = high
    var candidate = mix(foreground, extreme, fraction)
    repeat(8) {
        if (backgrounds.all { contrastRatio(candidate, it) >= minRatio } || fraction >= 1f) {
            return candidate
        }
        fraction = (fraction + 0.01f).coerceAtMost(1f)
        candidate = mix(foreground, extreme, fraction)
    }
    return candidate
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
