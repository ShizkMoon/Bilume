@file:Suppress("UnstableApiUsage")

package app.bilume.core.offline

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import app.bilume.core.network.CdnClient
import app.bilume.core.player.media3.Media3CdnClientProvider
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * 真实 Media3 后端：入队走官方 [BilumeDownloadService]（前台服务 + 通知），
 * 暂停/继续/删除/网络要求直接操作同一进程内共享的 [DownloadManager]。
 */
class Media3DownloadBackend(
    context: Context,
    private val clientProvider: () -> CdnClient? = { Media3CdnClientProvider.currentOrNull() },
) : DownloadBackend {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val eventsFlow = downloadBackendEventFlow()
    override val events: Flow<Unit> = eventsFlow

    @Volatile
    private var runtime: OfflineRuntime? = null
    private var listenerAttached = false

    private val listener = object : DownloadManager.Listener {
        override fun onDownloadChanged(
            downloadManager: DownloadManager,
            download: Download,
            finalException: Exception?,
        ) {
            eventsFlow.tryEmit(Unit)
        }

        override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
            eventsFlow.tryEmit(Unit)
        }

        override fun onIdle(downloadManager: DownloadManager) {
            eventsFlow.tryEmit(Unit)
        }

        override fun onWaitingForRequirementsChanged(
            downloadManager: DownloadManager,
            waitingForRequirements: Boolean,
        ) {
            eventsFlow.tryEmit(Unit)
        }
    }

    override suspend fun initialize() {
        val rt = ensureRuntime()
        onMain(rt) { runtime ->
            if (!listenerAttached) {
                runtime.downloadManager.addListener(listener)
                listenerAttached = true
            }
            runtime.downloadManager.resumeDownloads()
        }
    }

    override suspend fun snapshot(): BackendSnapshot = onMain(ensureRuntime()) { runtime ->
        val manager = runtime.downloadManager
        val downloads = ArrayList<BackendDownload>()
        manager.downloadIndex.getDownloads(*ALL_STATES).use { cursor ->
            while (cursor.moveToNext()) {
                val download = cursor.download
                downloads += BackendDownload(
                    id = download.request.id,
                    state = download.state,
                    stopReason = download.stopReason,
                    failureReason = download.failureReason,
                    downloadedBytes = download.bytesDownloaded,
                    contentLength = download.contentLength,
                    percent = download.percentDownloaded,
                    updateTimeMs = download.updateTimeMs,
                )
            }
        }
        BackendSnapshot(
            downloads = downloads,
            waitingForRequirements = manager.isWaitingForRequirements,
        )
    }

    override suspend fun add(request: DownloadTransferRequest) {
        val downloadRequest = DownloadRequest.Builder(request.id, Uri.parse(request.uri))
            .setMimeType(request.mimeType)
            .build()
        try {
            DownloadService.sendAddDownload(
                appContext,
                BilumeDownloadService::class.java,
                downloadRequest,
                true,
            )
        } catch (exception: RuntimeException) {
            Log.w(TAG, "前台下载服务启动失败，改用进程内下载器: ${exception.javaClass.simpleName}")
            onMain(ensureRuntime()) { runtime ->
                runtime.downloadManager.addDownload(downloadRequest)
                runtime.downloadManager.resumeDownloads()
            }
        }
    }

    override suspend fun remove(id: String) {
        onMain(ensureRuntime()) { runtime -> runtime.downloadManager.removeDownload(id) }
    }

    override suspend fun setStopReason(id: String, reason: Int) {
        onMain(ensureRuntime()) { runtime ->
            runtime.downloadManager.setStopReason(id, reason)
            if (reason == Download.STOP_REASON_NONE) {
                runtime.downloadManager.resumeDownloads()
            }
        }
    }

    override suspend fun resumeAll() {
        onMain(ensureRuntime()) { runtime -> runtime.downloadManager.resumeDownloads() }
    }

    override suspend fun setWifiOnly(wifiOnly: Boolean) {
        val requirements = Requirements(
            if (wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK,
        )
        onMain(ensureRuntime()) { runtime ->
            runtime.downloadManager.setRequirements(requirements)
        }
    }

    private fun ensureRuntime(): OfflineRuntime = runtime ?: synchronized(this) {
        runtime ?: OfflineRuntime.get(appContext, clientProvider()).also { runtime = it }
    }

    private suspend fun <T> onMain(
        rt: OfflineRuntime,
        block: (OfflineRuntime) -> T,
    ): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block(rt)
        return suspendCancellableCoroutine { continuation ->
            val posted = mainHandler.post {
                try {
                    continuation.resume(block(rt))
                } catch (throwable: Throwable) {
                    continuation.resumeWithException(throwable)
                }
            }
            if (!posted) {
                continuation.resumeWithException(IllegalStateException("主线程不可用"))
            }
        }
    }

    private companion object {
        const val TAG = "BilumeOfflineBackend"

        val ALL_STATES: IntArray = intArrayOf(
            Download.STATE_QUEUED,
            Download.STATE_STOPPED,
            Download.STATE_DOWNLOADING,
            Download.STATE_COMPLETED,
            Download.STATE_FAILED,
            Download.STATE_REMOVING,
            Download.STATE_RESTARTING,
        )
    }
}

/**
 * 下载后端事件流：保留最近一次事件，晚于事件到达的订阅者仍会收到通知。
 * 轮询器依赖首事件进入下载中状态，不能用 replay=0 的共享流丢事件。
 */
internal fun downloadBackendEventFlow(): MutableSharedFlow<Unit> = MutableSharedFlow(
    replay = 1,
    extraBufferCapacity = 32,
    onBufferOverflow = BufferOverflow.DROP_OLDEST,
)
