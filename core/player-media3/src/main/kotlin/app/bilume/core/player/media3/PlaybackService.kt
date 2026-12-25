@file:Suppress("UnstableApiUsage")

package app.bilume.core.player.media3

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.bilume.core.playermedia3.R
import app.bilume.core.player.PlaybackFocusController
import app.bilume.core.player.PlaybackTaskRemovalPolicy
import java.io.File

/**
 * 后台播放通知渠道（docs/player-engine.md §8.6）。
 */
object PlaybackNotifications {
    const val CHANNEL_ID: String = "bilume_playback"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.playback_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.playback_notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }
}

/**
 * 后台播放服务：进程中唯一的播放会话。
 *
 * - 只创建一个 [Media3PlayerEngine] 与一个 ExoPlayer，并由 [MediaSession] 对外暴露通知/锁屏/蓝牙控制；
 * - UI 通过 [PlaybackSessionPlayerEngine] 绑定到本服务的 [PlaybackSessionHost]，不另建 ExoPlayer；
 * - 音频焦点由 [PlaybackAudioFocusController] 交错处理（LOSS 暂停、TRANSIENT 暂停后恢复、CAN_DUCK 降音量），
 *   ExoPlayer 自身的焦点与 becoming-noisy 处理关闭，避免双份策略冲突；
 * - 使用 Media3 官方 MediaStyle 通知（渠道 [PlaybackNotifications.CHANNEL_ID]、图标 ic_playback_notification）；
 * - 播放时由 ExoPlayer 持有网络唤醒锁（[C.WAKE_MODE_NETWORK]），暂停后自动释放；
 * - 划掉任务时正在播放则保留后台播放，暂停/结束/出错则停止服务并移除通知；显式离开播放页会停止会话。
 */
class PlaybackService : MediaSessionService() {
    private var engine: Media3PlayerEngine? = null
    private var host: Media3PlaybackSessionHost? = null
    private var focusController: PlaybackFocusController? = null
    private var mediaSession: MediaSession? = null
    private var noisyReceiverRegistered = false
    private var stopRequested = false
    private val localBinder = LocalBinder()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                focusController?.onBecomingNoisy()
            }
        }
    }

    inner class LocalBinder : Binder() {
        internal fun sessionHost(): PlaybackSessionHost? = host

        fun service(): PlaybackService = this@PlaybackService
    }

    override fun onCreate() {
        super.onCreate()
        PlaybackNotifications.ensureChannel(this)
        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(PlaybackNotifications.CHANNEL_ID)
            .setChannelName(R.string.playback_notification_channel_name)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_playback_notification)
        setMediaNotificationProvider(notificationProvider)

        val sharedClient = Media3CdnClientProvider.currentOrNull()
        if (sharedClient == null) {
            Log.w(MEDIA3_LOG_TAG, "PlaybackService requires the app shared CdnClient")
            stopSelf()
            return
        }
        val baseConfig = Media3PlayerConfig()
        val sessionConfig = baseConfig.copy(
            audio = baseConfig.audio.copy(
                handleAudioFocus = false,
                handleAudioBecomingNoisy = false,
            ),
        )
        val createdEngine = Media3PlayerEngineFactory.create(
            context = applicationContext,
            config = sessionConfig,
            cdnClient = sharedClient,
            cacheDirectory = File(applicationContext.cacheDir, Media3PlayerConfig.DEFAULT_DIRECTORY_NAME),
        )
        val player = createdEngine.media3PlayerForSurface
        if (player == null) {
            createdEngine.release()
            stopSelf()
            return
        }
        if (player is ExoPlayer) {
            player.setWakeMode(C.WAKE_MODE_NETWORK)
        }
        engine = createdEngine
        val createdHost = Media3PlaybackSessionHost(
            engine = createdEngine,
            media3Player = player,
            onStopped = { handleSessionStopped() },
            onIdle = { host?.let { PlaybackSessionBroker.onPlaybackIdle(it) } },
            onMetadataChanged = { triggerNotificationUpdate() },
        )
        val focus = PlaybackAudioFocusController(this, createdHost)
        createdHost.attachFocusController(focus)
        focusController = focus
        host = createdHost

        val sessionBuilder = MediaSession.Builder(this, createdHost.sessionPlayer)
            .setId(SESSION_ID)
        createSessionActivityPendingIntent()?.let(sessionBuilder::setSessionActivity)
        val createdSession = sessionBuilder.build()
        mediaSession = createdSession
        addSession(createdSession)
        registerNoisyReceiver()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onBind(intent: Intent): IBinder? {
        if (intent.action == ACTION_BIND_SESSION) {
            if (stopRequested && host != null) {
                stopRequested = false
                try {
                    startService(createIntent(this))
                } catch (exception: Exception) {
                    Log.w(
                        MEDIA3_LOG_TAG,
                        "PlaybackService restart failed: ${exception.javaClass.simpleName}",
                    )
                }
            }
            return localBinder
        }
        return super.onBind(intent)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val currentHost = host
        if (currentHost == null) {
            pauseAllPlayersAndStopSelf()
            return
        }
        if (PlaybackTaskRemovalPolicy.shouldStopOnTaskRemoved(currentHost.snapshot.value)) {
            currentHost.onTaskRemoved()
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        unregisterNoisyReceiver()
        val session = mediaSession
        mediaSession = null
        try {
            session?.release()
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "MediaSession release failed: ${exception.javaClass.simpleName}",
            )
        }
        val currentHost = host
        host = null
        focusController = null
        try {
            currentHost?.release()
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Playback session host release failed: ${exception.javaClass.simpleName}",
            )
        }
        try {
            engine?.release()
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Media3 service engine release failed: ${exception.javaClass.simpleName}",
            )
        }
        engine = null
        PlaybackSessionBroker.onServiceDestroyed(currentHost)
        super.onDestroy()
    }

    private fun handleSessionStopped() {
        stopRequested = true
        val currentHost = host
        if (currentHost != null) {
            PlaybackSessionBroker.onSessionStopped(currentHost)
        }
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "stopForeground failed: ${exception.javaClass.simpleName}",
            )
        }
        stopSelf()
    }

    private fun createSessionActivityPendingIntent(): PendingIntent? {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        launchIntent.flags = launchIntent.flags or Intent.FLAG_ACTIVITY_SINGLE_TOP
        return try {
            PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Session activity PendingIntent unavailable: ${exception.javaClass.simpleName}",
            )
            null
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(noisyReceiver, filter)
            }
            noisyReceiverRegistered = true
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Audio becoming noisy receiver unavailable: ${exception.javaClass.simpleName}",
            )
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        noisyReceiverRegistered = false
        try {
            unregisterReceiver(noisyReceiver)
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Audio becoming noisy receiver unregister failed: ${exception.javaClass.simpleName}",
            )
        }
    }

    companion object {
        const val SESSION_ID: String = "bilume_playback"
        const val ACTION_BIND_SESSION: String = "app.bilume.player.action.BIND_SESSION"

        fun createIntent(context: Context): Intent = Intent(context, PlaybackService::class.java)

        fun createBindIntent(context: Context): Intent =
            Intent(context, PlaybackService::class.java).setAction(ACTION_BIND_SESSION)
    }
}
