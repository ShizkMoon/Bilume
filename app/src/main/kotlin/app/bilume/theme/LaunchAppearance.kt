package app.bilume.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import app.bilume.core.designsystem.BilumeColors
import app.bilume.core.designsystem.BilumeContrast

/**
 * 启动外观的轻量持久化镜像。
 *
 * DataStore 读取是异步的，Activity 启动前无法同步获得；这里用 SharedPreferences 镜像
 * 最近一次生效的外观设置，供启动主题、Splash 背景与首帧 Compose 主题同步读取。
 * 仅保存主题相关的小字段，不替代 DataStore 作为设置真相来源。
 */
internal object LaunchAppearance {
    private const val PREFS_NAME = "bilume_appearance"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"
    private const val KEY_CONTRAST = "contrast"

    private const val MODE_SYSTEM = "System"
    private const val MODE_LIGHT = "Light"
    private const val MODE_DARK = "Dark"

    fun readThemeState(context: Context): BilumeAppThemeState {
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val darkTheme = when (preferences.getString(KEY_THEME_MODE, MODE_SYSTEM)) {
            MODE_LIGHT -> false
            MODE_DARK -> true
            else -> null
        }
        val contrast = when (preferences.getString(KEY_CONTRAST, BilumeContrast.Standard.name)) {
            BilumeContrast.Medium.name -> BilumeContrast.Medium
            BilumeContrast.High.name -> BilumeContrast.High
            else -> BilumeContrast.Standard
        }
        return BilumeAppThemeState(
            darkTheme = darkTheme,
            dynamicColor = preferences.getBoolean(KEY_DYNAMIC_COLOR, true),
            contrast = contrast,
        )
    }

    fun writeThemeState(context: Context, state: BilumeAppThemeState) {
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val mode = when (state.darkTheme) {
            null -> MODE_SYSTEM
            false -> MODE_LIGHT
            true -> MODE_DARK
        }
        val contrast = state.contrast.name
        if (
            preferences.getString(KEY_THEME_MODE, MODE_SYSTEM) == mode &&
            preferences.getBoolean(KEY_DYNAMIC_COLOR, true) == state.dynamicColor &&
            preferences.getString(KEY_CONTRAST, BilumeContrast.Standard.name) == contrast
        ) {
            return
        }
        preferences.edit()
            .putString(KEY_THEME_MODE, mode)
            .putBoolean(KEY_DYNAMIC_COLOR, state.dynamicColor)
            .putString(KEY_CONTRAST, contrast)
            .apply()
    }

    fun isDark(context: Context, state: BilumeAppThemeState): Boolean =
        state.darkTheme ?: isSystemNight(context)

    /** 与 BilumeAppTheme 使用的 Material 配色一致，返回首帧背景色。 */
    fun resolveBackgroundColor(context: Context, state: BilumeAppThemeState): Int {
        val dark = isDark(context, state)
        val scheme = if (state.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else if (dark) {
            BilumeColors.darkScheme(state.contrast)
        } else {
            BilumeColors.lightScheme(state.contrast)
        }
        return scheme.background.toArgb()
    }

    private fun isSystemNight(context: Context): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
}
