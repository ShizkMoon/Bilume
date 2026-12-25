package app.bilume.core.player.media3

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 首次开始后台播放时向宿主界面发出通知权限请求信号。
 *
 * 服务不直接启动权限弹窗；MainActivity 在前台收集该信号并只请求一次 Android 13+
 * POST_NOTIFICATIONS 权限。
 */
object PlaybackNotificationPermissionRequests {
    private val _requests = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)
    val requests: SharedFlow<Unit> = _requests.asSharedFlow()

    fun notifyPlaybackStarted() {
        _requests.tryEmit(Unit)
    }
}
