package app.bilume.core.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.media3.exoplayer.offline.Download

/** 离线下载前台通知：渠道与既有播放通知分离，文案全中文。 */
object DownloadNotifications {
    const val CHANNEL_ID = "bilume_download"

    /** 点击通知时直达离线下载页的 Intent extra，与导航深链互不冲突。 */
    const val EXTRA_OPEN_DOWNLOADS = "app.bilume.extra.OPEN_DOWNLOADS"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.download_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.download_notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun build(context: Context, downloads: List<Download>, notMetRequirements: Int): Notification {
        ensureChannel(context)
        val downloading = downloads.filter { it.state == Download.STATE_DOWNLOADING }
        val allStopped = downloads.isNotEmpty() && downloads.all { download ->
            download.state == Download.STATE_STOPPED
        }
        val totalBytes = downloading.sumOf { download -> download.contentLength.coerceAtLeast(0L) }
        val downloadedBytes = downloading.sumOf { download -> download.bytesDownloaded.coerceAtLeast(0L) }
        val percent = when {
            totalBytes > 0L -> ((downloadedBytes * 100L) / totalBytes).coerceIn(0L, 100L).toInt()
            downloading.isEmpty() -> 0
            else -> downloading.map { download ->
                download.percentDownloaded.takeIf { it >= 0f } ?: 0f
            }.average().toInt().coerceIn(0, 100)
        }
        val text = when {
            notMetRequirements != 0 && downloading.isEmpty() ->
                context.getString(R.string.download_notification_waiting)
            downloading.isNotEmpty() ->
                context.getString(R.string.download_notification_downloading, percent)
            allStopped -> context.getString(R.string.download_notification_paused)
            else -> context.getString(R.string.download_notification_queued)
        }
        val launchIntent = (context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName))
            .putExtra(EXTRA_OPEN_DOWNLOADS, true)
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_notification)
            .setContentTitle(context.getString(R.string.download_notification_title))
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (downloading.isEmpty()) {
            builder.setProgress(0, 0, false)
        } else {
            builder.setProgress(100, percent, totalBytes <= 0L)
        }
        return builder.build()
    }
}
