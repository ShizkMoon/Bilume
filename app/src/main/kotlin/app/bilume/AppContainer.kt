package app.bilume

import android.content.Context
import app.bilume.core.auth.AuthRepository
import app.bilume.core.auth.AuthState
import app.bilume.core.auth.DefaultAuthRepository
import app.bilume.core.auth.NativeGeetestSolver
import app.bilume.core.common.AppError
import app.bilume.core.data.DataRepositories
import app.bilume.core.data.DataRepositoryFactory
import app.bilume.core.database.BilumeDatabase
import app.bilume.core.database.BilumeDatabaseFactory
import app.bilume.core.datastore.DataStoreSettingsRepository
import app.bilume.core.datastore.EncryptedCookieStore
import app.bilume.core.datastore.EncryptedSessionStore
import app.bilume.core.datastore.EncryptedWbiKeyStore
import app.bilume.core.datastore.SessionManager
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.network.BiliNetwork
import app.bilume.core.network.CommentSort
import app.bilume.core.player.media3.Media3PlayerConfig
import app.bilume.feature.video.CursorVideoCommentPager
import app.bilume.feature.video.Media3VideoPlayerFactory
import app.bilume.feature.video.VideoCommentPagerFactory
import app.bilume.feature.video.VideoCommentSort
import app.bilume.feature.video.VideoDependencies
import app.bilume.feature.video.createVideoDependencies
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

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

    private val cookieStore: EncryptedCookieStore by lazy { EncryptedCookieStore.create(appContext) }
    private val wbiKeyStore: EncryptedWbiKeyStore by lazy { EncryptedWbiKeyStore.create(appContext) }
    private val sessionStore: EncryptedSessionStore by lazy { EncryptedSessionStore.create(appContext) }
    private val sessionManager: SessionManager by lazy { SessionManager(sessionStore, cookieStore) }

    private val networkDelegate = lazy {
        BiliNetwork.create(
            cookieStore = cookieStore,
            wbiKeyStore = wbiKeyStore,
            onAuthRequired = { error -> handleAuthRequired(error) },
        )
    }
    val network: BiliNetwork by networkDelegate

    // Coil reuses the no-cookie CDN OkHttp client instead of allocating a fourth client.
    private val imageLoaderDelegate = lazy {
        createImageLoader(appContext, network.cdnClient.okHttpClient)
    }
    private val imageLoader: ImageLoader by imageLoaderDelegate

    private val authRepositoryDelegate = lazy {
        DefaultAuthRepository(
            api = network.api,
            sessionManager = sessionManager,
            cookieStore = cookieStore,
            geetestSolver = NativeGeetestSolver(),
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
            database = database,
            cookieStore = cookieStore,
            settingsRepository = settingsRepository,
            scope = applicationScope,
            manifestDirectory = File(appContext.cacheDir, Media3PlayerConfig.DEFAULT_MANIFEST_DIRECTORY_NAME),
            isLoggedIn = { authState.value is AuthState.LoggedIn },
            onClearImageCache = {
                withContext(Dispatchers.IO) {
                    if (imageLoaderDelegate.isInitialized()) {
                        imageLoader.memoryCache?.clear()
                        imageLoader.diskCache?.clear()
                    }
                }
            },
        ).also { created -> created.observeClearRequests(applicationScope) }
    }
    val repositories: DataRepositories by repositoriesDelegate

    private val videoDependenciesDelegate = lazy {
        createVideoDependencies(
            videoRepository = repositories.video,
            playbackRepository = repositories.playback,
            libraryRepository = repositories.library,
            danmakuRepository = repositories.danmaku,
            danmakuSendRepository = repositories.danmakuSend,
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
            playerFactory = Media3VideoPlayerFactory(
                context = appContext,
                config = Media3PlayerConfig(),
                cacheDirectory = File(appContext.cacheDir, Media3PlayerConfig.DEFAULT_DIRECTORY_NAME),
            ),
            isLoggedIn = isLoggedIn,
            timelineMarkRepository = repositories.timeline,
        )
    }
    val videoDependencies: VideoDependencies by videoDependenciesDelegate

    private val bootstrap = BootstrapCoordinator(
        scope = applicationScope,
        steps = listOf(
            { settingsRepository },
            { network },
            { authRepository },
            { repositories },
            { imageLoader },
        ),
    )

    /** True after [warmUp] finished its background construction attempt. */
    val ready: StateFlow<Boolean> = bootstrap.ready

    private var closed = false

    init {
        SingletonImageLoader.setSafe { imageLoader }
    }

    /** Starts heavy subsystem warm-up once; safe to call from the main thread. */
    fun warmUp() {
        bootstrap.start()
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

    private fun handleAuthRequired(error: AppError) {
        applicationScope.launch {
            authErrorMutex.withLock {
                if (authRepository.authState.value is AuthState.LoggedIn) {
                    try {
                        authRepository.handleAuthError(error)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Throwable) {
                        // Auth-state observation performs the user-data cleanup.
                    }
                }
            }
        }
    }

    private fun createImageLoader(context: Context, okHttpClient: OkHttpClient): ImageLoader {
        val memoryCache = MemoryCache.Builder()
            .maxSizeBytes(24L * 1024L * 1024L)
            .build()
        val diskCache = DiskCache.Builder()
            .directory(File(context.cacheDir, "image_cache").toOkioPath())
            .maxSizeBytes(96L * 1024L * 1024L)
            .build()
        return ImageLoader.Builder(context)
            .memoryCache(memoryCache)
            .diskCache(diskCache)
            .components { add(OkHttpNetworkFetcherFactory(okHttpClient)) }
            .build()
    }

    /** Releases process-scoped resources; safe to call more than once. */
    fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
        }
        applicationScope.cancel()
        if (repositoriesDelegate.isInitialized()) repositoriesDelegate.value.close()
        if (networkDelegate.isInitialized()) networkDelegate.value.close()
        if (databaseDelegate.isInitialized()) databaseDelegate.value.close()
    }
}
