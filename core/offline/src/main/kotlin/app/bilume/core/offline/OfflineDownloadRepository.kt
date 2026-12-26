@file:Suppress("UnstableApiUsage")

package app.bilume.core.offline

import android.net.Uri
import androidx.media3.exoplayer.offline.Download
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.playback.DecoderCapabilities
import app.bilume.core.data.playback.DownloadMediaSpec
import app.bilume.core.data.playback.PlaybackMediaFactory
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.network.PlayUrl
import app.bilume.core.player.PlayableMedia
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 离线下载仓库：串起 playurl 解析、清单落盘、Media3 下载后端、元数据持久化与状态映射。
 *
 * - Media3 索引是进度/状态真相，JSON 仅保存展示与离线播放所需的静态元数据；
 * - 所有队列操作串行执行；进程重启后由后端把下载中状态恢复为排队并继续；
 * - 仅 Wi-Fi 设置变化通过后端 [Requirements] 实时生效。
 */
class OfflineDownloadRepository(
    private val backend: DownloadBackend,
    private val recordStore: DownloadRecordStore,
    private val manifestDir: File,
    private val offlineDir: File,
    private val settingsRepository: SettingsRepository?,
    private val playUrlResolver: suspend (bvid: String, cid: Long, qn: Int) -> AppResult<PlayUrl>,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val availableBytes: () -> Long = { offlineDir.usableSpace },
    private val capabilitiesProvider: () -> DecoderCapabilities = { DecoderCapabilities() },
) : OfflineDownloads {

    private val mutableState = MutableStateFlow(DownloadUiState(loading = true))
    override val state: StateFlow<DownloadUiState> = mutableState

    private val mutex = Mutex()
    private val metadata = LinkedHashMap<String, DownloadMetadata>()
    private val samples = HashMap<String, ProgressSample>()
    private val pendingAdds = HashMap<String, PendingAdd>()
    private var nextPendingToken = 0L

    private data class PendingAdd(
        val token: Long,
        val expired: Boolean = false,
    )

    @Volatile
    private var initialized = false
    private val initMutex = Mutex()
    private var collectorsStarted = false

    private data class ProgressSample(
        val bytes: Long,
        val atMs: Long,
        val speedBytesPerSec: Long,
    )

    /** 启动初始化与后台监听；应用启动时不主动调用，首次进入离线页、下载或播放时公开方法自动确保启动。 */
    suspend fun start() {
        ensureStarted()
    }

    private suspend fun ensureStarted(): Boolean {
        if (initialized) return true
        return initMutex.withLock {
            if (initialized) return@withLock true
            val ready = withContext(dispatcher) {
                mutex.withLock {
                    mutableState.value = mutableState.value.copy(loading = true, loadError = null)
                    try {
                        backend.initialize()
                        backend.setWifiOnly(currentPreferences().download.wifiOnly)
                        metadata.clear()
                        metadata.putAll(recordStore.read().associateBy { it.id })
                        if (applyBackendState()) {
                            true
                        } else {
                            mutableState.value = mutableState.value.copy(
                                loading = false,
                                loadError = "加载下载列表失败，请重试",
                            )
                            false
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (exception: Exception) {
                        mutableState.value = mutableState.value.copy(
                            loading = false,
                            loadError = exception.message?.takeIf { it.isNotBlank() }
                                ?: "加载下载列表失败，请重试",
                        )
                        false
                    }
                }
            }
            if (ready) {
                initialized = true
                launchCollectors()
            }
            ready
        }
    }

    private fun initializationMessage(): String =
        mutableState.value.loadError ?: "加载下载列表失败，请重试"

    private fun launchCollectors() {
        if (collectorsStarted) return
        collectorsStarted = true
        // 立即订阅：确保 recovered 首事件在 enqueue 返回前不会因调度延迟而丢失。
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                backend.events.collect { refresh() }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // 监听中断不影响手动刷新与重试。
            }
        }
        scope.launch {
            // 只在存在下载中任务时按进度节拍轮询；空闲时挂起等待状态变化，避免常驻定时唤醒。
            while (isActive) {
                mutableState.first { state ->
                    state.records.any { it.status == DownloadStatus.Downloading }
                }
                delay(PROGRESS_TICK_MS)
                refresh()
            }
        }
        val settings = settingsRepository ?: return
        scope.launch {
            try {
                settings.preferences.map { it.download.wifiOnly }.distinctUntilChanged().collect { wifiOnly ->
                    withContext(dispatcher) {
                        runCatching { backend.setWifiOnly(wifiOnly) }
                        refresh()
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // 设置流异常时保留上一次网络要求。
            }
        }
    }

    override suspend fun enqueue(request: OfflineDownloadRequest): EnqueueOutcome {
        if (!ensureStarted()) {
            return EnqueueOutcome.Failed(initializationMessage())
        }
        if (request.bvid.isBlank() || request.cid <= 0L) {
            return EnqueueOutcome.Failed("视频信息不完整，无法下载")
        }
        val id = downloadId(request.bvid, request.cid, request.qn)
        return withContext(dispatcher) {
            mutex.withLock {
                val prefs = currentPreferences()
                val existingMeta = metadata[id] ?: recordStore.read().firstOrNull { it.id == id }
                val existingDownload = runCatching { backend.snapshot().downloads }
                    .getOrDefault(emptyList())
                    .firstOrNull { it.id == id }
                if (existingMeta != null || existingDownload != null) {
                    applyBackendState()
                    return@withLock EnqueueOutcome.AlreadyExists(id)
                }
                val playUrl = when (val fetched = playUrlResolver(request.bvid, request.cid, request.qn)) {
                    is AppResult.Success -> fetched.value
                    is AppResult.Failure -> return@withLock EnqueueOutcome.Failed(playUrlErrorMessage(fetched.error))
                }
                val spec = PlaybackMediaFactory.buildDownload(
                    playUrl = playUrl,
                    codecPreference = prefs.playback.codecPreference,
                    capabilities = capabilitiesProvider(),
                ) ?: return@withLock EnqueueOutcome.Failed("当前清晰度暂不支持下载，请切换清晰度后重试")

                val estimated = spec.estimatedBytes.coerceAtLeast(0L)
                val free = availableBytes().coerceAtLeast(0L)
                val required = if (estimated > 0L) {
                    estimated + SPACE_SAFETY_BYTES
                } else {
                    MIN_FREE_WITHOUT_ESTIMATE
                }
                if (free < required) {
                    return@withLock EnqueueOutcome.InsufficientStorage(
                        "存储空间不足：需要约 ${DownloadText.formatBytes(required)}，" +
                            "当前可用 ${DownloadText.formatBytes(free)}",
                    )
                }

                val now = clockMs()
                val manifestFile: File?
                val requestUri: String
                val mimeType: String
                when (spec) {
                    is DownloadMediaSpec.Dash -> {
                        val dir = File(manifestDir, id)
                        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
                            return@withLock EnqueueOutcome.Failed("无法创建离线清单目录")
                        }
                        val target = File(dir, "manifest.mpd")
                        if (!PlaybackMediaFactory.writeManifestAtomic(dir, "manifest", spec.manifestXml)) {
                            return@withLock EnqueueOutcome.Failed("保存离线清单失败，请检查存储空间")
                        }
                        manifestFile = target
                        requestUri = Uri.fromFile(target).toString()
                        mimeType = spec.mimeType
                    }
                    is DownloadMediaSpec.Progressive -> {
                        manifestFile = null
                        requestUri = spec.url
                        mimeType = spec.mimeType
                    }
                }
                val recordMeta = DownloadMetadata(
                    id = id,
                    bvid = request.bvid,
                    cid = request.cid,
                    qn = request.qn,
                    title = request.title,
                    coverUrl = request.coverUrl,
                    upName = request.upName,
                    page = request.page,
                    pageTitle = request.pageTitle,
                    durationMs = request.durationMs.takeIf { it > 0L } ?: playUrl.timelengthMs,
                    estimatedBytes = estimated,
                    requestUri = requestUri,
                    mimeType = mimeType,
                    manifestPath = manifestFile?.absolutePath,
                    createdAtMs = now,
                )
                if (!recordStore.upsert(recordMeta)) {
                    cleanupManifest(recordMeta)
                    return@withLock EnqueueOutcome.Failed("无法保存下载记录，请检查存储空间")
                }
                metadata[id] = recordMeta
                try {
                    backend.add(DownloadTransferRequest(id, requestUri, mimeType))
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (exception: Exception) {
                    recordStore.remove(id)
                    metadata.remove(id)
                    cleanupManifest(recordMeta)
                    return@withLock EnqueueOutcome.Failed(
                        "无法开始下载：${exception.message ?: "请稍后重试"}",
                    )
                }
                // 首事件可能早于/丢失于监听；add 成功立即用后端索引同步，避免轮询器永久挂起。
                markPendingAddLocked(id)
                applyBackendState()
                EnqueueOutcome.Enqueued
            }
        }
    }

    override suspend fun pause(id: String): AppResult<Unit> = mutate(id) { backend.setStopReason(id, STOP_REASON_PAUSED) }

    override suspend fun resume(id: String): AppResult<Unit> = mutate(id) {
        backend.setStopReason(id, Download.STOP_REASON_NONE)
    }

    override suspend fun retry(id: String): AppResult<Unit> {
        if (!ensureStarted()) {
            return AppResult.Failure(AppError.Unknown(IllegalStateException(initializationMessage())))
        }
        return withContext(dispatcher) {
            mutex.withLock {
                val meta = metadata[id] ?: recordStore.read().firstOrNull { it.id == id }
                    ?: return@withLock AppResult.Failure(
                        AppError.Unknown(IllegalStateException("下载记录不存在")),
                    )
                if (meta.mimeType == PlayableMedia.DASH_MIME_TYPE) {
                    val manifestPath = meta.manifestPath
                    if (manifestPath == null || !File(manifestPath).exists()) {
                        return@withLock AppResult.Failure(
                            AppError.Unknown(IllegalStateException("离线文件已失效，请删除后重新下载")),
                        )
                    }
                }
                try {
                    backend.remove(id)
                    awaitRemoved(id)
                    backend.add(DownloadTransferRequest(id, meta.requestUri, meta.mimeType))
                    markPendingAddLocked(id)
                    applyBackendState()
                    AppResult.Success(Unit)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (exception: Exception) {
                    AppResult.Failure(
                        AppError.Unknown(IllegalStateException(exception.message ?: "重试失败")),
                    )
                }
            }
        }
    }

    override suspend fun remove(id: String): AppResult<Unit> {
        if (!ensureStarted()) {
            return AppResult.Failure(AppError.Unknown(IllegalStateException(initializationMessage())))
        }
        return withContext(dispatcher) {
            mutex.withLock {
                try {
                    backend.remove(id)
                    awaitRemoved(id)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (exception: Exception) {
                    return@withLock AppResult.Failure(
                        AppError.Unknown(IllegalStateException(exception.message ?: "删除失败")),
                    )
                }
                val meta = metadata[id] ?: recordStore.read().firstOrNull { it.id == id }
                if (!recordStore.remove(id)) {
                    return@withLock AppResult.Failure(
                        AppError.Unknown(IllegalStateException("无法保存下载记录，请检查存储空间")),
                    )
                }
                metadata.remove(id)
                pendingAdds.remove(id)
                meta?.let(::cleanupManifest)
                applyBackendState()
                AppResult.Success(Unit)
            }
        }
    }

    override suspend fun refresh() {
        if (!ensureStarted()) return
        withContext(dispatcher) {
            mutex.withLock { applyBackendState() }
        }
    }

    override suspend fun availableBytes(): Long = withContext(dispatcher) {
        availableBytes.invoke().coerceAtLeast(0L)
    }

    override suspend fun usageBytes(): Long = withContext(dispatcher) {
        if (!offlineDir.exists()) return@withContext 0L
        var total = 0L
        offlineDir.walkTopDown().forEach { file ->
            if (file.isFile) total += file.length()
        }
        total
    }

    override suspend fun findCompleted(
        bvid: String,
        cid: Long,
        qn: Int,
    ): OfflinePlaybackEntry? {
        if (!ensureStarted()) return null
        return withContext(dispatcher) {
            mutex.withLock {
                applyBackendState()
                val currentState = mutableState.value
                val candidates = metadata.values.mapNotNull { meta ->
                    val record = currentState.records.firstOrNull { it.id == meta.id } ?: return@mapNotNull null
                    if (record.status != DownloadStatus.Completed) return@mapNotNull null
                    if (record.bvid != bvid || record.cid != cid) return@mapNotNull null
                    record to meta
                }
                val chosen = candidates.firstOrNull { it.first.qn == qn } ?: candidates.firstOrNull()
                    ?: return@withLock null
                val record = chosen.first
                val meta = chosen.second
                if (meta.mimeType == PlayableMedia.DASH_MIME_TYPE) {
                    val manifest = meta.manifestPath
                    if (manifest == null || !File(manifest).exists()) return@withLock null
                }
                OfflinePlaybackEntry(
                    id = record.id,
                    uri = meta.requestUri,
                    mimeType = meta.mimeType,
                    durationMs = meta.durationMs,
                    manifestPath = meta.manifestPath,
                )
            }
        }
    }

    private suspend fun mutate(id: String, action: suspend () -> Unit): AppResult<Unit> {
        if (!ensureStarted()) {
            return AppResult.Failure(AppError.Unknown(IllegalStateException(initializationMessage())))
        }
        return withContext(dispatcher) {
            mutex.withLock {
                try {
                    action()
                    applyBackendState()
                    AppResult.Success(Unit)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (exception: Exception) {
                    AppResult.Failure(
                        AppError.Unknown(IllegalStateException(exception.message ?: "操作失败")),
                    )
                }
            }
        }
    }

    /**
     * 轮询后端直到目标 id 从索引消失。
     *
     * `STATE_REMOVING` 仍视为存在；快照异常按未确认处理并在超时前继续重试；
     * 超时抛出异常，调用方不得继续删除元数据或重新入队。
     */
    private suspend fun awaitRemoved(id: String) {
        val deadline = clockMs() + REMOVE_WAIT_MS
        while (true) {
            val snapshot = try {
                backend.snapshot()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
            if (snapshot != null && snapshot.downloads.none { it.id == id }) return
            if (clockMs() >= deadline) {
                throw IllegalStateException("等待下载删除超时，请稍后重试")
            }
            delay(REMOVE_POLL_MS)
        }
    }

    /**
     * 记录刚提交给后端、尚未被 DownloadService 索引的 id。
     *
     * Media3 的 add 经 Intent 异步落到 DownloadManager，立即读取快照可能暂时缺少该 id；
     * 宽限期内展示 Queued，收到索引事件后转入真实状态，超时仍未确认才标记 Failed。
     */
    private fun markPendingAddLocked(id: String) {
        val token = ++nextPendingToken
        pendingAdds[id] = PendingAdd(token = token)
        scope.launch {
            delay(ADD_CONFIRM_TIMEOUT_MS)
            withContext(dispatcher) {
                mutex.withLock {
                    val current = pendingAdds[id] ?: return@withLock
                    if (current.token != token || current.expired) return@withLock
                    pendingAdds[id] = current.copy(expired = true)
                    // 超时结果独立落地：即使随后的快照失败，也不能把记录留在 Queued。
                    markExpiredPendingFailedLocked()
                    if (!applyBackendState()) {
                        scheduleBackendReconcileLocked()
                    }
                }
            }
        }
    }

    private fun markExpiredPendingFailedLocked() {
        val expiredIds = pendingAdds.filterValues { it.expired }.keys.toSet()
        if (expiredIds.isEmpty()) return
        val now = clockMs()
        val existingIds = mutableState.value.records.map { it.id }.toSet()
        val updated = mutableState.value.records.map { record ->
            if (record.id in expiredIds) {
                record.copy(
                    downloadedBytes = 0L,
                    status = DownloadStatus.Failed,
                    errorMessage = PENDING_EXPIRED_MESSAGE,
                    speedBytesPerSec = 0L,
                    updatedAtMs = now,
                )
            } else {
                record
            }
        }
        val extras = expiredIds.filter { it !in existingIds }.mapNotNull { id ->
            metadata[id]?.let { meta ->
                DownloadRecord(
                    id = meta.id,
                    bvid = meta.bvid,
                    cid = meta.cid,
                    qn = meta.qn,
                    title = meta.title,
                    coverUrl = meta.coverUrl,
                    upName = meta.upName,
                    page = meta.page,
                    pageTitle = meta.pageTitle,
                    durationMs = meta.durationMs,
                    estimatedBytes = meta.estimatedBytes,
                    downloadedBytes = 0L,
                    totalBytes = meta.estimatedBytes,
                    status = DownloadStatus.Failed,
                    errorMessage = PENDING_EXPIRED_MESSAGE,
                    speedBytesPerSec = 0L,
                    requestUri = meta.requestUri,
                    mimeType = meta.mimeType,
                    manifestPath = meta.manifestPath,
                    createdAtMs = meta.createdAtMs,
                    updatedAtMs = now,
                )
            }
        }
        expiredIds.forEach { pendingAdds.remove(it) }
        mutableState.value = mutableState.value.copy(
            records = updated + extras,
            loading = false,
        )
    }

    private fun scheduleBackendReconcileLocked() {
        scope.launch {
            var attempt = 0
            while (attempt < ADD_CONFIRM_MAX_RETRIES) {
                delay(ADD_CONFIRM_RETRY_MS)
                val applied = withContext(dispatcher) {
                    mutex.withLock { applyBackendState() }
                }
                attempt++
                if (applied) return@launch
            }
        }
    }

    private suspend fun applyBackendState(): Boolean {
        val snapshot = try {
            backend.snapshot()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            mutableState.value = mutableState.value.copy(loading = false)
            return false
        }
        val now = clockMs()
        val downloadsById = snapshot.downloads.associateBy { it.id }
        val records = ArrayList<DownloadRecord>()
        for (download in snapshot.downloads) {
            pendingAdds.remove(download.id)
            if (download.state == Download.STATE_REMOVING) continue
            val meta = metadata[download.id] ?: continue
            val status = mapStatus(download)
            val speed = updateSpeed(meta.id, download, status, now)
            val error = if (status == DownloadStatus.Failed) {
                DownloadText.failureReason(download.failureReason)
            } else {
                null
            }
            val totalBytes = if (download.contentLength > 0L) {
                download.contentLength
            } else {
                meta.estimatedBytes
            }
            records.add(
                DownloadRecord(
                    id = meta.id,
                    bvid = meta.bvid,
                    cid = meta.cid,
                    qn = meta.qn,
                    title = meta.title,
                    coverUrl = meta.coverUrl,
                    upName = meta.upName,
                    page = meta.page,
                    pageTitle = meta.pageTitle,
                    durationMs = meta.durationMs,
                    estimatedBytes = meta.estimatedBytes,
                    downloadedBytes = if (status == DownloadStatus.Completed) {
                        totalBytes.coerceAtLeast(download.downloadedBytes)
                    } else {
                        download.downloadedBytes.coerceAtLeast(0L)
                    },
                    totalBytes = totalBytes,
                    status = status,
                    errorMessage = error,
                    speedBytesPerSec = speed,
                    requestUri = meta.requestUri,
                    mimeType = meta.mimeType,
                    manifestPath = meta.manifestPath,
                    createdAtMs = meta.createdAtMs,
                    updatedAtMs = download.updateTimeMs.takeIf { it > 0L } ?: now,
                ),
            )
        }
        for (meta in metadata.values) {
            if (downloadsById.containsKey(meta.id)) continue
            val pending = pendingAdds[meta.id]
            if (pending != null && !pending.expired) {
                records.add(
                    DownloadRecord(
                        id = meta.id,
                        bvid = meta.bvid,
                        cid = meta.cid,
                        qn = meta.qn,
                        title = meta.title,
                        coverUrl = meta.coverUrl,
                        upName = meta.upName,
                        page = meta.page,
                        pageTitle = meta.pageTitle,
                        durationMs = meta.durationMs,
                        estimatedBytes = meta.estimatedBytes,
                        downloadedBytes = 0L,
                        totalBytes = meta.estimatedBytes,
                        status = DownloadStatus.Queued,
                        errorMessage = null,
                        speedBytesPerSec = 0L,
                        requestUri = meta.requestUri,
                        mimeType = meta.mimeType,
                        manifestPath = meta.manifestPath,
                        createdAtMs = meta.createdAtMs,
                        updatedAtMs = now,
                    ),
                )
                continue
            }
            pendingAdds.remove(meta.id)
            records.add(
                DownloadRecord(
                    id = meta.id,
                    bvid = meta.bvid,
                    cid = meta.cid,
                    qn = meta.qn,
                    title = meta.title,
                    coverUrl = meta.coverUrl,
                    upName = meta.upName,
                    page = meta.page,
                    pageTitle = meta.pageTitle,
                    durationMs = meta.durationMs,
                    estimatedBytes = meta.estimatedBytes,
                    downloadedBytes = 0L,
                    totalBytes = meta.estimatedBytes,
                    status = DownloadStatus.Failed,
                    errorMessage = PENDING_EXPIRED_MESSAGE,
                    speedBytesPerSec = 0L,
                    requestUri = meta.requestUri,
                    mimeType = meta.mimeType,
                    manifestPath = meta.manifestPath,
                    createdAtMs = meta.createdAtMs,
                    updatedAtMs = now,
                ),
            )
        }
        records.sortWith(
            compareBy<DownloadRecord> { it.status == DownloadStatus.Completed }
                .thenByDescending { it.createdAtMs },
        )
        val activeIds = records.filter { it.status == DownloadStatus.Downloading }.map { it.id }.toSet()
        samples.keys.retainAll(activeIds)
        mutableState.value = DownloadUiState(
            records = records,
            waitingForRequirements = snapshot.waitingForRequirements,
            loading = false,
            loadError = null,
        )
        return true
    }

    private fun mapStatus(download: BackendDownload): DownloadStatus = when (download.state) {
        Download.STATE_QUEUED -> DownloadStatus.Queued
        Download.STATE_DOWNLOADING, Download.STATE_RESTARTING -> DownloadStatus.Downloading
        Download.STATE_STOPPED -> if (download.stopReason != Download.STOP_REASON_NONE) {
            DownloadStatus.Paused
        } else {
            DownloadStatus.Queued
        }
        Download.STATE_COMPLETED -> DownloadStatus.Completed
        Download.STATE_FAILED -> DownloadStatus.Failed
        else -> DownloadStatus.Queued
    }

    private fun updateSpeed(
        id: String,
        download: BackendDownload,
        status: DownloadStatus,
        now: Long,
    ): Long {
        if (status != DownloadStatus.Downloading) {
            samples.remove(id)
            return 0L
        }
        val previous = samples[id]
        val bytes = download.downloadedBytes.coerceAtLeast(0L)
        val speed = if (previous == null) {
            0L
        } else {
            val elapsed = now - previous.atMs
            val delta = bytes - previous.bytes
            if (elapsed >= MIN_SPEED_INTERVAL_MS && delta >= 0L) {
                delta * 1000L / elapsed
            } else {
                previous.speedBytesPerSec
            }
        }
        samples[id] = ProgressSample(bytes = bytes, atMs = now, speedBytesPerSec = speed)
        return speed
    }

    private fun currentPreferences(): AppPreferences =
        // 同步读取设置：初始化与入队路径在 IO 线程调用。
        runBlockingSettings()

    private fun runBlockingSettings(): AppPreferences {
        val repo = settingsRepository ?: return AppPreferences()
        return try {
            kotlinx.coroutines.runBlocking { repo.current() }
        } catch (_: Exception) {
            AppPreferences()
        }
    }

    private fun cleanupManifest(meta: DownloadMetadata) {
        val manifestPath = meta.manifestPath ?: return
        val file = File(manifestPath)
        val parent = file.parentFile
        val expectedParent = File(manifestDir, meta.id)
        runCatching {
            if (parent != null && parent.absolutePath == expectedParent.absolutePath) {
                parent.deleteRecursively()
            } else {
                file.delete()
            }
        }
    }

    private fun playUrlErrorMessage(error: AppError): String = when (error) {
        AppError.NetworkUnavailable -> "网络不可用，请检查连接后重试"
        AppError.Timeout -> "请求超时，请稍后重试"
        is AppError.Media -> if (error.kind == app.bilume.core.common.MediaErrorKind.LoginRequired) {
            "需要登录后才能下载该清晰度"
        } else {
            "获取下载地址失败，请稍后重试"
        }
        else -> "获取下载地址失败，请稍后重试"
    }

    companion object {
        const val STOP_REASON_PAUSED: Int = 1001
        const val SPACE_SAFETY_BYTES: Long = 32L * 1024L * 1024L
        const val MIN_FREE_WITHOUT_ESTIMATE: Long = 64L * 1024L * 1024L
        const val PROGRESS_TICK_MS: Long = 500L
        const val MIN_SPEED_INTERVAL_MS: Long = 200L
        const val REMOVE_WAIT_MS: Long = 3000L
        const val REMOVE_POLL_MS: Long = 80L
        const val ADD_CONFIRM_TIMEOUT_MS: Long = 10_000L
        const val ADD_CONFIRM_RETRY_MS: Long = 80L
        const val ADD_CONFIRM_MAX_RETRIES: Int = 3
        private const val PENDING_EXPIRED_MESSAGE = "离线文件信息已失效，点重试可重新下载"

        fun downloadId(bvid: String, cid: Long, qn: Int): String = "${bvid}_${cid}_${qn}"

        fun construct(
            context: android.content.Context,
            backend: DownloadBackend,
            settingsRepository: SettingsRepository?,
            playUrlResolver: suspend (bvid: String, cid: Long, qn: Int) -> AppResult<PlayUrl>,
            scope: CoroutineScope,
            capabilitiesProvider: () -> DecoderCapabilities,
        ): OfflineDownloadRepository {
            val offlineRoot = OfflinePaths.root(context.applicationContext)
            val manifestDir = OfflinePaths.manifests(context.applicationContext)
            val store = DownloadRecordStore(OfflinePaths.records(context.applicationContext))
            return OfflineDownloadRepository(
                backend = backend,
                recordStore = store,
                manifestDir = manifestDir,
                offlineDir = offlineRoot,
                settingsRepository = settingsRepository,
                playUrlResolver = playUrlResolver,
                scope = scope,
                availableBytes = {
                    offlineRoot.usableSpace.takeIf { it > 0L } ?: Long.MAX_VALUE
                },
                capabilitiesProvider = capabilitiesProvider,
            )
        }
    }
}
