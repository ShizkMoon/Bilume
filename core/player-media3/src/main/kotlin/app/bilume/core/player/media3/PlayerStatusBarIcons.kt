package app.bilume.core.player.media3

import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsetsController
import java.util.WeakHashMap

/**
 * 多播放页共享同一 Window 时协调状态栏图标颜色，避免离屏页面恢复旧的深浅色配置。
 */
object PlayerStatusBarIcons {
    private class State(
        val owners: MutableSet<Any> = mutableSetOf(),
        var previousLightIcons: Boolean = false,
    )

    private val states = WeakHashMap<Window, State>()

    /**
     * [whiteIcons] 为 true 时把状态栏图标设为浅色（用于深色视频背景）。
     * 最后一个持有者移除后恢复首次接管前的图标颜色。
     */
    fun setWhiteIcons(window: Window, owner: Any, whiteIcons: Boolean) {
        val restore: Boolean? = synchronized(states) {
            val state = states[window]
            if (state == null) {
                if (!whiteIcons) return@synchronized null
                val created = State(previousLightIcons = isLightIcons(window))
                created.owners.add(owner)
                states[window] = created
                applyWhiteIcons(window, whiteIcons = true)
                null
            } else {
                if (whiteIcons) {
                    state.owners.add(owner)
                    null
                } else {
                    state.owners.remove(owner)
                    if (state.owners.isEmpty()) {
                        states.remove(window)
                        state.previousLightIcons
                    } else {
                        null
                    }
                }
            }
        }
        if (restore != null) {
            applyLightIcons(window, lightIcons = restore)
        }
    }

    private fun applyWhiteIcons(window: Window, whiteIcons: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                if (whiteIcons) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
            )
        } else {
            @Suppress("DEPRECATION")
            val decorView = window.decorView
            @Suppress("DEPRECATION")
            val flags = decorView.systemUiVisibility
            @Suppress("DEPRECATION")
            val next = if (whiteIcons) {
                flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            } else {
                flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
            if (next != flags) {
                @Suppress("DEPRECATION")
                decorView.systemUiVisibility = next
            }
        }
    }

    private fun applyLightIcons(window: Window, lightIcons: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                if (lightIcons) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
            )
        } else {
            applyWhiteIcons(window, whiteIcons = !lightIcons)
        }
    }

    private fun isLightIcons(window: Window): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appearance = window.insetsController?.systemBarsAppearance ?: 0
            return appearance and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS != 0
        }
        @Suppress("DEPRECATION")
        return window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR != 0
    }
}
