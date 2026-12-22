package app.bilume.feature.video

/** 播放器键盘快捷键的抽象键码，不依赖 Compose 或 Android Key，便于 JVM 单测。 */
enum class PlaybackKeyCode {
    Space,
    K,
    A,
    D,
    J,
    L,
    Left,
    Right,
    F,
    R,
    Digit0,
    Digit1,
    Digit2,
    Digit3,
    Digit4,
    Digit5,
    Digit6,
    Digit7,
    Digit8,
    Digit9,
}

/** 键盘快捷键对应的播放动作。 */
sealed interface PlaybackKeyAction {
    data object TogglePlayPause : PlaybackKeyAction
    data object SeekBackward5s : PlaybackKeyAction
    data object SeekForward5s : PlaybackKeyAction
    data object SeekBackward10s : PlaybackKeyAction
    data object SeekForward10s : PlaybackKeyAction
    data object ToggleFullscreen : PlaybackKeyAction
    data object Replay : PlaybackKeyAction
    data class SeekPercent(val percent: Int) : PlaybackKeyAction
}

/**
 * 将按键映射为播放动作；未知按键返回 null。
 *
 * 映射：Space/K 播放暂停，A/Left 后退 5 秒，D/Right 前进 5 秒，J 后退 10 秒，L 前进 10 秒，
 * F 全屏，R 重播。数字键 0-9 按 Bilibili 播放器习惯跳转到视频百分比：
 * Digit0 对应 0%，Digit1 对应 10%，……，Digit9 对应 90%。
 *
 * [isRepeat] 为 true 表示系统自动重复按键：进度跳转类动作允许连续触发；
 * 切换类动作（播放暂停、全屏、重播）忽略重复事件并返回 null。
 */
fun playbackKeyAction(code: PlaybackKeyCode, isRepeat: Boolean = false): PlaybackKeyAction? {
    val action = when (code) {
        PlaybackKeyCode.Space, PlaybackKeyCode.K -> PlaybackKeyAction.TogglePlayPause
        PlaybackKeyCode.A, PlaybackKeyCode.Left -> PlaybackKeyAction.SeekBackward5s
        PlaybackKeyCode.D, PlaybackKeyCode.Right -> PlaybackKeyAction.SeekForward5s
        PlaybackKeyCode.J -> PlaybackKeyAction.SeekBackward10s
        PlaybackKeyCode.L -> PlaybackKeyAction.SeekForward10s
        PlaybackKeyCode.F -> PlaybackKeyAction.ToggleFullscreen
        PlaybackKeyCode.R -> PlaybackKeyAction.Replay
        PlaybackKeyCode.Digit0 -> PlaybackKeyAction.SeekPercent(0)
        PlaybackKeyCode.Digit1 -> PlaybackKeyAction.SeekPercent(10)
        PlaybackKeyCode.Digit2 -> PlaybackKeyAction.SeekPercent(20)
        PlaybackKeyCode.Digit3 -> PlaybackKeyAction.SeekPercent(30)
        PlaybackKeyCode.Digit4 -> PlaybackKeyAction.SeekPercent(40)
        PlaybackKeyCode.Digit5 -> PlaybackKeyAction.SeekPercent(50)
        PlaybackKeyCode.Digit6 -> PlaybackKeyAction.SeekPercent(60)
        PlaybackKeyCode.Digit7 -> PlaybackKeyAction.SeekPercent(70)
        PlaybackKeyCode.Digit8 -> PlaybackKeyAction.SeekPercent(80)
        PlaybackKeyCode.Digit9 -> PlaybackKeyAction.SeekPercent(90)
    }
    if (isRepeat && action.isToggleAction()) return null
    return action
}

private fun PlaybackKeyAction.isToggleAction(): Boolean = when (this) {
    PlaybackKeyAction.TogglePlayPause,
    PlaybackKeyAction.ToggleFullscreen,
    PlaybackKeyAction.Replay,
    -> true
    else -> false
}
