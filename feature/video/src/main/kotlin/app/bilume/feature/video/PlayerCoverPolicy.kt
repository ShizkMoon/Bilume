package app.bilume.feature.video

import app.bilume.core.player.PlayerState

/**
 * 首帧是否已可用：视频尺寸已上报的 Ready 或已播放结束；纯音频/尺寸未知保持封面兜底。
 */
internal fun playerFirstFrameAvailable(state: PlayerState): Boolean = when (state) {
    is PlayerState.Ready -> state.videoWidth > 0 && state.videoHeight > 0
    is PlayerState.Ended -> true
    else -> false
}

/**
 * 播放器封面占位是否显示：首帧前显示；首帧出现后淡出且同一条目内不再出现；
 * PiP 中不显示 Compose 覆盖层；失败/释放时隐藏并露出深色底。
 */
internal fun shouldShowPlayerCover(
    state: PlayerState,
    firstFrameSeen: Boolean,
    inPip: Boolean,
): Boolean {
    if (inPip || firstFrameSeen) return false
    return when (state) {
        PlayerState.Idle, PlayerState.Preparing -> true
        is PlayerState.Ready -> state.videoWidth <= 0 || state.videoHeight <= 0
        is PlayerState.Ended, is PlayerState.Error, PlayerState.Released -> false
    }
}
