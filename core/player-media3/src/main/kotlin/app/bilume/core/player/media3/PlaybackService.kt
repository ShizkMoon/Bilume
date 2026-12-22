@file:Suppress("UnstableApiUsage")

package app.bilume.core.player.media3

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.bilume.core.network.CdnClient
import app.bilume.core.playermedia3.R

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
 * 最小后台播放服务（docs/player-engine.md §2、§8.6）。
 *
 * - 持有独立的 ExoPlayer、MediaSession 与磁盘缓存；
 * - 使用 Media3 默认媒体通知，渠道为 [PlaybackNotifications.CHANNEL_ID]；
 * - 任务被移除且未在播放时停止自身与前台通知；
 * - UI 进程后续通过 MediaController 连接，不直接持有本服务的 Player。
 */
class PlaybackService : MediaSessionService() {
    private var runtime: Media3PlaybackRuntime? = null
    private var mediaSession: MediaSession? = null
    private var cdnClient: CdnClient? = null

    override fun onCreate() {
        super.onCreate()
        PlaybackNotifications.ensureChannel(this)
        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(PlaybackNotifications.CHANNEL_ID)
            .setChannelName(R.string.playback_notification_channel_name)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_playback_notification)
        setMediaNotificationProvider(notificationProvider)

        val client = CdnClient()
        cdnClient = client
        val createdRuntime = Media3PlayerFactory.create(
            context = applicationContext,
            config = Media3PlayerConfig(),
            cdnClient = client,
        )
        runtime = createdRuntime
        mediaSession = MediaSession.Builder(this, createdRuntime.player)
            .setId(SESSION_ID)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.playbackState == Player.STATE_ENDED) {
            pauseAllPlayersAndStopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        try {
            mediaSession?.release()
        } catch (exception: Exception) {
            Log.w(
                MEDIA3_LOG_TAG,
                "MediaSession release failed: ${exception.javaClass.simpleName}",
            )
        } finally {
            mediaSession = null
            try {
                runtime?.close()
            } catch (exception: Exception) {
                Log.w(
                    MEDIA3_LOG_TAG,
                    "Media3 service runtime release failed: ${exception.javaClass.simpleName}",
                )
            } finally {
                runtime = null
                try {
                    cdnClient?.close()
                } catch (exception: Exception) {
                    Log.w(
                        MEDIA3_LOG_TAG,
                        "Media3 service CdnClient close failed: ${exception.javaClass.simpleName}",
                    )
                } finally {
                    cdnClient = null
                }
            }
        }
        super.onDestroy()
    }

    companion object {
        const val SESSION_ID: String = "bilume_playback"

        fun createIntent(context: Context): Intent = Intent(context, PlaybackService::class.java)
    }
}
