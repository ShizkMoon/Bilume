package app.bilume.core.player

/**
 * 音频焦点控制面，由 :core:player-media3 的 Android 实现提供。
 *
 * 宿主通过 [requestFocusForPlay] 在真正播放前申请焦点；控制器通过回调暂停/恢复/降音量，
 * 用户暂停、播放结束与耳机拔出时控制器负责放弃焦点。
 */
interface PlaybackFocusController {
    /** 申请播放所需焦点；返回 true 表示可以立即开始播放。 */
    fun requestFocusForPlay(): Boolean

    fun onUserPause()

    fun onPlaybackEnded()

    fun onBecomingNoisy()

    fun release()
}

/** 焦点策略的宿主回调。 */
interface PlaybackFocusCallbacks {
    fun pauseForFocusLoss()

    fun resumeForFocusGain()

    fun applyFocusVolumeMultiplier(multiplier: Float)
}
