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

/**
 * Material 3 Expressive typography: the 15 baseline styles plus the 15 Emphasized styles
 * available in Material3 1.5.0. Uses the platform Roboto stack through the Material defaults;
 * no font files are bundled.
 */
val BilumeTypography: Typography = Typography()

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
