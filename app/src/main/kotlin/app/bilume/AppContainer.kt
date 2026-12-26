package app.bilume

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.bilume.core.auth.AuthRepository
import app.bilume.core.auth.AuthState
import app.bilume.core.auth.DefaultAuthRepository
import app.bilume.core.auth.NativeGeetestSolver
import app.bilume.core.common.AppError
import app.bilume.core.data.DataRepositories
import app.bilume.core.data.CacheUsage
import app.bilume.core.data.DataRepositoryFactory
import app.bilume.core.data.playback.DecoderCapabilities
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.database.BilumeDatabase
import app.bilume.core.database.BilumeDatabaseFactory
import app.bilume.core.datastore.DataStoreSettingsRepository
import app.bilume.core.datastore.EncryptedCookieStore
import app.bilume.core.datastore.EncryptedSessionStore
import app.bilume.core.datastore.EncryptedWbiKeyStore
import app.bilume.core.datastore.KeystoreAesGcmCipher
import app.bilume.core.datastore.SecretCipher
import app.bilume.core.datastore.SessionManager
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.network.BiliNetwork
import app.bilume.core.network.CdnSpeedTester
import app.bilume.core.network.CommentSort
import app.bilume.core.offline.Media3DownloadBackend
import app.bilume.core.offline.OfflineDownloadRepository
import app.bilume.core.offline.OfflineDownloads
import app.bilume.core.offline.OfflineMediaSources
import app.bilume.core.player.CdnProbeCache
import app.bilume.core.player.NetworkClass
import app.bilume.core.player.OfflinePlaybackSource
import app.bilume.core.player.media3.Media3CacheAdmin
import app.bilume.core.player.media3.Media3CdnClientProvider
import app.bilume.core.player.media3.Media3OfflineMediaSourceProvider
import app.bilume.core.player.media3.Media3PlayerConfig
import app.bilume.feature.video.CursorVideoCommentPager
import app.bilume.feature.video.SessionVideoPlayerFactory
import app.bilume.feature.video.VideoCommentPagerFactory
import app.bilume.feature.video.VideoCommentSort
import app.bilume.feature.video.VideoDependencies
import app.bilume.feature.video.VideoPlayerFactory
import app.bilume.feature.video.createVideoDependencies
import app.bilume.theme.BilumeAppThemeState
import app.bilume.theme.LaunchAppearance
import app.bilume.theme.toBilumeAppThemeState
import coil3.ImageLoader
import coil3.SingletonImageLoader
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val WARM_UP_MAX_ATTEMPTS = 2

/**
 * Decides when an auth-state change must trigger local user-data cleanup.
 *
 * The first Guest state after startup must not wipe data: cleanup runs only after an
 * authenticated state (LoggedIn/Refreshing) was observed and the state leaves that set.
 */
internal class AuthCleanupGate {
    private var wasAuthenticated = false

    fun onState(state: AuthState): Boolean {
        val authenticated = state is AuthState.LoggedIn || state is AuthState.Refreshing
        val shouldClear = wasAuthenticated && !authenticated
        wasAuthenticated = authenticated
        return shouldClear
    }
}

/**
 * Application-level dependency container shared by every Activity and screen.
 *
 * Network clients, the database, encrypted stores, repositories and the Media3 player factory
 * are created once per process. Activity recreation only re-reads this container.
 *
 * Construction builds only a lightweight shell. [warmUp] starts heavy construction on
 * [applicationScope], and [ready] flips after that attempt completes. Auth state is mirrored into
 * [authState]/[isLoggedIn] before the repository exists, so observing login state never blocks on
 * repository construction.
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 启动首帧使用的持久化外观；DataStore 异步结果到达后由其流接管更新。 */
    val initialThemeState: BilumeAppThemeState by lazy {
        LaunchAppearance.readThemeState(appContext)
    }

    private val authStateBridge = AuthStateBridge(applicationScope)
    val authState: StateFlow<AuthState> = authStateBridge.authState
    val isLoggedIn: StateFlow<Boolean> = authStateBridge.isLoggedIn

    private val logoutCleanupMutex = Mutex()
    private val authErrorMutex = Mutex()
    private val logoutCleanupGate = AuthCleanupGate()

    // Heavy subsystems stay lazy: [warmUp] pre-builds them on a background thread, and if a step
    // fails the lazy initializer remains available for a later on-demand retry.
    val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository.create(appContext)
    }

    private val secretCipher: SecretCipher by lazy { KeystoreAesGcmCipher() }
    private val cookieStore: EncryptedCookieStore by lazy {
        EncryptedCookieStore.create(appContext, secretCipher)
    }
    private val wbiKeyStore: EncryptedWbiKeyStore by lazy {
        EncryptedWbiKeyStore.create(appContext, secretCipher)
    }
    private val sessionStore: EncryptedSessionStore by lazy {
        EncryptedSessionStore.create(appContext, secretCipher)
    }
    private val sessionManager: SessionManager by lazy { SessionManager(sessionStore, cookieStore) }

    private val networkDelegate = lazy {
        BiliNetwork.create(
            cookieStore = cookieStore,
            wbiKeyStore = wbiKeyStore,
            onAuthRequired = { error, epoch -> handleAuthRequired(error, epoch) },
        )
    }
    val network: BiliNetwork by networkDelegate

    // Video and bangumi pages share one service-owned ExoPlayer session through reconnecting proxies.
    private val media3PlayerFactoryDelegate = lazy {
        SessionVideoPlayerFactory(appContext)
    }
    val media3PlayerFactory: VideoPlayerFactory by media3PlayerFactoryDelegate

    private val latestPreferences = MutableStateFlow(AppPreferences())
    private val videoCacheDirectory: File
        get() = File(appContext.cacheDir, Media3PlayerConfig.DEFAULT_DIRECTORY_NAME)
    private val cdnProbeCache = CdnProbeCache()

    // Coil reuses the no-cookie CDN OkHttp client instead of allocating a fourth client.
    private val imageLoaderProviderDelegate = lazy {
        ImageLoaderProvider(
            context = appContext,
            okHttpClient = network.cdnClient.okHttpClient,
            scope = applicationScope,
            initialLimitMb = latestPreferences.value.storage.imageCacheLimitMb,
        )
    }
    private val imageLoaderProvider: ImageLoaderProvider by imageLoaderProviderDelegate
    private val imageLoader: ImageLoader
        get() = imageLoaderProvider.get()

    private val authRepositoryDelegate = lazy {
        DefaultAuthRepository(
            api = network.api,
            sessionManager = sessionManager,
            cookieStore = cookieStore,
            geetestSolver = NativeGeetestSolver(),
            cookieGuard = network.authCookieGuard,
        ).also { repository ->
            authStateBridge.attach(repository.authState)
            observeLogoutCleanup(repository)
        }
    }
    val authRepository: AuthRepository by authRepositoryDelegate

    private val databaseDelegate = lazy { BilumeDatabaseFactory.create(appContext) }
    val database: BilumeDatabase by databaseDelegate

    private val repositoriesDelegate = lazy {
        DataRepositoryFactory.create(
            api = network.api,
            writeApi = network.writeApi,
            database = database,
            cookieStore = cookieStore,
            settingsRepository = settingsRepository,
            scope = applicationScope,
            manifestDirectory = File(appContext.cacheDir, Media3PlayerConfig.DEFAULT_MANIFEST_DIRECTORY_NAME),
            isLoggedIn = { authState.value is AuthState.LoggedIn || authState.value is AuthState.Refreshing },
            onClearImageCache = {
                withContext(Dispatchers.IO) { imageLoaderProvider.clearCache() }
            },
            onClearVideoCache = {
                withContext(Dispatchers.IO) { Media3CacheAdmin.clearStreamingCache(videoCacheDirectory) }
            },
            cacheUsage = {
                withContext(Dispatchers.IO) {
                    CacheUsage(
                        imageCacheBytes = imageLoaderProvider.usageBytes(),
                        videoCacheBytes = Media3CacheAdmin.sizeBytes(videoCacheDirectory),
                    )
                }
            },
            offlineLookup = { bvid, cid, qn ->
                offlineDownloadsDelegate.value.findCompleted(bvid, cid, qn)?.let { source ->
                    OfflinePlaybackSource(
                        downloadId = source.id,
                        uri = source.uri,
                        mimeType = source.mimeType,
                        durationMs = source.durationMs,
                    )
                }
            },
            networkClassProvider = ::currentNetworkClass,
            cdnProbeRunner = { candidates, context ->
                CdnSpeedTester(network.cdnClient).probeAll(candidates, context)
            },
            cdnProbeCache = cdnProbeCache,
            capabilitiesProvider = ::decoderCapabilities,
        ).also { created -> created.observeClearRequests(applicationScope) }
    }
    val repositories: DataRepositories by repositoriesDelegate

    private val offlineBackendDelegate = lazy {
        Media3DownloadBackend(appContext) { network.cdnClient }
    }
    // 离线下载初始化和索引扫描延迟到首次进入离线页、下载、离线播放或下载服务恢复时触发。
    private val offlineDownloadsDelegate = lazy {
        OfflineDownloadRepository.construct(
            context = appContext,
            backend = offlineBackendDelegate.value,
            settingsRepository = settingsRepository,
            playUrlResolver = { bvid, cid, qn -> repositories.playback.downloadPlayUrl(bvid, cid, qn) },
            scope = applicationScope,
            capabilitiesProvider = ::decoderCapabilities,
        )
    }
    val offlineDownloads: OfflineDownloads by offlineDownloadsDelegate

    private val videoDependenciesDelegate = lazy {
        createVideoDependencies(
            videoRepository = repositories.video,
            playbackRepository = repositories.playback,
            libraryRepository = repositories.library,
            danmakuRepository = repositories.danmaku,
            commentRepository = repositories.comment,
            commentPagerFactory = VideoCommentPagerFactory { scope, oid, sort ->
                CursorVideoCommentPager(
                    repositories.comment.createCommentsPager(
                        scope = scope,
                        oid = oid,
                        sort = when (sort) {
                            VideoCommentSort.Hot -> CommentSort.Hot
                            VideoCommentSort.Latest -> CommentSort.Time
                        },
                    ),
                )
            },
            actionRepository = repositories.action,
            settingsRepository = settingsRepository,
            playerFactory = media3PlayerFactory,
            isLoggedIn = isLoggedIn,
            timelineMarkRepository = repositories.timeline,
            offlineDownloads = offlineDownloads,
        )
    }
    val videoDependencies: VideoDependencies by videoDependenciesDelegate

    private val authRefreshTriggered = AtomicBoolean(false)

    private val startupAuthCoordinator: StartupAuthCoordinator by lazy {
        StartupAuthCoordinator(
            scope = applicationScope,
            loadLocal = {
                val repository = authRepository
                repository.restoreLocal()
                repository.authState.value
            },
            verifyRemote = {
                val repository = authRepository
                repository.restore()
                repository.authState.value
            },
            publish = { state -> authStateBridge.publish(state) },
            onRemoteVerified = { state ->
                if (state is AuthState.LoggedIn) {
                    triggerAuthRefresh(authRepository)
                }
            },
        )
    }

    private val bootstrap = BootstrapCoordinator(
        scope = applicationScope,
        steps = listOf(
            BootstrapStep(name = "settings", maxAttempts = WARM_UP_MAX_ATTEMPTS) {
                val preferences = settingsRepository.preferences.first()
                latestPreferences.value = preferences
                LaunchAppearance.writeThemeState(
                    context = appContext,
                    state = preferences.appearance.toBilumeAppThemeState(),
                )
            },
            BootstrapStep(name = "network", maxAttempts = WARM_UP_MAX_ATTEMPTS) { network },
            BootstrapStep(name = "database", maxAttempts = WARM_UP_MAX_ATTEMPTS) { database },
            BootstrapStep(
                name = "authRepository",
                dependsOn = setOf("network"),
                maxAttempts = WARM_UP_MAX_ATTEMPTS,
            ) { authRepository },
            BootstrapStep(
                name = "repositories",
                dependsOn = setOf("settings", "network", "database"),
                maxAttempts = WARM_UP_MAX_ATTEMPTS,
            ) { repositories },
            BootstrapStep(
                name = "imageLoader",
                dependsOn = setOf("settings", "network"),
                maxAttempts = WARM_UP_MAX_ATTEMPTS,
            ) {
                applyRuntimePreferences(latestPreferences.value)
                imageLoader
            },
            BootstrapStep(
                name = "authLocal",
                dependsOn = setOf("authRepository"),
                maxAttempts = WARM_UP_MAX_ATTEMPTS,
            ) { startupAuthCoordinator.restoreLocal() },
            BootstrapStep(
                name = "authRemote",
                dependsOn = setOf("authLocal"),
            ) { startupAuthCoordinator.startRemoteVerification() },
        ),
    )

    /** True after [warmUp] finished its background construction attempt. */
    val ready: StateFlow<Boolean> = bootstrap.ready

    private var closed = false

    init {
        SingletonImageLoader.setSafe { imageLoaderProvider.get() }
        Media3CdnClientProvider.install { network.cdnClient }
        Media3OfflineMediaSourceProvider.install { media ->
            OfflineMediaSources.create(appContext, media)
        }
        applicationScope.launch {
            try {
                settingsRepository.preferences.collect { preferences ->
                    latestPreferences.value = preferences
                    LaunchAppearance.writeThemeState(
                        context = appContext,
                        state = preferences.appearance.toBilumeAppThemeState(),
                    )
                    applyRuntimePreferences(preferences)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // 设置读取失败时保留默认缓存策略。
            }
        }
    }

    private fun applyRuntimePreferences(preferences: AppPreferences) {
        Media3CacheAdmin.applyStreamingLimit(
            preferences.storage.videoCacheLimitMb.toLong() * ImageLoaderProvider.BYTES_PER_MB,
        )
        imageLoaderProvider.setLimitMb(preferences.storage.imageCacheLimitMb)
    }

    private fun decoderCapabilities(): DecoderCapabilities {
        val capabilities = app.bilume.core.player.media3.DevicePlaybackCapabilities.resolve(appContext)
        return DecoderCapabilities(
            avcHardware = capabilities.avcHardware,
            hevcHardware = capabilities.hevcHardware,
            av1Hardware = capabilities.av1Hardware,
            vp9Hardware = capabilities.vp9Hardware,
            avcDecodeSupported = capabilities.avcDecodeSupported,
            hevcDecodeSupported = capabilities.hevcDecodeSupported,
            vp9DecodeSupported = capabilities.vp9DecodeSupported,
            av1DecodeSupported = capabilities.av1DecodeSupported,
            maxVideoWidth = capabilities.maxVideoWidth,
            maxVideoHeight = capabilities.maxVideoHeight,
            maxVideoBitrate = capabilities.maxVideoBitrate,
            maxVideoFrameRate = capabilities.maxVideoFrameRate,
            hdrSupported = capabilities.hdrSupported,
        )
    }

    private fun currentNetworkClass(): NetworkClass {
        val manager = appContext.getSystemService(ConnectivityManager::class.java)
            ?: return NetworkClass.Unknown
        val network = manager.activeNetwork ?: return NetworkClass.Unknown
        val capabilities = manager.getNetworkCapabilities(network) ?: return NetworkClass.Unknown
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkClass.Wifi
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkClass.Cellular
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkClass.Ethernet
            else -> NetworkClass.Unknown
        }
    }

    /** Starts heavy subsystem warm-up once; safe to call from the main thread. */
    fun warmUp() {
        bootstrap.start()
    }

    private fun triggerAuthRefresh(repository: AuthRepository) {
        if (!authRefreshTriggered.compareAndSet(false, true)) return
        applicationScope.launch {
            try {
                repository.refreshCookieIfNeeded()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Restore already published the cached state; refresh failures stay non-fatal.
            }
        }
    }

    private fun observeLogoutCleanup(repository: AuthRepository) {
        applicationScope.launch {
            repository.authState.collect { state ->
                if (logoutCleanupGate.onState(state)) {
                    withContext(NonCancellable) {
                        logoutCleanupMutex.withLock { repositories.clearForLogout() }
                    }
                }
            }
        }
    }

    private fun handleAuthRequired(error: AppError, expectedEpoch: Long) {
        applicationScope.launch {
            authErrorMutex.withLock {
                val state = authRepository.authState.value
                if (state is AuthState.LoggedIn || state is AuthState.Refreshing) {
                    try {
                        if (authRepository.handleAuthError(error, expectedEpoch)) {
                            // Auth-state observation performs the user-data cleanup.
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Throwable) {
                        // Auth-state observation performs the user-data cleanup.
                    }
                }
            }
        }
    }

    /** Releases process-scoped resources; safe to call more than once. */
    fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
        }
        applicationScope.cancel()
        Media3CdnClientProvider.install(null)
        Media3OfflineMediaSourceProvider.install(null)
        if (imageLoaderProviderDelegate.isInitialized()) imageLoaderProviderDelegate.value.shutdown()
        if (repositoriesDelegate.isInitialized()) repositoriesDelegate.value.close()
        if (networkDelegate.isInitialized()) networkDelegate.value.close()
        if (databaseDelegate.isInitialized()) databaseDelegate.value.close()
    }
}
