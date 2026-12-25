package app.bilume.core.player

import kotlinx.coroutines.flow.StateFlow

/**
 * 后台播放会话展示给用户与系统的元数据。
 *
 * [contentKey] 标识当前加载的媒体，用于判断页面重连时是否复用会话；标题/副标题/封面
 * 直接进入媒体通知与锁屏。字段由视频详情或番剧播放页组装，服务本身不解析业务模型。
 */
data class PlaybackSessionMetadata(
    val contentKey: String,
    val title: String,
    val subtitle: String = "",
    val artworkUri: String? = null,
)

/**
 * 会话当前可观察状态快照，供重连的播放器代理与页面恢复判断使用。
 */
data class PlaybackSessionSnapshot(
    val hasMedia: Boolean = false,
    val contentKey: String? = null,
    val title: String = "",
    val subtitle: String = "",
    val artworkUri: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val state: PlayerState = PlayerState.Idle,
    val speed: Float = 1f,
    val playWhenReady: Boolean = false,
)

/**
 * 后台媒体会话控制面。
 *
 * 由 :core:player-media3 的会话代理引擎实现，页面通过它同步通知元数据、接管
 * 已存在的会话、并在用户真正离开播放页时终止播放。其他 [PlayerEngine] 实现无需实现本接口。
 */
interface PlaybackSessionControl {
    val sessionSnapshot: StateFlow<PlaybackSessionSnapshot>

    fun updateSessionMetadata(metadata: PlaybackSessionMetadata)

    /** 将当前页面认领为会话所有者，避免旧页面退出时误停新播放。 */
    fun adoptSession()

    /** 仅当当前页面仍是会话所有者时停止播放并清理通知；非所有者调用无效。 */
    fun stopSession()
}

/** 播放会话内容标识，视频与番剧页面共用同一格式以免误复用。 */
object PlaybackContentKeys {
    fun video(bvid: String, cid: Long): String = "video:$bvid:$cid"

    fun anime(subjectId: Long, episodeLabel: String, pageUrl: String): String =
        "anime:$subjectId:$episodeLabel:$pageUrl"
}

/** 重连时对既有会话的处理决定。 */
enum class PlaybackSessionRestoreDecision {
    AdoptExisting,
    LoadFresh,
}

/**
 * 页面重连策略：只有同一内容、仍有媒体且未处于错误/结束/释放态时才复用现有会话。
 */
object PlaybackSessionRestorePolicy {
    fun decide(
        snapshot: PlaybackSessionSnapshot,
        contentKey: String,
    ): PlaybackSessionRestoreDecision {
        if (!snapshot.hasMedia || snapshot.contentKey != contentKey) {
            return PlaybackSessionRestoreDecision.LoadFresh
        }
        return if (isResumable(snapshot.state)) {
            PlaybackSessionRestoreDecision.AdoptExisting
        } else {
            PlaybackSessionRestoreDecision.LoadFresh
        }
    }

    private fun isResumable(state: PlayerState): Boolean = when (state) {
        is PlayerState.Idle, PlayerState.Released, is PlayerState.Error, is PlayerState.Ended -> false
        is PlayerState.Preparing, is PlayerState.Ready -> true
    }
}

/**
 * 任务被划掉时的清理策略：正在播放（含缓冲中的待播）时保留后台播放，否则停止服务并清除通知。
 */
object PlaybackTaskRemovalPolicy {
    fun shouldStopOnTaskRemoved(snapshot: PlaybackSessionSnapshot): Boolean {
        if (!snapshot.hasMedia || !snapshot.playWhenReady) return true
        return when (snapshot.state) {
            is PlayerState.Ready, is PlayerState.Preparing -> false
            is PlayerState.Idle, is PlayerState.Ended, is PlayerState.Error, PlayerState.Released -> true
        }
    }
}

/**
 * Android 13+ 通知运行时权限策略，纯函数便于单测。
 */
object PlaybackNotificationPermissionPolicy {
    const val ANDROID_13_SDK: Int = 33

    fun shouldRequest(
        sdkInt: Int,
        hasPermission: Boolean,
        hasRequestedBefore: Boolean,
    ): Boolean = sdkInt >= ANDROID_13_SDK && !hasPermission && !hasRequestedBefore
}

/** 音频焦点状态机。 */
enum class PlaybackFocusState {
    Idle,
    Requesting,
    Active,
    TransientPaused,
    Ducking,
    Lost,
}

/** 音频焦点事件。 */
enum class PlaybackFocusEvent {
    PlayRequested,
    FocusGranted,
    FocusDenied,
    FocusLost,
    FocusLostTransient,
    FocusLostTransientCanDuck,
    BecomingNoisy,
    UserPause,
    PlaybackEnded,
}

/** 焦点策略产生的副作用。 */
sealed interface PlaybackFocusAction {
    data object RequestFocus : PlaybackFocusAction

    data object AbandonFocus : PlaybackFocusAction

    data object Pause : PlaybackFocusAction

    data object Resume : PlaybackFocusAction

    data class SetVolumeMultiplier(val multiplier: Float) : PlaybackFocusAction
}

/**
 * 音频焦点策略：
 * - 永久丢失（LOSS）暂停并放弃焦点，不自动恢复；
 * - 短暂丢失（LOSS_TRANSIENT）暂停，GAIN 后再恢复；
 * - 允许压低音量（LOSS_TRANSIENT_CAN_DUCK）降低到 0.2 倍，GAIN 后还原；
 * - 用户暂停、结束播放、耳机拔出（becoming noisy）均放弃焦点且不自动恢复。
 */
object PlaybackFocusPolicy {
    const val DUCK_VOLUME_MULTIPLIER: Float = 0.2f

    data class Transition(
        val state: PlaybackFocusState,
        val actions: List<PlaybackFocusAction>,
    )

    fun reduce(state: PlaybackFocusState, event: PlaybackFocusEvent): Transition = when (event) {
        PlaybackFocusEvent.PlayRequested -> when (state) {
            PlaybackFocusState.Active, PlaybackFocusState.Ducking -> Transition(state, emptyList())
            else -> Transition(PlaybackFocusState.Requesting, listOf(PlaybackFocusAction.RequestFocus))
        }

        PlaybackFocusEvent.FocusGranted -> when (state) {
            PlaybackFocusState.Requesting -> Transition(PlaybackFocusState.Active, emptyList())
            PlaybackFocusState.TransientPaused ->
                Transition(PlaybackFocusState.Active, listOf(PlaybackFocusAction.Resume))
            PlaybackFocusState.Ducking -> Transition(
                PlaybackFocusState.Active,
                listOf(PlaybackFocusAction.SetVolumeMultiplier(1f)),
            )
            else -> Transition(state, emptyList())
        }

        PlaybackFocusEvent.FocusDenied -> when (state) {
            PlaybackFocusState.Requesting -> Transition(
                PlaybackFocusState.Idle,
                listOf(PlaybackFocusAction.Pause),
            )
            else -> Transition(state, emptyList())
        }

        PlaybackFocusEvent.FocusLost -> when (state) {
            PlaybackFocusState.Idle, PlaybackFocusState.Lost ->
                Transition(state, emptyList())
            else -> Transition(
                PlaybackFocusState.Lost,
                listOf(
                    PlaybackFocusAction.SetVolumeMultiplier(1f),
                    PlaybackFocusAction.Pause,
                    PlaybackFocusAction.AbandonFocus,
                ),
            )
        }

        PlaybackFocusEvent.FocusLostTransient -> when (state) {
            PlaybackFocusState.Active, PlaybackFocusState.Ducking -> Transition(
                PlaybackFocusState.TransientPaused,
                listOf(
                    PlaybackFocusAction.SetVolumeMultiplier(1f),
                    PlaybackFocusAction.Pause,
                ),
            )
            PlaybackFocusState.Requesting -> Transition(
                PlaybackFocusState.TransientPaused,
                listOf(PlaybackFocusAction.Pause),
            )
            else -> Transition(state, emptyList())
        }

        PlaybackFocusEvent.FocusLostTransientCanDuck -> when (state) {
            PlaybackFocusState.Active -> Transition(
                PlaybackFocusState.Ducking,
                listOf(
                    PlaybackFocusAction.SetVolumeMultiplier(DUCK_VOLUME_MULTIPLIER),
                ),
            )
            PlaybackFocusState.TransientPaused -> Transition(state, emptyList())
            else -> Transition(state, emptyList())
        }

        PlaybackFocusEvent.BecomingNoisy -> when (state) {
            PlaybackFocusState.Idle -> Transition(PlaybackFocusState.Idle, emptyList())
            else -> Transition(
                PlaybackFocusState.Idle,
                listOf(
                    PlaybackFocusAction.SetVolumeMultiplier(1f),
                    PlaybackFocusAction.Pause,
                    PlaybackFocusAction.AbandonFocus,
                ),
            )
        }

        PlaybackFocusEvent.UserPause -> when (state) {
            PlaybackFocusState.Idle -> Transition(PlaybackFocusState.Idle, emptyList())
            else -> Transition(
                PlaybackFocusState.Idle,
                listOf(
                    PlaybackFocusAction.SetVolumeMultiplier(1f),
                    PlaybackFocusAction.Pause,
                    PlaybackFocusAction.AbandonFocus,
                ),
            )
        }

        PlaybackFocusEvent.PlaybackEnded -> when (state) {
            PlaybackFocusState.Idle -> Transition(PlaybackFocusState.Idle, emptyList())
            else -> Transition(
                PlaybackFocusState.Idle,
                listOf(
                    PlaybackFocusAction.SetVolumeMultiplier(1f),
                    PlaybackFocusAction.AbandonFocus,
                ),
            )
        }
    }
}
