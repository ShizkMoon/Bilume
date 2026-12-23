package app.bilume.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilumeTypographyTest {
    private val base = Typography()
    private val typography = BilumeTypography

    @Test
    fun `emphasized weights are capped for cjk glyphs`() {
        val semiBold = listOf(
            typography.displayLargeEmphasized,
            typography.displayMediumEmphasized,
            typography.displaySmallEmphasized,
            typography.headlineLargeEmphasized,
            typography.headlineMediumEmphasized,
            typography.headlineSmallEmphasized,
            typography.titleLargeEmphasized,
            typography.titleMediumEmphasized,
            typography.titleSmallEmphasized,
            typography.labelLargeEmphasized,
            typography.labelMediumEmphasized,
            typography.labelSmallEmphasized,
        )
        semiBold.forEach { assertEquals(FontWeight.SemiBold, it.fontWeight) }

        val medium = listOf(
            typography.bodyLargeEmphasized,
            typography.bodyMediumEmphasized,
            typography.bodySmallEmphasized,
        )
        medium.forEach { assertEquals(FontWeight.Medium, it.fontWeight) }
    }

    @Test
    fun `cjk letter spacing is zero on every style`() {
        allStyles().forEach { style ->
            assertEquals(0.sp, style.letterSpacing)
        }
    }

    @Test
    fun `small sizes gain one or two sp of line height without changing size`() {
        assertEquals(base.labelSmall.lineHeight.value + 2f, typography.labelSmall.lineHeight.value)
        assertEquals(base.labelMedium.lineHeight.value + 2f, typography.labelMedium.lineHeight.value)
        assertEquals(base.bodySmall.lineHeight.value + 2f, typography.bodySmall.lineHeight.value)
        assertEquals(base.labelLarge.lineHeight.value + 1f, typography.labelLarge.lineHeight.value)
        assertEquals(base.titleSmall.lineHeight.value + 1f, typography.titleSmall.lineHeight.value)
        assertEquals(base.displayLarge.lineHeight, typography.displayLarge.lineHeight)
        assertEquals(base.displayLarge.fontSize, typography.displayLargeEmphasized.fontSize)
        assertEquals(base.bodyLarge.fontSize, typography.bodyLargeEmphasized.fontSize)
    }

    @Test
    fun `numeric styles use tabular figures`() {
        val numeric = listOf(
            typography.labelLarge,
            typography.labelMedium,
            typography.labelSmall,
            typography.titleSmall,
            typography.titleMedium,
            typography.bodySmall,
            typography.labelLargeEmphasized,
            typography.labelMediumEmphasized,
            typography.labelSmallEmphasized,
            typography.titleSmallEmphasized,
            typography.titleMediumEmphasized,
            typography.bodySmallEmphasized,
        )
        numeric.forEach { style ->
            assertEquals("tnum", style.fontFeatureSettings)
        }
    }

    @Test
    fun `fixed colors keep high contrast on white and black frames`() {
        assertEquals(0x8C / 255f, BilumeFixedColors.PlayerScrim.alpha, 0.001f)
        assertEquals(0x99 / 255f, BilumeFixedColors.DurationBadgeScrim.alpha, 0.001f)
        assertEquals(BilumeFixedColors.PlayerScrim, BilumeFixedColors.PlayerControlContainer)
        assertEquals(BilumeFixedColors.QrBackground, BilumeFixedColors.PlayerChrome)
        assertTrue(BilumeFixedColors.PlayerScrim.red == 0f && BilumeFixedColors.PlayerScrim.green == 0f)
    }

    private fun allStyles() = listOf(
        typography.displayLarge, typography.displayMedium, typography.displaySmall,
        typography.headlineLarge, typography.headlineMedium, typography.headlineSmall,
        typography.titleLarge, typography.titleMedium, typography.titleSmall,
        typography.bodyLarge, typography.bodyMedium, typography.bodySmall,
        typography.labelLarge, typography.labelMedium, typography.labelSmall,
        typography.displayLargeEmphasized, typography.displayMediumEmphasized,
        typography.displaySmallEmphasized, typography.headlineLargeEmphasized,
        typography.headlineMediumEmphasized, typography.headlineSmallEmphasized,
        typography.titleLargeEmphasized, typography.titleMediumEmphasized,
        typography.titleSmallEmphasized, typography.bodyLargeEmphasized,
        typography.bodyMediumEmphasized, typography.bodySmallEmphasized,
        typography.labelLargeEmphasized, typography.labelMediumEmphasized,
        typography.labelSmallEmphasized,
    )
}
