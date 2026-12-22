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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val logoutCleanupMutex = Mutex()
    private val authErrorMutex = Mutex()
    private val logoutCleanupGate = AuthCleanupGate()

    val settingsRepository: SettingsRepository = DataStoreSettingsRepository.create(appContext)

    private val cookieStore = EncryptedCookieStore.create(appContext)
    private val wbiKeyStore = EncryptedWbiKeyStore.create(appContext)
    private val sessionStore = EncryptedSessionStore.create(appContext)
    private val sessionManager = SessionManager(sessionStore, cookieStore)

    private val imageLoader: ImageLoader = createImageLoader(appContext)

    val network: BiliNetwork = BiliNetwork.create(
        cookieStore = cookieStore,
        wbiKeyStore = wbiKeyStore,
        onAuthRequired = { error -> handleAuthRequired(error) },
    )

    val authRepository: AuthRepository = DefaultAuthRepository(
        api = network.api,
        sessionManager = sessionManager,
        cookieStore = cookieStore,
        geetestSolver = NativeGeetestSolver(),
    )

    val database: BilumeDatabase = BilumeDatabaseFactory.create(appContext)

    val repositories: DataRepositories = DataRepositoryFactory.create(
        api = network.api,
        database = database,
        cookieStore = cookieStore,
        settingsRepository = settingsRepository,
        scope = applicationScope,
        manifestDirectory = File(appContext.cacheDir, Media3PlayerConfig.DEFAULT_MANIFEST_DIRECTORY_NAME),
        isLoggedIn = { authRepository.authState.value is AuthState.LoggedIn },
        onClearImageCache = {
            withContext(Dispatchers.IO) {
                imageLoader.memoryCache?.clear()
                imageLoader.diskCache?.clear()
            }
        },
    )

    val isLoggedIn: StateFlow<Boolean> = authRepository.authState
        .map { state -> state is AuthState.LoggedIn }
        .stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = authRepository.authState.value is AuthState.LoggedIn,
        )

    val videoDependencies: VideoDependencies = createVideoDependencies(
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

    private var closed = false

    init {
        SingletonImageLoader.setSafe { imageLoader }
        repositories.observeClearRequests(applicationScope)
        observeLogoutCleanup()
    }

    private fun observeLogoutCleanup() {
        applicationScope.launch {
            authRepository.authState.collect { state ->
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

    private fun createImageLoader(context: Context): ImageLoader {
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
            .components { add(OkHttpNetworkFetcherFactory()) }
            .build()
    }

    /** Releases process-scoped resources; safe to call more than once. */
    fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
        }
        applicationScope.cancel()
        repositories.close()
        network.close()
        database.close()
    }
}
