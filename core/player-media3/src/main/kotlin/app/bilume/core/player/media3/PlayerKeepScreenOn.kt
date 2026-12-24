package app.bilume.core.player.media3

import android.view.View
import java.util.WeakHashMap

/**
 * 让多个播放页共享同一宿主 View 时不会互相清除 keepScreenOn。
 *
 * 只有持有者存在时打开屏幕常亮；某个旧页面离开组合只移除自己的持有，其他仍在播放的页面继续生效。
 */
object PlayerKeepScreenOn {
    private val owners = WeakHashMap<View, MutableSet<Any>>()

    fun update(view: View, owner: Any, enabled: Boolean) {
        val active = synchronized(owners) {
            val set = owners.getOrPut(view) { mutableSetOf() }
            if (enabled) set.add(owner) else set.remove(owner)
            if (set.isEmpty()) {
                owners.remove(view)
                false
            } else {
                true
            }
        }
        if (view.keepScreenOn != active) {
            view.keepScreenOn = active
        }
    }
}
