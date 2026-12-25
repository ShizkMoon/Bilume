package app.bilume.core.data

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.runCatchingApp
import app.bilume.core.data.action.ActionApi
import app.bilume.core.data.action.ActionRepository
import app.bilume.core.data.action.BiliActionApi
import app.bilume.core.data.action.UnsupportedActionApi
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.AnimeRuleEngineAdapter
import app.bilume.core.data.anime.RepositoryAnimeDanmakuPort
import app.bilume.core.data.comment.BiliCommentWriteApi
import app.bilume.core.data.comment.CommentRepository
import app.bilume.core.data.comment.CommentWriteApi
import app.bilume.core.data.comment.UnsupportedCommentWriteApi
import app.bilume.core.data.danmaku.DanmakuRepository
import app.bilume.core.data.danmaku.DanmakuSendEndpoint
import app.bilume.core.data.danmaku.DanmakuSendRepository
import app.bilume.core.data.danmaku.T26PendingDanmakuSendEndpoint
import app.bilume.core.data.dynamic.DynamicRepository
import app.bilume.core.data.feed.FeedRepository
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.data.library.UnsupportedWatchLaterRemote
import app.bilume.core.data.library.WatchLaterRemote
import app.bilume.core.data.message.BiliMessageEndpoint
import app.bilume.core.data.message.MessageEndpoint
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.data.pgc.PgcEndpoint
import app.bilume.core.data.pgc.PgcRepository
import app.bilume.core.data.pgc.T26PendingPgcEndpoint
import app.bilume.core.data.playback.DecoderCapabilities
import app.bilume.core.data.playback.PlaybackRepository
import app.bilume.core.data.search.SearchRepository
import app.bilume.core.data.timeline.OkHttpSponsorBlockTransport
import app.bilume.core.data.timeline.SponsorBlockTransport
import app.bilume.core.data.timeline.TimelineMarkRepository
import app.bilume.core.data.user.UserRepository
import app.bilume.core.data.video.VideoRepository
import app.bilume.core.database.BilumeDatabase
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.network.BiliApi
import app.bilume.core.network.BiliWriteApi
import app.bilume.core.network.CookieStore
import app.bilume.core.network.T26Pending
import app.bilume.core.network.anime.AnimeRuleFetcher
import app.bilume.core.network.anime.BangumiEndpoint
import app.bilume.core.network.anime.BiliAnimeEndpoint
import app.bilume.core.network.anime.DandanplayEndpoint
import app.bilume.core.network.anime.EmbyEndpoint
import app.bilume.core.network.anime.HttpAnimeRuleFetcher
import app.bilume.core.network.anime.HttpBangumiEndpoint
import app.bilume.core.network.anime.HttpBiliAnimeEndpoint
import app.bilume.core.network.anime.HttpDandanplayEndpoint
import app.bilume.core.network.anime.HttpEmbyEndpoint
import app.bilume.core.network.anime.HttpKazumiPageLoader
import app.bilume.core.network.anime.KazumiPageLoader
import app.bilume.core.network.anime.KazumiXPathEngine
import app.bilume.core.player.CdnCandidate
import app.bilume.core.player.CdnProbeCache
import app.bilume.core.player.CdnProbeRecord
import app.bilume.core.player.CdnSelectionContext
import app.bilume.core.player.NetworkClass
import app.bilume.core.player.OfflinePlaybackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

private val defaultAnimeHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
}

/** 设置页展示的缓存实际占用（字节）。 */
data class CacheUsage(
    val imageCacheBytes: Long = 0L,
    val videoCacheBytes: Long = 0L,
)

/**
 * 数据层仓库聚合入口：统一构造全部仓库，并集中处理缓存清理与退出登录清理。
 *
 * 所有仓库均为纯 Kotlin，不依赖 Hilt；Android 层在应用级作用域创建一次即可。
 */
class DataRepositories(
    val feed: FeedRepository,
    val video: VideoRepository,
    val playback: PlaybackRepository,
    val danmaku: DanmakuRepository,
    val danmakuSend: DanmakuSendRepository,
    val search: SearchRepository,
    val comment: CommentRepository,
    val dynamic: DynamicRepository,
    val action: ActionRepository,
    val user: UserRepository,
    val library: LibraryRepository,
    val timeline: TimelineMarkRepository,
    val pgc: PgcRepository,
    val message: MessageRepository,
    val anime: AnimeRepository,
    private val settingsRepository: SettingsRepository? = null,
    private val onClearImageCache: suspend () -> Unit = {},
    private val onClearVideoCache: suspend () -> Boolean = { true },
    private val cacheUsageProvider: suspend () -> CacheUsage = { CacheUsage() },
) {
    /**
     * 订阅设置层的缓存清理请求并执行对应清理；返回订阅任务，应用作用域取消时结束。
     * 未提供 [SettingsRepository] 时返回 null。
     */
    fun observeClearRequests(scope: CoroutineScope): Job? {
        val settings = settingsRepository ?: return null
        return scope.launch {
            settings.clearRequests.collect { target -> clear(target) }
        }
    }

    /** 读取当前图片缓存与视频流缓存的真实占用；读取失败返回零值。 */
    suspend fun cacheUsage(): CacheUsage = try {
        cacheUsageProvider()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        CacheUsage()
    }

    /** 按 [CacheClearTarget] 清理缓存/本地数据；单项失败不阻断其余清理，返回首个错误。 */
    suspend fun clear(target: CacheClearTarget): AppResult<Unit> = runCatchingApp {
        val failures = ArrayList<AppError>()
        suspend fun record(result: AppResult<*>) {
            if (result is AppResult.Failure) failures.add(result.error)
        }
        when (target) {
            CacheClearTarget.ImageCache -> record(runCatchingApp { onClearImageCache() })
            CacheClearTarget.VideoCache -> {
                val cleared = runCatching { onClearVideoCache() }.getOrElse { false }
                if (!cleared) {
                    record(
                        AppResult.Failure(
                            AppError.Unknown(
                                IllegalStateException("视频缓存正在播放，暂时无法清理"),
                            ),
                        ),
                    )
                }
                record(feed.clearSnapshots())
                video.clearMemory()
                video.clearRoomCache()
                playback.clearSignedUrlCache()
            }
            CacheClearTarget.TimelineMarks -> timeline.clearAll()
            CacheClearTarget.SearchHistory -> search.clearHistory()
            CacheClearTarget.PlaybackHistory -> record(library.clearHistoryCache())
            CacheClearTarget.LocalData -> {
                record(runCatchingApp { onClearImageCache() })
                if (!runCatching { onClearVideoCache() }.getOrElse { false }) {
                    record(
                        AppResult.Failure(
                            AppError.Unknown(
                                IllegalStateException("视频缓存正在播放，暂时无法清理"),
                            ),
                        ),
                    )
                }
                record(feed.clearSnapshots())
                video.clearMemory()
                video.clearRoomCache()
                playback.clearSignedUrlCache()
                timeline.clearAll()
                search.clearHistory()
                record(library.clearUserCaches())
                record(library.clearHistoryCache())
                danmaku.clearAll()
                danmakuSend.clearAll()
                action.clearLocalState()
                comment.clearLocalState()
                message.clearLocalState()
            }
        }
        failures.firstOrNull()?.let { error -> throw app.bilume.core.common.AppException(error) }
    }

    /**
     * 退出登录/切换账号：清空用户域本地数据与内存态（历史、收藏、稍后再看、续播进度、
     * 搜索历史、动作状态、评论/消息/弹幕草稿与 pending、签名 URL 与视频详情内存缓存）。
     * 不清理公开内容快照（推荐/热门）、弹幕分段缓存与时间轴缓存。
     */
    suspend fun clearForLogout(): AppResult<Unit> = runCatchingApp {
        val failures = ArrayList<AppError>()
        suspend fun record(result: AppResult<*>) {
            if (result is AppResult.Failure) failures.add(result.error)
        }
        record(library.clearUserCaches())
        record(library.clearHistoryCache())
        search.clearHistory()
        video.clearMemory()
        playback.clearSignedUrlCache()
        action.clearLocalState()
        comment.clearLocalState()
        message.clearLocalState()
        danmakuSend.clearAll()
        failures.firstOrNull()?.let { error -> throw app.bilume.core.common.AppException(error) }
    }

    fun close() {
        library.close()
    }
}

object DataRepositoryFactory {
    /**
     * 构造全部仓库。网络写入端点（动作/评论发送/稍后再看远端/T26 PGC、消息、弹幕发送）
     * 默认均为 gated 实现，仅返回类型化失败；T26 契约冻结后由调用方注入替换适配器。
     *
     * @param scope 数据层后台作用域（弹幕预取、心跳重试、时间轴后台刷新等），生命周期由调用方管理。
     * @param manifestDirectory 可选的 Dash 清单文件目录；null 时仅内存生成清单。
     */
    @OptIn(T26Pending::class)
    fun create(
        api: BiliApi,
        writeApi: BiliWriteApi? = null,
        database: BilumeDatabase?,
        cookieStore: CookieStore?,
        settingsRepository: SettingsRepository?,
        scope: CoroutineScope,
        dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
        clockMs: () -> Long = { System.currentTimeMillis() },
        manifestDirectory: File? = null,
        capabilitiesProvider: () -> DecoderCapabilities = { DecoderCapabilities() },
        appVersion: String = "1.0.0",
        timelineTransport: SponsorBlockTransport = OkHttpSponsorBlockTransport(),
        watchLaterRemote: WatchLaterRemote = UnsupportedWatchLaterRemote(),
        actionApi: ActionApi = writeApi?.let(::BiliActionApi) ?: UnsupportedActionApi(),
        commentWriteApi: CommentWriteApi = writeApi?.let(::BiliCommentWriteApi) ?: UnsupportedCommentWriteApi(),
        pgcEndpoint: PgcEndpoint = T26PendingPgcEndpoint(),
        messageEndpoint: MessageEndpoint = BiliMessageEndpoint(api),
        danmakuSendEndpoint: DanmakuSendEndpoint = T26PendingDanmakuSendEndpoint(),
        bangumiEndpoint: BangumiEndpoint = HttpBangumiEndpoint(defaultAnimeHttpClient),
        biliAnimeEndpoint: BiliAnimeEndpoint = HttpBiliAnimeEndpoint(defaultAnimeHttpClient),
        embyEndpoint: EmbyEndpoint = HttpEmbyEndpoint(defaultAnimeHttpClient),
        dandanplayEndpoint: DandanplayEndpoint = HttpDandanplayEndpoint(defaultAnimeHttpClient),
        animeRuleFetcher: AnimeRuleFetcher = HttpAnimeRuleFetcher(defaultAnimeHttpClient),
        kazumiPageLoader: KazumiPageLoader = HttpKazumiPageLoader(defaultAnimeHttpClient),
        isLoggedIn: () -> Boolean = {
            cookieStore?.readAll()?.any { cookie -> !cookie.isExpired(clockMs()) } == true
        },
        onClearImageCache: suspend () -> Unit = {},
        onClearVideoCache: suspend () -> Boolean = { true },
        cacheUsage: suspend () -> CacheUsage = { CacheUsage() },
        offlineLookup: suspend (bvid: String, cid: Long, qn: Int) -> OfflinePlaybackSource? =
            { _, _, _ -> null },
        networkClassProvider: () -> NetworkClass = { NetworkClass.Unknown },
        cdnProbeRunner: (suspend (List<CdnCandidate>, CdnSelectionContext) -> List<CdnProbeRecord>)? = null,
        cdnProbeCache: CdnProbeCache? = null,
    ): DataRepositories {
        val clockSec: () -> Long = { clockMs() / 1000L }
        val timeline = TimelineMarkRepository(
            timelineMarkDao = database?.timelineMarkDao(),
            settingsRepository = settingsRepository,
            transport = timelineTransport,
            scope = scope,
            dispatcherProvider = dispatcherProvider,
            clockSec = clockSec,
            appVersion = appVersion,
        )
        val danmaku = DanmakuRepository(
            api = api,
            scope = scope,
            dispatcherProvider = dispatcherProvider,
            clockMs = clockMs,
        )
        val anime = AnimeRepository(
            bangumiEndpoint = bangumiEndpoint,
            ruleEngine = AnimeRuleEngineAdapter(KazumiXPathEngine(kazumiPageLoader)),
            ruleFetcher = animeRuleFetcher,
            danmaku = RepositoryAnimeDanmakuPort(biliApi = api, danmakuRepository = danmaku),
            database = database,
            dispatchers = dispatcherProvider,
            clockMs = clockMs,
            biliAnimeEndpoint = biliAnimeEndpoint,
            settingsRepository = settingsRepository,
            embyEndpoint = embyEndpoint,
            dandanplayEndpoint = dandanplayEndpoint,
            danmakuScope = scope,
        )
        val video = VideoRepository(
            api = api,
            videoDetailDao = database?.videoDetailDao(),
            dispatcherProvider = dispatcherProvider,
            clockSec = clockSec,
        )
        val playback = PlaybackRepository(
            api = api,
            settingsRepository = settingsRepository,
            cookieStore = cookieStore,
            timelineMarkRepository = timeline,
            danmakuRepository = danmaku,
            dispatcherProvider = dispatcherProvider,
            capabilitiesProvider = capabilitiesProvider,
            manifestDirectory = manifestDirectory,
            clockMs = clockMs,
            offlineLookup = offlineLookup,
            networkClassProvider = networkClassProvider,
            cdnProbeRunner = cdnProbeRunner,
            cdnProbeCache = cdnProbeCache,
            probeScope = scope,
        )
        val action = ActionRepository(api = actionApi)
        val library = LibraryRepository(
            api = api,
            historyDao = database?.historyDao(),
            favoriteDao = database?.favoriteDao(),
            watchLaterDao = database?.watchLaterDao(),
            playbackProgressDao = database?.playbackProgressDao(),
            settingsRepository = settingsRepository,
            watchLaterRemote = watchLaterRemote,
            scope = scope,
            dispatcherProvider = dispatcherProvider,
            clockSec = clockSec,
            aidLookup = { bvid -> video.cachedAid(bvid) },
        )
        return DataRepositories(
            feed = FeedRepository(
                api = api,
                snapshotDao = database?.feedSnapshotDao(),
                dispatcherProvider = dispatcherProvider,
                clockSec = clockSec,
            ),
            video = video,
            playback = playback,
            danmaku = danmaku,
            danmakuSend = DanmakuSendRepository(
                endpoint = danmakuSendEndpoint,
                isLoggedIn = isLoggedIn,
                clockMs = clockMs,
                dispatcherProvider = dispatcherProvider,
            ),
            search = SearchRepository(
                api = api,
                searchHistoryDao = database?.searchHistoryDao(),
                settingsRepository = settingsRepository,
                dispatcherProvider = dispatcherProvider,
                clockSec = clockSec,
            ),
            comment = CommentRepository(
                api = api,
                writeApi = commentWriteApi,
                dispatcherProvider = dispatcherProvider,
                clockSec = clockSec,
            ),
            dynamic = DynamicRepository(api = api, dispatcherProvider = dispatcherProvider),
            action = action,
            user = UserRepository(
                api = api,
                actionRepository = action,
                dispatcherProvider = dispatcherProvider,
            ),
            library = library,
            timeline = timeline,
            pgc = PgcRepository(endpoint = pgcEndpoint, dispatcherProvider = dispatcherProvider),
            message = MessageRepository(
                endpoint = messageEndpoint,
                dispatcherProvider = dispatcherProvider,
                clockSec = clockSec,
            ),
            anime = anime,
            settingsRepository = settingsRepository,
            onClearImageCache = onClearImageCache,
            onClearVideoCache = onClearVideoCache,
            cacheUsageProvider = cacheUsage,
        )
    }
}
