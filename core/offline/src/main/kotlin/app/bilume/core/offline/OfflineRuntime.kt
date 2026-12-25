package app.bilume.core.offline

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DownloadManager
import app.bilume.core.network.CdnClient
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.player.media3.Media3CdnClientProvider
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 离线下载专用数据库：与在线播放缓存使用的 `exoplayer_internal.db` 隔离，
 * 两张表（缓存索引与下载索引）按需自动创建。
 */
internal class BilumeOfflineDatabaseProvider(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION),
    DatabaseProvider {
    override fun onCreate(db: SQLiteDatabase) = Unit

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    companion object {
        const val DATABASE_NAME = "bilume_offline.db"
        const val DATABASE_VERSION = 1
    }
}

/** 离线下载文件根目录：`filesDir/offline`。 */
internal object OfflinePaths {
    const val ROOT_DIR = "offline"
    const val CACHE_DIR = "cache"
    const val MANIFEST_DIR = "manifests"
    const val RECORD_FILE = "downloads.json"

    fun root(context: Context): File = File(context.filesDir, ROOT_DIR)
    fun cache(context: Context): File = File(root(context), CACHE_DIR)
    fun manifests(context: Context): File = File(root(context), MANIFEST_DIR)
    fun records(context: Context): File = File(root(context), RECORD_FILE)
}

/**
 * 进程级离线运行时：独立的永久缓存（[NoOpCacheEvictor]，不被在线缓存上限清理影响）、
 * 下载管理器与供离线播放复用的缓存数据源工厂。
 */
internal class OfflineRuntime private constructor(
    val appContext: Context,
    private val databaseProvider: BilumeOfflineDatabaseProvider,
    val cache: SimpleCache,
    val downloadManager: DownloadManager,
    val cacheDataSourceFactory: CacheDataSource.Factory,
    private val ownedClient: CdnClient?,
    private val executor: ExecutorService,
) {
    fun close() {
        runCatching { downloadManager.release() }
        runCatching { cache.release() }
        runCatching { databaseProvider.close() }
        runCatching { executor.shutdownNow() }
        runCatching { ownedClient?.close() }
    }

    companion object {
        private val lock = Any()
        private val instances = HashMap<String, OfflineRuntime>()

        fun get(context: Context, client: CdnClient? = null): OfflineRuntime {
            val appContext = context.applicationContext
            val key = appContext.filesDir.absolutePath
            synchronized(lock) {
                instances[key]?.let { return it }
                val created = create(appContext, client)
                instances[key] = created
                return created
            }
        }

        internal fun resetForTests() {
            val toClose = synchronized(lock) {
                val values = instances.values.toList()
                instances.clear()
                values
            }
            toClose.forEach { runtime -> runtime.close() }
        }

        private fun create(appContext: Context, client: CdnClient?): OfflineRuntime {
            val resolved = client ?: Media3CdnClientProvider.currentOrNull()
            val owned = if (resolved == null) CdnClient() else null
            val cdn = resolved ?: owned
            requireNotNull(cdn) { "cdn client unavailable" }
            val databaseProvider = BilumeOfflineDatabaseProvider(appContext)
            val index = DefaultDownloadIndex(databaseProvider)
            // 进程被杀后恢复：上次运行中处于下载中的条目回到队列。
            runCatching { index.setDownloadingStatesToQueued() }
            val cache = SimpleCache(
                OfflinePaths.cache(appContext),
                NoOpCacheEvictor(),
                databaseProvider,
            )
            cache.checkInitialization()
            val headers = mapOf(
                "User-Agent" to ProtocolConfig.DEFAULT_USER_AGENT,
                "Referer" to ProtocolConfig.DEFAULT_REFERER,
            )
            val httpFactory = OkHttpDataSource.Factory(cdn.okHttpClient)
                .setDefaultRequestProperties(headers)
            val upstream = DefaultDataSource.Factory(appContext, httpFactory)
            val executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "bilume-offline-downloader").apply { isDaemon = true }
            }
            val manager = DownloadManager(
                appContext,
                databaseProvider,
                cache,
                upstream,
                executor,
            )
            val cacheDataSourceFactory = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstream)
            return OfflineRuntime(
                appContext = appContext,
                databaseProvider = databaseProvider,
                cache = cache,
                downloadManager = manager,
                cacheDataSourceFactory = cacheDataSourceFactory,
                ownedClient = owned,
                executor = executor,
            )
        }
    }
}
