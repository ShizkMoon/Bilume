@file:Suppress("UnstableApiUsage")

package app.bilume.core.offline

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.source.MediaSource
import app.bilume.core.player.PlayableMedia
import java.io.File

/**
 * 从离线缓存构建可播放的 [MediaSource]。
 *
 * - DASH：读取下载时落盘的本地 MPD，分片从离线缓存按 URL 键命中；
 * - 渐进流：原始 URL 的完整内容已在离线缓存中。
 *
 * 全程不请求在线 playurl；只有缓存缺失才会回退到网络取流。
 */
object OfflineMediaSources {
    fun create(context: Context, media: PlayableMedia.Offline): MediaSource? {
        return try {
            val uri = Uri.parse(media.uri)
            if (uri.scheme == "file") {
                val path = uri.path ?: return null
                if (!File(path).exists()) return null
            }
            val runtime = OfflineRuntime.get(context.applicationContext)
            val request = DownloadRequest.Builder(media.downloadId, uri)
                .setMimeType(media.mimeType)
                .build()
            DownloadHelper.createMediaSource(request, runtime.cacheDataSourceFactory)
        } catch (exception: Exception) {
            Log.w(TAG, "离线播放源不可用: ${exception.javaClass.simpleName}")
            null
        }
    }

    /** 供单元测试验证离线清单/缓存是否可直接构建播放源。 */
    fun createForDownload(
        context: Context,
        downloadId: String,
        uri: String,
        mimeType: String,
    ): MediaSource? = create(context, PlayableMedia.Offline(downloadId, uri, mimeType))

    private const val TAG = "BilumeOfflineMedia"
}
