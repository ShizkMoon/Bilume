package app.bilume.core.designsystem

import androidx.compose.foundation.shape.CircleShape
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
        assertEquals(CornerSize(4.dp), BilumeShapes.extraSmall.topStart)
        assertEquals(CornerSize(8.dp), BilumeShapes.small.topStart)
        assertEquals(CornerSize(12.dp), BilumeShapes.medium.topStart)
        assertEquals(CornerSize(16.dp), BilumeShapes.large.topStart)
        assertEquals(CornerSize(16.dp), BilumeShapes.large.bottomEnd)
        assertEquals(CornerSize(20.dp), BilumeShapes.largeIncreased.topStart)
        assertEquals(CornerSize(28.dp), BilumeShapes.extraLarge.topStart)
        assertEquals(CornerSize(32.dp), BilumeShapes.extraLargeIncreased.topStart)
        assertEquals(CornerSize(48.dp), BilumeShapes.extraExtraLarge.topStart)
        assertEquals(BilumeShapes.medium, BilumeShapeRoles.Cover)
        assertEquals(BilumeShapes.largeIncreased, BilumeShapeRoles.Card)
        assertEquals(BilumeShapes.large, BilumeShapeRoles.CompactCard)
        assertEquals(BilumeShapes.extraLarge, BilumeShapeRoles.Sheet)
        assertEquals(BilumeShapes.extraLarge, BilumeShapeRoles.Dialog)
        assertEquals(BilumeShapes.extraLarge, BilumeShapeRoles.Badge)
        assertEquals(CircleShape, BilumeShapeRoles.Chip)
    }

    @Test
    fun `foreground contrast covers surfaces primary container and error container`() {
        for (level in levels) {
            val text = textTarget(level)
            for ((name, scheme) in listOf(
                "light" to BilumeColors.lightScheme(level),
                "dark" to BilumeColors.darkScheme(level),
            )) {
                assertContrast("$name/$level onPrimaryContainer/primaryContainer", scheme.onPrimaryContainer, scheme.primaryContainer, text)
                assertContrast("$name/$level onErrorContainer/errorContainer", scheme.onErrorContainer, scheme.errorContainer, text)
                val containers = mapOf(
                    "surfaceContainerLowest" to scheme.surfaceContainerLowest,
                    "surfaceContainerLow" to scheme.surfaceContainerLow,
                    "surfaceContainer" to scheme.surfaceContainer,
                    "surfaceContainerHigh" to scheme.surfaceContainerHigh,
                    "surfaceContainerHighest" to scheme.surfaceContainerHighest,
                    "surface" to scheme.surface,
                )
                for ((token, background) in containers) {
                    assertContrast("$name/$level onSurface/$token", scheme.onSurface, background, text)
                    assertContrast("$name/$level onSurfaceVariant/$token", scheme.onSurfaceVariant, background, text)
                }
                assertContrast(
                    "$name/$level onSurfaceVariant/surfaceVariant",
                    scheme.onSurfaceVariant,
                    scheme.surfaceVariant,
                    text,
                )
            }
        }
    }

    @Test
    fun `harmonize keeps background and container tokens intact`() {
        val bases = listOf(
            "lightColorScheme" to lightColorScheme(),
            "darkColorScheme" to darkColorScheme(),
            "expressiveLightColorScheme" to expressiveLightColorScheme(),
            "brandLight" to BilumeColors.lightScheme(),
            "brandDark" to BilumeColors.darkScheme(),
        )
        for ((name, base) in bases) {
            for (level in levels) {
                val harmonized = BilumeColors.harmonize(base, level)
                assertEquals("$name/$level background", base.background, harmonized.background)
                assertEquals("$name/$level surface", base.surface, harmonized.surface)
                assertEquals("$name/$level surfaceBright", base.surfaceBright, harmonized.surfaceBright)
                assertEquals("$name/$level surfaceDim", base.surfaceDim, harmonized.surfaceDim)
                assertEquals("$name/$level surfaceVariant", base.surfaceVariant, harmonized.surfaceVariant)
                assertEquals("$name/$level surfaceContainerLowest", base.surfaceContainerLowest, harmonized.surfaceContainerLowest)
                assertEquals("$name/$level surfaceContainerLow", base.surfaceContainerLow, harmonized.surfaceContainerLow)
                assertEquals("$name/$level surfaceContainer", base.surfaceContainer, harmonized.surfaceContainer)
                assertEquals("$name/$level surfaceContainerHigh", base.surfaceContainerHigh, harmonized.surfaceContainerHigh)
                assertEquals("$name/$level surfaceContainerHighest", base.surfaceContainerHighest, harmonized.surfaceContainerHighest)
                assertEquals("$name/$level primaryContainer", base.primaryContainer, harmonized.primaryContainer)
                assertEquals("$name/$level secondaryContainer", base.secondaryContainer, harmonized.secondaryContainer)
                assertEquals("$name/$level tertiaryContainer", base.tertiaryContainer, harmonized.tertiaryContainer)
                assertEquals("$name/$level errorContainer", base.errorContainer, harmonized.errorContainer)
                assertEquals("$name/$level inverseSurface", base.inverseSurface, harmonized.inverseSurface)
            }
        }
    }

    @Test
    fun `harmonize raises failing foreground on error container`() {
        val base = lightColorScheme(
            errorContainer = Color(0xFF6B1010),
            onErrorContainer = Color(0xFF8B1A1A),
        )
        for (level in levels) {
            val harmonized = BilumeColors.harmonize(base, level)
            assertEquals(base.errorContainer, harmonized.errorContainer)
            assertContrast(
                "errorContainer/$level",
                harmonized.onErrorContainer,
                harmonized.errorContainer,
                textTarget(level),
            )
        }
        val darkBase = darkColorScheme(
            primaryContainer = Color(0xFF3A241F),
            onPrimaryContainer = Color(0xFF2A1815),
        )
        for (level in levels) {
            val harmonized = BilumeColors.harmonize(darkBase, level)
            assertEquals(darkBase.primaryContainer, harmonized.primaryContainer)
            assertContrast(
                "primaryContainer/$level",
                harmonized.onPrimaryContainer,
                harmonized.primaryContainer,
                textTarget(level),
            )
        }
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

    private fun textTarget(level: BilumeContrast): Double = when (level) {
        BilumeContrast.Standard -> 4.5
        BilumeContrast.Medium -> 7.0
        BilumeContrast.High -> 10.0
    }

    private fun assertContrast(label: String, fg: Color, bg: Color, target: Double) {
        val ratio = contrastRatio(fg, bg)
        assertTrue("$label contrast=${"%.3f".format(ratio)} target=$target", ratio >= target - 1e-4)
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
