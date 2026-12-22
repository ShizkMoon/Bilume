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
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import app.bilume.core.network.CdnClient
import java.io.Closeable
import java.io.File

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
    ): DefaultTrackSelector = DefaultTrackSelector(
        context,
        buildTrackSelectionParameters(config),
    )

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

    fun buildRequestHeaders(config: Media3PlayerConfig): Map<String, String> = mapOf(
        "User-Agent" to config.userAgent,
        "Referer" to config.referer,
    )

    fun buildHttpDataSourceFactory(
        cdnClient: CdnClient,
        config: Media3PlayerConfig,
    ): OkHttpDataSource.Factory = OkHttpDataSource.Factory(cdnClient.okHttpClient)
        .setDefaultRequestProperties(buildRequestHeaders(config))
}

/**
 * 持有 256 MB LRU [SimpleCache] 与数据库；目录可注入，[close] 释放缓存与数据库。
 */
internal class Media3CacheHandle private constructor(
    val cache: SimpleCache,
    private val databaseProvider: StandaloneDatabaseProvider,
) : Closeable {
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
                val created = SimpleCache(
                    directory,
                    LeastRecentlyUsedCacheEvictor(maxBytes),
                    provider,
                )
                cache = created
                created.checkInitialization()
                Media3CacheHandle(created, provider)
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
 * 一个引擎实例独占的播放运行时：ExoPlayer、MediaSource 工厂与磁盘缓存。
 */
internal class Media3PlaybackRuntime(
    val player: ExoPlayer,
    val dashSourceFactory: DashMediaSource.Factory,
    val progressiveSourceFactory: ProgressiveMediaSource.Factory,
    private val cacheHandle: Media3CacheHandle?,
) : Closeable {
    @Volatile
    private var closed = false

    override fun close() {
        if (closed) return
        closed = true
        try {
            player.release()
        } finally {
            cacheHandle?.close()
        }
    }
}

internal object Media3PlayerFactory {
    fun create(
        context: Context,
        config: Media3PlayerConfig,
        cdnClient: CdnClient,
        cacheDirectory: File = defaultCacheDirectory(context),
    ): Media3PlaybackRuntime {
        val appContext = context.applicationContext
        val cacheHandle = Media3CacheHandle.create(
            appContext,
            cacheDirectory,
            config.cacheMaxBytes,
        )
        val httpFactory = Media3PlayerComponents.buildHttpDataSourceFactory(cdnClient, config)
        val baseDataSourceFactory: DataSource.Factory = if (cacheHandle != null) {
            CacheDataSource.Factory()
                .setCache(cacheHandle.cache)
                .setUpstreamDataSourceFactory(httpFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            httpFactory
        }
        val dataSourceFactory = DefaultDataSource.Factory(appContext, baseDataSourceFactory)
        val dashSourceFactory = DashMediaSource.Factory(dataSourceFactory)
        val progressiveSourceFactory = ProgressiveMediaSource.Factory(
            dataSourceFactory,
            DefaultExtractorsFactory(),
        )
        val trackSelector = Media3PlayerComponents.buildTrackSelector(
            appContext,
            config.trackSelection,
        )
        val loadControl = Media3PlayerComponents.buildLoadControl(config.loadControl)
        val renderersFactory = Media3PlayerComponents.buildRenderersFactory(appContext, config.audio)
        val audioAttributes = Media3PlayerComponents.buildAudioAttributes(config.audio)
        val player = ExoPlayer.Builder(appContext)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, config.audio.handleAudioFocus)
            .setHandleAudioBecomingNoisy(config.audio.handleAudioBecomingNoisy)
            .build()
        return Media3PlaybackRuntime(
            player = player,
            dashSourceFactory = dashSourceFactory,
            progressiveSourceFactory = progressiveSourceFactory,
            cacheHandle = cacheHandle,
        )
    }

    fun defaultCacheDirectory(context: Context): File = File(
        context.applicationContext.cacheDir,
        Media3PlayerConfig.DEFAULT_DIRECTORY_NAME,
    )
}
