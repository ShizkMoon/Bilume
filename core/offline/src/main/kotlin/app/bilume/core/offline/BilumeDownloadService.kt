@file:Suppress("UnstableApiUsage")

package app.bilume.core.offline

import android.app.Notification
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler

/**
 * 官方 Media3 前台下载服务：持有 [OfflineRuntime] 的 DownloadManager，
 * 进程被回收后由系统按 START_STICKY 重建并继续队列。
 */
class BilumeDownloadService : DownloadService(
    ONGOING_NOTIFICATION_ID,
    FOREGROUND_UPDATE_INTERVAL_MS,
    DownloadNotifications.CHANNEL_ID,
    R.string.download_notification_channel_name,
    R.string.download_notification_channel_description,
) {
    override fun onCreate() {
        DownloadNotifications.ensureChannel(this)
        super.onCreate()
    }

    override fun getDownloadManager(): DownloadManager =
        OfflineRuntime.get(applicationContext).downloadManager

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int,
    ): Notification = DownloadNotifications.build(this, downloads, notMetRequirements)

    companion object {
        const val ONGOING_NOTIFICATION_ID: Int = 4100
        const val FOREGROUND_UPDATE_INTERVAL_MS: Long = 1000L
    }
}
