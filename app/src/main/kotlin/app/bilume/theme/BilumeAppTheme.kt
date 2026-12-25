package app.bilume.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.bilume.core.datastore.AppearancePreferences
import app.bilume.core.datastore.ContrastLevel
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.datastore.ThemeMode
import app.bilume.core.designsystem.BilumeContrast
import app.bilume.core.designsystem.BilumeTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Theme overrides supplied by the settings module once it exists.
 *
 * [darkTheme] is `null` by default so the app follows the system light/dark setting.
 * [dynamicColor] uses Material You colors on Android 12+ and the Bilume brand fallback below
 * API 31. Typography always uses the platform system fonts; no font files are bundled.
 */
@Immutable
data class BilumeAppThemeState(
    val darkTheme: Boolean? = null,
    val dynamicColor: Boolean = true,
    val contrast: BilumeContrast = BilumeContrast.Standard,
)

/** Maps persisted appearance settings to the Material 3 Expressive theme inputs. */
internal fun AppearancePreferences.toBilumeAppThemeState(): BilumeAppThemeState = BilumeAppThemeState(
    darkTheme = when (themeMode) {
        ThemeMode.System -> null
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    },
    dynamicColor = dynamicColor,
    contrast = when (contrast) {
        ContrastLevel.Standard -> BilumeContrast.Standard
        ContrastLevel.Medium -> BilumeContrast.Medium
        ContrastLevel.High -> BilumeContrast.High
    },
)

/**
 * Root theme stream that emits only when an appearance field changes.
 *
 * Playback, danmaku, home and other preference edits never reach the app root.
 */
internal fun SettingsRepository.themeStateFlow(): Flow<BilumeAppThemeState> = preferences
    .map { appPreferences -> appPreferences.appearance.toBilumeAppThemeState() }
    .distinctUntilChanged()

/** 保存首帧是否已经过去；提在主题宿主层，跨启动壳层切正式界面时不重建。 */
internal class LaunchFrameLatch {
    var firstFramePassed: Boolean by mutableStateOf(false)
        private set

    fun markFirstFramePassed() {
        firstFramePassed = true
    }
}

/**
 * Applies [BilumeTheme] and keeps the Android window in sync with the resolved color mode.
 *
 * The resolved `darkTheme` is `state.darkTheme ?: isSystemInDarkTheme()`; status and navigation
 * bar icon appearance follows it, and the content is wrapped in a full-size surface painted with
 * `MaterialTheme.colorScheme.background` so the system bar areas never expose the framework
 * window background. The surface does not consume insets, so existing edge-to-edge Scaffold
 * padding keeps working.
 */
@Composable
internal fun BilumeAppTheme(
    state: BilumeAppThemeState = BilumeAppThemeState(),
    launchFrame: LaunchFrameLatch,
    motionScheme: MotionScheme = MotionScheme.expressive(),
    content: @Composable () -> Unit,
) {
    val darkTheme = state.darkTheme ?: isSystemInDarkTheme()
    val view = LocalView.current
    val context = LocalContext.current
    val window = context.findActivity()?.window
    val launchBackground = remember(darkTheme, state.contrast) {
        Color(LaunchAppearance.brandBackgroundColor(darkTheme, state.contrast))
    }
    SideEffect {
        if (window == null) return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !darkTheme
        controller.isAppearanceLightNavigationBars = !darkTheme
    }
    BilumeTheme(
        darkTheme = darkTheme,
        dynamicColor = state.dynamicColor,
        contrast = state.contrast,
        motionScheme = motionScheme,
    ) {
        val themeBackground = MaterialTheme.colorScheme.background
        // 首帧与启动窗口/Splash 保持同一品牌底色，随后再平滑过渡到动态取色方案。
        // launchFrame 由 App 根部持有；启动壳层切到正式界面时不重置淡入。
        LaunchedEffect(launchFrame) {
            withFrameNanos { }
            launchFrame.markFirstFramePassed()
        }
        val surfaceColor by animateColorAsState(
            targetValue = if (launchFrame.firstFramePassed) themeBackground else launchBackground,
            animationSpec = tween(durationMillis = LaunchAppearance.BACKGROUND_TRANSITION_MS),
            label = "launchBackground",
        )
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = surfaceColor,
        ) {
            content()
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
