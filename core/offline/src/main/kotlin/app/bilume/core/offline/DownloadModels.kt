package app.bilume.core.offline

import app.bilume.core.common.AppResult
import java.util.Locale

/** 离线下载条目对 UI 暴露的状态。 */
enum class DownloadStatus {
    Queued,
    Downloading,
    Paused,
    Completed,
    Failed,
}

data class DownloadRecord(
    val id: String,
    val bvid: String,
    val cid: Long,
    val qn: Int,
    val title: String,
    val coverUrl: String,
    val upName: String,
    val page: Int,
    val pageTitle: String,
    val durationMs: Long,
    val estimatedBytes: Long,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val status: DownloadStatus,
    val errorMessage: String?,
    val speedBytesPerSec: Long,
    val requestUri: String,
    val mimeType: String,
    val manifestPath: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long,
) {
    val percent: Int
        get() {
            val total = if (totalBytes > 0L) totalBytes else estimatedBytes
            if (total <= 0L) {
                return if (status == DownloadStatus.Completed) 100 else 0
            }
            return ((downloadedBytes.coerceAtLeast(0L) * 100L) / total)
                .coerceIn(0L, 100L)
                .toInt()
        }

    val displayTitle: String
        get() {
            val videoTitle = title.trim()
            val partTitle = pageTitle.trim()
            if (partTitle.isEmpty() || partTitle == videoTitle) return videoTitle
            val labeledPart = when {
                page <= 0 -> partTitle
                partTitle == "P$page" || partTitle.startsWith("P$page ") -> partTitle
                else -> "P$page $partTitle"
            }
            return "$videoTitle · $labeledPart"
        }
}

data class DownloadUiState(
    val records: List<DownloadRecord> = emptyList(),
    val waitingForRequirements: Boolean = false,
    val loading: Boolean = false,
    /** 初始化/加载下载列表失败时的可显示错误；下次操作重试成功后清空。 */
    val loadError: String? = null,
) {
    val activeCount: Int
        get() = records.count {
            it.status == DownloadStatus.Queued ||
                it.status == DownloadStatus.Downloading ||
                it.status == DownloadStatus.Paused
        }
}

/** 发起一次离线下载所需的视频与分P信息。 */
data class OfflineDownloadRequest(
    val bvid: String,
    val cid: Long,
    val qn: Int,
    val title: String,
    val coverUrl: String,
    val upName: String,
    val page: Int,
    val pageTitle: String,
    val durationMs: Long,
)

/** 入队结果；失败原因直接给出可显示的中文说明。 */
sealed interface EnqueueOutcome {
    data object Enqueued : EnqueueOutcome

    data class AlreadyExists(val id: String) : EnqueueOutcome

    data class InsufficientStorage(val message: String) : EnqueueOutcome

    data class Failed(val message: String) : EnqueueOutcome
}

/** 用户可读的中文展示文案与字节格式。 */
object DownloadText {
    fun statusLabel(status: DownloadStatus): String = when (status) {
        DownloadStatus.Queued -> "等待下载"
        DownloadStatus.Downloading -> "下载中"
        DownloadStatus.Paused -> "已暂停"
        DownloadStatus.Completed -> "已完成"
        DownloadStatus.Failed -> "下载失败"
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unitIndex = 0
        while (value >= 1024.0 && unitIndex < units.lastIndex) {
            value /= 1024.0
            unitIndex++
        }
        return if (unitIndex == 0) {
            "${bytes} B"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[unitIndex])
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 B/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun qualityLabel(qn: Int): String = when (qn) {
        0 -> "画质自动"
        16 -> "360P"
        32 -> "480P"
        64 -> "720P"
        80 -> "1080P"
        112 -> "1080P+"
        120 -> "4K"
        else -> "$qn"
    }

    fun failureReason(failureReason: Int): String = when (failureReason) {
        0 -> ""
        1 -> "下载失败，请检查网络后重试"
        2 -> "存储空间不足，请清理空间后重试"
        3 -> "资源已失效，请返回视频页重新下载"
        4 -> "文件写入失败，请检查存储空间后重试"
        5 -> "下载来源不可用，请稍后重试"
        6 -> "下载服务被中断，请重试"
        else -> "下载失败，请检查网络后重试"
    }
}

/** 下载状态与进度上报源（真实实现为 Media3 DownloadService/DownloadManager，测试可注入假实现）。 */
interface DownloadBackend {
    val events: kotlinx.coroutines.flow.Flow<Unit>

    suspend fun initialize()

    suspend fun snapshot(): BackendSnapshot

    suspend fun add(request: DownloadTransferRequest)

    suspend fun remove(id: String)

    suspend fun setStopReason(id: String, reason: Int)

    suspend fun resumeAll()

    suspend fun setWifiOnly(wifiOnly: Boolean)
}

data class DownloadTransferRequest(
    val id: String,
    val uri: String,
    val mimeType: String,
)

data class BackendDownload(
    val id: String,
    val state: Int,
    val stopReason: Int,
    val failureReason: Int,
    val downloadedBytes: Long,
    val contentLength: Long,
    val percent: Float,
    val updateTimeMs: Long,
)

data class BackendSnapshot(
    val downloads: List<BackendDownload>,
    val waitingForRequirements: Boolean,
)

/** 离线下载中心对外契约；视频页、离线页与设置页共用同一实例。 */
interface OfflineDownloads {
    val state: kotlinx.coroutines.flow.StateFlow<DownloadUiState>

    suspend fun enqueue(request: OfflineDownloadRequest): EnqueueOutcome

    suspend fun pause(id: String): AppResult<Unit>

    suspend fun resume(id: String): AppResult<Unit>

    suspend fun retry(id: String): AppResult<Unit>

    suspend fun remove(id: String): AppResult<Unit>

    suspend fun refresh()

    /** 离线缓存与本地清单实际占用的字节数。 */
    suspend fun usageBytes(): Long

    /** 设备当前可用于离线下载的字节数。 */
    suspend fun availableBytes(): Long

    /** 找到可离线播放的已完成条目；优先匹配请求清晰度。 */
    suspend fun findCompleted(bvid: String, cid: Long, qn: Int): OfflinePlaybackEntry?
}

data class OfflinePlaybackEntry(
    val id: String,
    val uri: String,
    val mimeType: String,
    val durationMs: Long,
    val manifestPath: String?,
)
