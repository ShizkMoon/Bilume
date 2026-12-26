@file:Suppress("UnstableApiUsage")

package app.bilume.core.player.media3

import android.content.Context
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import app.bilume.core.network.CdnClient
import java.io.Closeable
import java.io.File
import java.util.concurrent.RejectedExecutionException

internal const val MEDIA3_LOG_TAG: String = "BilumeMedia3"

/**
 * 从 [Media3PlayerConfig] 构建 Media3 组件，保持纯构建逻辑以便单元测试。
 */
internal object Media3PlayerComponents {
    fun buildLoadControl(config: Media3LoadControlConfig): DefaultLoadControl =
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                config.minBufferMs,
                config.maxBufferMs,
                config.bufferForPlaybackMs,
                config.bufferForPlaybackAfterRebufferMs,
            )
            .setTargetBufferBytes(config.targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(config.prioritizeTimeOverSizeThresholds)
            .build()

    fun buildTrackSelectionParameters(
        config: Media3TrackSelectionConfig,
    ): TrackSelectionParameters {
        val builder = TrackSelectionParameters.Builder()
            .setMaxVideoSize(config.maxVideoWidth, config.maxVideoHeight)
            .setMaxVideoBitrate(config.maxVideoBitrate)
            .setMaxVideoFrameRate(config.maxVideoFrameRate)
            .setMaxAudioChannelCount(config.maxAudioChannelCount)
            .setMaxAudioBitrate(config.maxAudioBitrate)
        config.preferredAudioLanguage?.let(builder::setPreferredAudioLanguage)
        if (config.disableTextTracks) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        return builder.build()
    }

    fun buildTrackSelector(
        context: Context,
        config: Media3TrackSelectionConfig,
        capabilities: TrackSelectionCapabilities? = null,
    ): DefaultTrackSelector {
        val effective = config.limitedBy(
            capabilities ?: DevicePlaybackCapabilities.resolve(context.applicationContext),
        )
        return DefaultTrackSelector(context, buildTrackSelectionParameters(effective))
    }

    fun buildAudioAttributes(config: Media3AudioConfig): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(config.usage)
            .setContentType(config.contentType)
            .build()

    fun buildRenderersFactory(
        context: Context,
        config: Media3AudioConfig,
    ): DefaultRenderersFactory =
        DefaultRenderersFactory(context).setEnableDecoderFallback(config.enableDecoderFallback)

    fun buildRequestHeaders(
        config: Media3PlayerConfig,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Map<String, String> = mapOf(
        "User-Agent" to config.userAgent,
        "Referer" to config.referer,
    ) + extraHeaders

    fun buildHttpDataSourceFactory(
        cdnClient: CdnClient,
        config: Media3PlayerConfig,
        headers: Map<String, String> = emptyMap(),
    ): OkHttpDataSource.Factory = OkHttpDataSource.Factory(cdnClient.okHttpClient)
        .setDefaultRequestProperties(buildRequestHeaders(config, headers))

    fun buildHlsMediaSourceFactory(
        dataSourceFactory: DataSource.Factory,
    ): HlsMediaSource.Factory = HlsMediaSource.Factory(dataSourceFactory)
        .setAllowChunklessPreparation(true)
}

/**
 * 持有 256 MB LRU [SimpleCache] 与数据库；目录可注入，[close] 释放缓存与数据库。
 */
internal class Media3CacheHandle private constructor(
    val cache: SimpleCache,
    private val databaseProvider: StandaloneDatabaseProvider,
    private val evictor: ReloadableLruCacheEvictor,
) : Closeable {
    fun updateMaxBytes(maxBytes: Long) {
        evictor.updateMaxBytes(cache, maxBytes)
    }

    override fun close() {
        try {
            cache.release()
        } catch (exception: Exception) {
            Log.w(MEDIA3_LOG_TAG, "Media3 cache release failed: ${exception.javaClass.simpleName}")
        }
        try {
            databaseProvider.close()
        } catch (exception: Exception) {
            Log.w(MEDIA3_LOG_TAG, "Media3 cache database close failed: ${exception.javaClass.simpleName}")
        }
    }

    companion object {
        fun create(
            context: Context,
            directory: File,
            maxBytes: Long,
        ): Media3CacheHandle? {
            var databaseProvider: StandaloneDatabaseProvider? = null
            var cache: SimpleCache? = null
            return try {
                if (!directory.exists() && !directory.mkdirs()) {
                    Log.w(MEDIA3_LOG_TAG, "Media3 cache directory unavailable")
                    return null
                }
                val provider = StandaloneDatabaseProvider(context)
                databaseProvider = provider
                val evictor = ReloadableLruCacheEvictor(maxBytes)
                val created = SimpleCache(
                    directory,
                    evictor,
                    provider,
                )
                cache = created
                created.checkInitialization()
                Media3CacheHandle(created, provider, evictor)
            } catch (exception: Exception) {
                try {
                    cache?.release()
                } catch (closeException: Exception) {
                    Log.w(
                        MEDIA3_LOG_TAG,
                        "Media3 cache cleanup failed: ${closeException.javaClass.simpleName}",
                    )
                }
                try {
                    databaseProvider?.close()
                } catch (closeException: Exception) {
                    Log.w(
                        MEDIA3_LOG_TAG,
                        "Media3 cache database cleanup failed: " +
                            closeException.javaClass.simpleName,
                    )
                }
                Log.w(
                    MEDIA3_LOG_TAG,
                    "Media3 cache unavailable: ${exception.javaClass.simpleName}",
                )
                null
            }
        }
    }
}

/**
 * 共享的 [SimpleCache] 槽位：后台初始化，初始化失败后允许后续获取重试。
 *
 * 启动后立即可并发读取 [cacheOrNull]：缓存就绪前返回 null，播放器回退到直连网络；
 * 就绪后后续请求自动走缓存。关闭时若初始化仍在进行，初始化线程完成后自行释放；
 * 初始化失败时下次 start 重新提交，成功前不会留下半初始化状态。
 */
internal class Media3CacheSlot(
    private val createHandle: () -> Media3CacheHandle?,
) {
    private val lock = Any()

    @Volatile
    private var handle: Media3CacheHandle? = null
    private var pendingMaxBytes: Long? = null
    private var initializing = false
    private var closeRequested = false
    private var closed = false
    private var onClosedCallback: (() -> Unit)? = null

    fun start(io: Media3Io) {
        synchronized(lock) {
            if (closed || closeRequested || initializing || handle != null) return
            initializing = true
        }
        try {
            io.submit { initialize() }
        } catch (exception: RejectedExecutionException) {
            synchronized(lock) { initializing = false }
            Log.w(
                MEDIA3_LOG_TAG,
                "Media3 cache init rejected: ${exception.javaClass.simpleName}",
            )
        }
    }

    private fun initialize() {
        val skip = synchronized(lock) { closeRequested }
        val created = if (skip) {
            null
        } else {
            try {
                createHandle()
            } catch (exception: Exception) {
                Log.w(
                    MEDIA3_LOG_TAG,
                    "Media3 cache init failed: ${exception.javaClass.simpleName}",
                )
                null
            }
        }
        var releaseNow: Media3CacheHandle? = null
        var callback: (() -> Unit)? = null
        var updateLimit: Long? = null
        synchronized(lock) {
            initializing = false
            when {
                created == null -> {
                    if (closeRequested) {
                        closed = true
                        callback = onClosedCallback
                        onClosedCallback = null
                    }
                    // 否则保持未初始化：后续 acquire 调 start 时重试。
                }
                closeRequested -> {
                    releaseNow = created
                    closed = true
                    callback = onClosedCallback
                    onClosedCallback = null
                }
                else -> {
                    handle = created
                    updateLimit = pendingMaxBytes
                    pendingMaxBytes = null
                }
            }
        }
        if (created != null && updateLimit != null) {
            created.updateMaxBytes(updateLimit)
        }
        releaseNow?.close()
        callback?.invoke()
    }

    fun cacheOrNull(): SimpleCache? = handle?.cache

    /** 把新的上限应用到当前槽位；初始化尚未完成时记下待应用上限。 */
    fun updateMaxBytes(maxBytes: Long) {
        val current: Media3CacheHandle?
        synchronized(lock) {
            current = handle
            if (current == null) pendingMaxBytes = maxBytes
        }
        current?.updateMaxBytes(maxBytes)
    }

    /**
     * 释放缓存；若初始化仍在进行，等初始化线程完成后释放并回调 [onClosed]。
     *
     * 回调在资源释放完成后触发，调用方可在回调中启动等待同一目录的下一个槽位。
     */
    fun requestClose(io: Media3Io, onClosed: () -> Unit) {
        val handleToRelease: Media3CacheHandle?
        synchronized(lock) {
            if (closeRequested) return
            closeRequested = true
            if (initializing) {
                onClosedCallback = onClosed
                return
            }
            handleToRelease = handle
            handle = null
            closed = true
        }
        if (handleToRelease == null) {
            onClosed()
            return
        }
        val release = Runnable {
            try {
                handleToRelease.close()
            } finally {
                onClosed()
            }
        }
        try {
            io.submit(release)
        } catch (exception: RejectedExecutionException) {
            Log.w(
                MEDIA3_LOG_TAG,
                "Media3 cache release rejected: ${exception.javaClass.simpleName}",
            )
            release.run()
        }
    }
}

/**
 * 每次创建数据源时解析缓存：缓存未就绪或初始化失败时直连 [upstreamFactory]。
 *
 * [createDataSource] 可能在 ExoPlayer 加载线程调用，不能在此触发磁盘初始化。
 */
internal class Media3CacheAwareDataSourceFactory(
    private val cacheSlot: Media3CacheSlot,
    private val upstreamFactory: DataSource.Factory,
) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        val cache = cacheSlot.cacheOrNull() ?: return upstreamFactory.createDataSource()
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .createDataSource()
    }
}

/**
 * 一个引擎实例独占的播放运行时：ExoPlayer、MediaSource 工厂与磁盘缓存。
 */
internal class Media3PlaybackRuntime(
    val player: ExoPlayer,
    private val appContext: Context,
    private val cdnClient: CdnClient,
    private val config: Media3PlayerConfig,
    private val cacheLease: Media3CacheLease,
    val io: Media3Io,
    val manifestIo: Media3Io,
) : Closeable {
    private val extractorsFactory = DefaultExtractorsFactory()

    internal val cacheOrNull: SimpleCache?
        get() = cacheLease.cacheOrNull()

    val dashSourceFactory: DashMediaSource.Factory =
        DashMediaSource.Factory(dataSourceFactory(emptyMap()))

    private val defaultProgressiveSourceFactory: ProgressiveMediaSource.Factory =
        ProgressiveMediaSource.Factory(dataSourceFactory(emptyMap()), extractorsFactory)

    private val defaultHlsSourceFactory: HlsMediaSource.Factory =
        Media3PlayerComponents.buildHlsMediaSourceFactory(dataSourceFactory(emptyMap()))

    /**
     * 返回适用于渐进流的工厂：无自定义请求头时复用默认工厂；
     * 否则按 [headers] 单独构建，仍走同一缓存与 OkHttp 传输。
     */
    fun progressiveSourceFactory(headers: Map<String, String>): ProgressiveMediaSource.Factory =
        if (headers.isEmpty()) {
            defaultProgressiveSourceFactory
        } else {
            ProgressiveMediaSource.Factory(dataSourceFactory(headers), extractorsFactory)
        }

    /**
     * 返回外源 HLS 工厂，与 DASH/渐进流共用 OkHttp + 缓存 + 请求头装配。
     */
    fun hlsSourceFactory(headers: Map<String, String>): HlsMediaSource.Factory =
        if (headers.isEmpty()) {
            defaultHlsSourceFactory
        } else {
            Media3PlayerComponents.buildHlsMediaSourceFactory(dataSourceFactory(headers))
        }

    /**
     * 构建无 [DefaultDataSource] 包装的缓存感知传输层，供测试与上层工厂复用。
     */
    internal fun baseDataSourceFactory(headers: Map<String, String>): DataSource.Factory {
        val httpFactory = Media3PlayerComponents.buildHttpDataSourceFactory(cdnClient, config, headers)
        return Media3CacheAwareDataSourceFactory(cacheLease.slot, httpFactory)
    }

    private fun dataSourceFactory(headers: Map<String, String>): DataSource.Factory =
        DefaultDataSource.Factory(appContext, baseDataSourceFactory(headers))

    @Volatile
    private var closed = false

    override fun close() {
        if (closed) return
        closed = true
        try {
            player.release()
        } finally {
            try {
                cacheLease.release(io)
            } finally {
                io.shutdown()
                manifestIo.shutdown()
            }
        }
    }
}

internal object Media3PlayerFactory {
    fun create(
        context: Context,
        config: Media3PlayerConfig,
        cdnClient: CdnClient,
        cacheDirectory: File = defaultCacheDirectory(context),
        io: Media3Io = Media3Io.create(),
        manifestIo: Media3Io = Media3Io.createManifest(),
        capabilities: TrackSelectionCapabilities? = null,
    ): Media3PlaybackRuntime {
        val appContext = context.applicationContext
        val trackSelector = Media3PlayerComponents.buildTrackSelector(
            appContext,
            config.trackSelection,
            capabilities,
        )
        val loadControl = Media3PlayerComponents.buildLoadControl(config.loadControl)
        val renderersFactory = Media3PlayerComponents.buildRenderersFactory(appContext, config.audio)
        val audioAttributes = Media3PlayerComponents.buildAudioAttributes(config.audio)
        val player = try {
            ExoPlayer.Builder(appContext)
                .setRenderersFactory(renderersFactory)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .setAudioAttributes(audioAttributes, config.audio.handleAudioFocus)
                .setHandleAudioBecomingNoisy(config.audio.handleAudioBecomingNoisy)
                .build()
        } catch (exception: Exception) {
            io.shutdown()
            manifestIo.shutdown()
            throw exception
        }
        val cacheLease = try {
            Media3CacheRegistry.acquire(
                directory = cacheDirectory,
                io = io,
                createHandle = {
                    Media3CacheHandle.create(
                        context = appContext,
                        directory = cacheDirectory,
                        maxBytes = Media3StreamingCacheLimits.resolve(config.cacheMaxBytes),
                    )
                },
            )
        } catch (exception: Exception) {
            player.release()
            io.shutdown()
            manifestIo.shutdown()
            throw exception
        }
        return Media3PlaybackRuntime(
            player = player,
            appContext = appContext,
            cdnClient = cdnClient,
            config = config,
            cacheLease = cacheLease,
            io = io,
            manifestIo = manifestIo,
        )
    }

    fun defaultCacheDirectory(context: Context): File = File(
        context.applicationContext.cacheDir,
        Media3PlayerConfig.DEFAULT_DIRECTORY_NAME,
    )
}
