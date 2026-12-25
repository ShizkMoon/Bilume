
package app.bilume.core.designsystem

import androidx.compose.ui.input.key.Key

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

/** 将 Compose 按键解析为播放动作；焦点在控件内时让 Space 和方向键交给控件自身。 */
fun playbackShortcutAction(
    key: Key,
    isRepeat: Boolean = false,
    focusInsideControls: Boolean = false,
): PlaybackKeyAction? {
    val contextual = key == Key.Spacebar ||
        key == Key.DirectionLeft ||
        key == Key.DirectionRight ||
        key == Key.DirectionUp ||
        key == Key.DirectionDown
    if (focusInsideControls && contextual) return null
    val code = key.toBilumePlaybackKeyCode() ?: return null
    return playbackKeyAction(code, isRepeat = isRepeat)
}

/** 相对快进快退的目标位置，限制在 [0, durationMs]。 */
fun playbackSeekRelativeTarget(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
    if (durationMs <= 0L) return positionMs.coerceAtLeast(0L)
    return (positionMs.coerceAtLeast(0L) + deltaMs).coerceIn(0L, durationMs)
}

/** 按百分比跳转的目标位置，限制在 [0, durationMs]。 */
fun playbackSeekPercentTarget(percent: Int, durationMs: Long): Long {
    if (durationMs <= 0L) return 0L
    return (durationMs * percent.coerceIn(0, 100) / 100L).coerceIn(0L, durationMs)
}

/** 将 Compose 按键映射为播放器抽象键码；未定义的按键返回 null。 */
fun Key.toBilumePlaybackKeyCode(): PlaybackKeyCode? = when (this) {
    Key.Spacebar -> PlaybackKeyCode.Space
    Key.K -> PlaybackKeyCode.K
    Key.A -> PlaybackKeyCode.A
    Key.D -> PlaybackKeyCode.D
    Key.J -> PlaybackKeyCode.J
    Key.L -> PlaybackKeyCode.L
    Key.DirectionLeft -> PlaybackKeyCode.Left
    Key.DirectionRight -> PlaybackKeyCode.Right
    Key.F -> PlaybackKeyCode.F
    Key.R -> PlaybackKeyCode.R
    Key.Zero -> PlaybackKeyCode.Digit0
    Key.One -> PlaybackKeyCode.Digit1
    Key.Two -> PlaybackKeyCode.Digit2
    Key.Three -> PlaybackKeyCode.Digit3
    Key.Four -> PlaybackKeyCode.Digit4
    Key.Five -> PlaybackKeyCode.Digit5
    Key.Six -> PlaybackKeyCode.Digit6
    Key.Seven -> PlaybackKeyCode.Digit7
    Key.Eight -> PlaybackKeyCode.Digit8
    Key.Nine -> PlaybackKeyCode.Digit9
    else -> null
}
