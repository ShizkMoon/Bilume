package app.bilume.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp

/**
 * Bilume typography: the 15 baseline plus 15 Emphasized Material 3 Expressive styles with
 * Chinese corrections and no bundled font files.
 *
 * Values are derived from the Material 3 1.5.0 type tokens:
 * - Emphasized display/headline/title/label use [FontWeight.SemiBold] (600) and body emphasized
 *   uses [FontWeight.Medium] (500), so CJK glyphs avoid the 700 heavy-edge blur.
 * - All styles set `letterSpacing = 0` for CJK text.
 * - Styles at 14sp or smaller add 1sp to line height; styles at 12sp or smaller add 2sp, so CJK
 *   ascenders and descenders stay clear (`labelSmall` 11/16 becomes 11/18, `bodySmall` 12/16
 *   becomes 12/18, `titleSmall` 14/20 becomes 14/21).
 * - `includeFontPadding = false` with centered line-height trimming aligns line boxes to glyphs.
 * - Numeric styles (label*, titleSmall/titleMedium, bodySmall, baseline and Emphasized) use
 *   tabular figures (`fontFeatureSettings = "tnum"`) so counts, durations, and stats do not jump.
 */
val BilumeTypography: Typography = Typography().correctedForCjk()

/** Shared line-height alignment for every Bilume text style. */
private val CjkLineHeightStyle: LineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

private fun TextStyle.correctedForCjk(
    weight: FontWeight? = null,
    tabular: Boolean = false,
): TextStyle {
    val extraLineHeight = when {
        fontSize.value <= 12f -> 2.sp
        fontSize.value <= 14f -> 1.sp
        else -> 0.sp
    }
    val correctedLineHeight = if (lineHeight.value > 0f) {
        (lineHeight.value + extraLineHeight.value).sp
    } else {
        lineHeight
    }
    return copy(
        fontWeight = weight ?: fontWeight,
        letterSpacing = 0.sp,
        lineHeight = correctedLineHeight,
        fontFeatureSettings = if (tabular) "tnum" else fontFeatureSettings,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = CjkLineHeightStyle,
    )
}

private fun Typography.correctedForCjk(): Typography = copy(
    displayLarge = displayLarge.correctedForCjk(),
    displayMedium = displayMedium.correctedForCjk(),
    displaySmall = displaySmall.correctedForCjk(),
    headlineLarge = headlineLarge.correctedForCjk(),
    headlineMedium = headlineMedium.correctedForCjk(),
    headlineSmall = headlineSmall.correctedForCjk(),
    titleLarge = titleLarge.correctedForCjk(),
    titleMedium = titleMedium.correctedForCjk(tabular = true),
    titleSmall = titleSmall.correctedForCjk(tabular = true),
    bodyLarge = bodyLarge.correctedForCjk(),
    bodyMedium = bodyMedium.correctedForCjk(),
    bodySmall = bodySmall.correctedForCjk(tabular = true),
    labelLarge = labelLarge.correctedForCjk(tabular = true),
    labelMedium = labelMedium.correctedForCjk(tabular = true),
    labelSmall = labelSmall.correctedForCjk(tabular = true),
    displayLargeEmphasized = displayLargeEmphasized.correctedForCjk(FontWeight.SemiBold),
    displayMediumEmphasized = displayMediumEmphasized.correctedForCjk(FontWeight.SemiBold),
    displaySmallEmphasized = displaySmallEmphasized.correctedForCjk(FontWeight.SemiBold),
    headlineLargeEmphasized = headlineLargeEmphasized.correctedForCjk(FontWeight.SemiBold),
    headlineMediumEmphasized = headlineMediumEmphasized.correctedForCjk(FontWeight.SemiBold),
    headlineSmallEmphasized = headlineSmallEmphasized.correctedForCjk(FontWeight.SemiBold),
    titleLargeEmphasized = titleLargeEmphasized.correctedForCjk(FontWeight.SemiBold),
    titleMediumEmphasized = titleMediumEmphasized.correctedForCjk(FontWeight.SemiBold, tabular = true),
    titleSmallEmphasized = titleSmallEmphasized.correctedForCjk(FontWeight.SemiBold, tabular = true),
    bodyLargeEmphasized = bodyLargeEmphasized.correctedForCjk(FontWeight.Medium),
    bodyMediumEmphasized = bodyMediumEmphasized.correctedForCjk(FontWeight.Medium),
    bodySmallEmphasized = bodySmallEmphasized.correctedForCjk(FontWeight.Medium, tabular = true),
    labelLargeEmphasized = labelLargeEmphasized.correctedForCjk(FontWeight.SemiBold, tabular = true),
    labelMediumEmphasized = labelMediumEmphasized.correctedForCjk(FontWeight.SemiBold, tabular = true),
    labelSmallEmphasized = labelSmallEmphasized.correctedForCjk(FontWeight.SemiBold, tabular = true),
)

/**
 * Material 3 default shapes: cards use `large` (16dp) or `largeIncreased` (20dp), sheets and
 * dialogs use `extraLarge` (28dp), and chips/FABs use the default full shape.
 */
val BilumeShapes: Shapes = Shapes()

/**
 * Bilume application theme.
 *
 * Wraps [MaterialExpressiveTheme] with expressive motion, Bilume typography and shapes, and
 * provides [LocalBilumeWidthClass].
 *
 * Color scheme source, in priority order:
 * 1. Dynamic system color when [dynamicColor] is true and the device runs Android 12+ (API 31).
 * 2. The Bilume brand seed `#FB7299` generated light/dark schemes otherwise.
 *
 * @param darkTheme use the dark scheme; defaults to the system setting.
 * @param dynamicColor prefer dynamic system color when available.
 * @param contrast contrast level applied to text and interactive outline pairs.
 * @param motionScheme expressive motion by default; pass [MotionScheme.standard] inside the
 * player or other surfaces that must avoid overshoot.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    contrast: BilumeContrast = BilumeContrast.Standard,
    motionScheme: MotionScheme = MotionScheme.expressive(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme: ColorScheme = remember(context, darkTheme, dynamicColor, contrast) {
        val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val rawScheme = if (useDynamic) {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (darkTheme) BilumeColors.darkScheme(contrast) else BilumeColors.lightScheme(contrast)
        }
        if (useDynamic) BilumeColors.harmonize(rawScheme, contrast) else rawScheme
    }
    val widthClass = rememberBilumeWidthClass()
    val systemReduceMotion = rememberSystemReduceMotion()

    CompositionLocalProvider(
        LocalBilumeWidthClass provides widthClass,
        LocalSystemReduceMotion provides systemReduceMotion,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = motionScheme,
            shapes = BilumeShapes,
            typography = BilumeTypography,
            content = content,
        )
    }
}

/** Convenience accessor for the current [BilumeWidthClass]. */
val currentBilumeWidthClass: BilumeWidthClass
    @Composable get() = LocalBilumeWidthClass.current

/** Convenience accessor for the active [MotionScheme]. */
val currentBilumeMotionScheme: MotionScheme
    @Composable get() = MaterialTheme.motionScheme
