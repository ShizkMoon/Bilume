package app.bilume.core.designsystem

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilumeContrastTest {
    private val levels = BilumeContrast.entries

    @Test
    fun `brand schemes meet contrast targets on every level`() {
        for (level in levels) {
            assertSchemeMeetsTargets("light/$level", BilumeColors.lightScheme(level), level)
            assertSchemeMeetsTargets("dark/$level", BilumeColors.darkScheme(level), level)
        }
    }

    @Test
    fun `harmonized material and expressive schemes meet standard targets`() {
        val bases = listOf(
            "expressiveLight" to expressiveLightColorScheme(),
            "lightColorScheme" to lightColorScheme(),
            "darkColorScheme" to darkColorScheme(),
        )
        for ((name, base) in bases) {
            val harmonized = BilumeColors.harmonize(base, BilumeContrast.Standard)
            assertSchemeMeetsTargets(name, harmonized, BilumeContrast.Standard)
        }
        assertSchemeMeetsTargets(
            "expressiveLight/High",
            BilumeColors.harmonize(expressiveLightColorScheme(), BilumeContrast.High),
            BilumeContrast.High,
        )
    }

    @Test
    fun `higher contrast levels are not weaker than lower ones`() {
        val light = levels.map { BilumeColors.lightScheme(it) }
        val dark = levels.map { BilumeColors.darkScheme(it) }
        for (schemes in listOf(light, dark)) {
            val ratios = schemes.map { contrastRatio(it.onSurfaceVariant, it.surfaceContainerHighest) }
            assertTrue("ratios should be monotonic: $ratios", ratios[0] <= ratios[1] + 1e-6)
            assertTrue("ratios should be monotonic: $ratios", ratios[1] <= ratios[2] + 1e-6)
            assertTrue("high contrast should raise the ratio: $ratios", ratios[2] > ratios[0])
            assertNotEquals(schemes[0], schemes[1])
            assertNotEquals(schemes[1], schemes[2])
        }
    }

    @Test
    fun `brand seed is bilibili pink`() {
        assertEquals(Color(0xFFFB7299), BilumeColors.BrandSeed)
    }

    @Test
    fun `shape tokens use material 3 defaults`() {
        assertEquals(CornerSize(16.dp), BilumeShapes.large.topStart)
        assertEquals(CornerSize(20.dp), BilumeShapes.largeIncreased.topStart)
        assertEquals(CornerSize(28.dp), BilumeShapes.extraLarge.topStart)
    }

    @Test
    fun `typography exposes all thirty styles including emphasized`() {
        val typography = BilumeTypography
        val baseline = listOf(
            typography.displayLarge, typography.displayMedium, typography.displaySmall,
            typography.headlineLarge, typography.headlineMedium, typography.headlineSmall,
            typography.titleLarge, typography.titleMedium, typography.titleSmall,
            typography.bodyLarge, typography.bodyMedium, typography.bodySmall,
            typography.labelLarge, typography.labelMedium, typography.labelSmall,
        )
        val emphasized = listOf(
            typography.displayLargeEmphasized, typography.displayMediumEmphasized,
            typography.displaySmallEmphasized, typography.headlineLargeEmphasized,
            typography.headlineMediumEmphasized, typography.headlineSmallEmphasized,
            typography.titleLargeEmphasized, typography.titleMediumEmphasized,
            typography.titleSmallEmphasized, typography.bodyLargeEmphasized,
            typography.bodyMediumEmphasized, typography.bodySmallEmphasized,
            typography.labelLargeEmphasized, typography.labelMediumEmphasized,
            typography.labelSmallEmphasized,
        )
        assertEquals(15, baseline.size)
        assertEquals(15, emphasized.size)
        // Emphasized styles keep the same size as their baseline counterparts.
        assertEquals(typography.titleLarge.fontSize, typography.titleLargeEmphasized.fontSize)
        assertEquals(typography.bodyLarge.lineHeight, typography.bodyLargeEmphasized.lineHeight)
    }

    private fun assertSchemeMeetsTargets(name: String, scheme: ColorScheme, level: BilumeContrast) {
        val text = when (level) {
            BilumeContrast.Standard -> 4.5
            BilumeContrast.Medium -> 7.0
            BilumeContrast.High -> 10.0
        }
        val ui = when (level) {
            BilumeContrast.Standard -> 3.0
            BilumeContrast.Medium -> 4.5
            BilumeContrast.High -> 6.0
        }
        fun check(label: String, fg: Color, bg: Color, target: Double) {
            val ratio = contrastRatio(fg, bg)
            assertTrue(
                "$name $label contrast=${"%.3f".format(ratio)} target=$target",
                ratio >= target - 1e-4,
            )
        }
        check("onPrimary/primary", scheme.onPrimary, scheme.primary, text)
        check("onPrimaryContainer/primaryContainer", scheme.onPrimaryContainer, scheme.primaryContainer, text)
        check("onSecondary/secondary", scheme.onSecondary, scheme.secondary, text)
        check("onSecondaryContainer/secondaryContainer", scheme.onSecondaryContainer, scheme.secondaryContainer, text)
        check("onTertiary/tertiary", scheme.onTertiary, scheme.tertiary, text)
        check("onTertiaryContainer/tertiaryContainer", scheme.onTertiaryContainer, scheme.tertiaryContainer, text)
        check("onError/error", scheme.onError, scheme.error, text)
        check("onErrorContainer/errorContainer", scheme.onErrorContainer, scheme.errorContainer, text)
        check("onBackground/background", scheme.onBackground, scheme.background, text)
        check("onSurface/surface", scheme.onSurface, scheme.surface, text)
        check("onSurface/surfaceContainerHighest", scheme.onSurface, scheme.surfaceContainerHighest, text)
        check("onSurfaceVariant/surfaceVariant", scheme.onSurfaceVariant, scheme.surfaceVariant, text)
        check(
            "onSurfaceVariant/surfaceContainerHighest",
            scheme.onSurfaceVariant,
            scheme.surfaceContainerHighest,
            text,
        )
        check("inverseOnSurface/inverseSurface", scheme.inverseOnSurface, scheme.inverseSurface, text)
        check("inversePrimary/inverseSurface", scheme.inversePrimary, scheme.inverseSurface, text)
        check("primary/surface", scheme.primary, scheme.surface, text)
        check("primary/surfaceContainerHighest", scheme.primary, scheme.surfaceContainerHighest, text)
        check("error/surface", scheme.error, scheme.surface, text)
        check("outline/surface", scheme.outline, scheme.surface, ui)
        check("outline/surfaceContainerHighest", scheme.outline, scheme.surfaceContainerHighest, ui)
    }
}
