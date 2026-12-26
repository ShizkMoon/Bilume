package app.bilume

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.bilume.core.auth.AuthState
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.navigation.AnimeEmbyPlayerRoute
import app.bilume.core.navigation.AnimePlayerRoute
import app.bilume.core.navigation.BilumeRoute
import app.bilume.core.navigation.NavigationDestination
import app.bilume.core.navigation.VideoRoute
import app.bilume.core.navigation.navigate
import app.bilume.core.navigation.switchRoot
import app.bilume.navigation.BilumeNavDisplay
import app.bilume.navigation.DeepLinkEntry
import app.bilume.navigation.ShortLinkScreen
import app.bilume.navigation.rememberBilumeBackStack
import app.bilume.shell.AppPaneModeState
import app.bilume.shell.AppScaffold
import app.bilume.shell.LocalAppPaneModeState
import app.bilume.shell.rememberAppPaneModeState
import app.bilume.shell.shouldShowNavigationChrome
import app.bilume.theme.BilumeAppTheme
import app.bilume.theme.BilumeAppThemeState
import app.bilume.theme.LaunchFrameLatch
import app.bilume.theme.themeStateFlow
import kotlinx.coroutines.launch

/** 计算导航壳层所需的返回栈快照。 */
internal data class ShellBackStackSnapshot(
    val size: Int,
    val route: BilumeRoute?,
)

internal enum class BilumeRootStage {
    Bootstrap,
    Ready,
}

/** BilumeApp 根部状态：启动壳层与正式界面切换时共用同一主题和首帧锁。 */
internal class BilumeRootState {
    val launchFrame = LaunchFrameLatch()

    fun stage(ready: Boolean): BilumeRootStage =
        if (ready) BilumeRootStage.Ready else BilumeRootStage.Bootstrap
}

internal fun isFullBleedBilumeRoute(route: BilumeRoute?): Boolean =
    route is VideoRoute || route is AnimePlayerRoute || route is AnimeEmbyPlayerRoute

internal fun shellContentFullBleed(snapshot: ShellBackStackSnapshot): Boolean =
    isFullBleedBilumeRoute(snapshot.route)

internal fun shellChromeVisible(
    snapshot: ShellBackStackSnapshot,
    hasPendingShortLink: Boolean,
): Boolean = !isFullBleedBilumeRoute(snapshot.route) &&
    shouldShowNavigationChrome(
        backStackSize = snapshot.size,
        hasPendingShortLink = hasPendingShortLink,
    )

/**
 * Root of the Bilume app shell.
 *
 * Owns the theme, the persistent back stack, and the adaptive navigation shell. Feature screens
 * are provided by the application-level [container]. The unread count feeds the Messages badge
 * and hides at 0.
 *
 * [deepLinkEventId] increments when [MainActivity.onNewIntent] delivers a new link to an
 * existing activity. Incrementing it applies [deepLink] to the current back stack instead of
 * rebuilding the initial stack.
 *
 * Until [AppContainer.ready] flips true, only a minimal launch shell is composed. No heavy
 * container property is read before the background warm-up finishes, so the first frame never
 * blocks on DataStore, Room, network, encrypted stores or Coil construction.
 */
@Composable
fun BilumeApp(
    container: AppContainer,
    deepLink: DeepLinkEntry = DeepLinkEntry.None,
    deepLinkEventId: Long = 0L,
    playbackNotificationRationale: Boolean = false,
    onConfirmPlaybackNotification: () -> Unit = {},
    onDismissPlaybackNotification: () -> Unit = {},
    themeState: BilumeAppThemeState? = null,
    paneModeState: AppPaneModeState = rememberAppPaneModeState(),
) {
    val ready by container.ready.collectAsStateWithLifecycle()
    val launchThemeState = themeState ?: container.initialThemeState
    val resolvedThemeState = if (ready) {
        val settingsRepository = container.settingsRepository
        val storedThemeState by remember(settingsRepository) {
            settingsRepository.themeStateFlow()
        }.collectAsStateWithLifecycle(initialValue = launchThemeState)
        themeState ?: storedThemeState
    } else {
        launchThemeState
    }
    // 根部状态挂在 ready 分支之上，切换启动壳层与正式界面时不重建主题和首帧淡入。
    val rootState = remember { BilumeRootState() }
    BilumeAppTheme(state = resolvedThemeState, launchFrame = rootState.launchFrame) {
        when (rootState.stage(ready)) {
            BilumeRootStage.Ready -> BilumeReadyApp(
                container = container,
                deepLink = deepLink,
                deepLinkEventId = deepLinkEventId,
                playbackNotificationRationale = playbackNotificationRationale,
                onConfirmPlaybackNotification = onConfirmPlaybackNotification,
                onDismissPlaybackNotification = onDismissPlaybackNotification,
                paneModeState = paneModeState,
            )

            BilumeRootStage.Bootstrap -> BilumeBootstrapShell()
        }
    }
}

@Composable
private fun BilumeBootstrapShell() {
    val loadingLabel = stringResource(R.string.bootstrap_loading)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = loadingLabel },
        contentAlignment = Alignment.Center,
    ) {
        BilumeLoading(modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun BilumeReadyApp(
    container: AppContainer,
    deepLink: DeepLinkEntry,
    deepLinkEventId: Long,
    playbackNotificationRationale: Boolean,
    onConfirmPlaybackNotification: () -> Unit,
    onDismissPlaybackNotification: () -> Unit,
    paneModeState: AppPaneModeState,
) {
    val authState by container.authState.collectAsStateWithLifecycle()
    val loggedIn by container.isLoggedIn.collectAsStateWithLifecycle()
    val unreadMessages by container.repositories.message.unreadCount.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(loggedIn, lifecycleOwner) {
        val messageRepository = container.repositories.message
        if (!loggedIn) {
            messageRepository.resetUnread()
            return@LaunchedEffect
        }
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            messageRepository.refreshUnread()
        }
    }

    val initialStack = remember { deepLink.initialStack() }
    val backStack = rememberBilumeBackStack(initialStack)
    var pendingShortLink by rememberSaveable {
        mutableStateOf((deepLink as? DeepLinkEntry.ShortLink)?.code)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = remember(coroutineScope, snackbarHostState) {
        { message ->
            coroutineScope.launch { snackbarHostState.showSnackbar(message) }
        }
    }

    LaunchedEffect(deepLinkEventId) {
        if (deepLinkEventId == 0L) return@LaunchedEffect
        when (val entry = deepLink) {
            DeepLinkEntry.None -> Unit
            is DeepLinkEntry.ShortLink -> {
                pendingShortLink = entry.code
            }
            is DeepLinkEntry.Route -> {
                pendingShortLink = null
                entry.stack.forEach { route -> backStack.navigate(route) }
            }
        }
    }
    val selectedDestination = NavigationDestination.fromRoute(
        backStack.firstOrNull() as? BilumeRoute,
    ) ?: NavigationDestination.DEFAULT
    val currentShellSnapshot = ShellBackStackSnapshot(
        size = backStack.size,
        route = backStack.lastOrNull() as? BilumeRoute,
    )
    CompositionLocalProvider(LocalAppPaneModeState provides paneModeState) {
        AppScaffold(
            selectedDestination = selectedDestination,
            onSelectDestination = { destination ->
                pendingShortLink = null
                backStack.switchRoot(destination)
            },
            snackbarHostState = snackbarHostState,
            unreadMessages = unreadMessages,
            showNavigationChrome = shellChromeVisible(
                snapshot = currentShellSnapshot,
                hasPendingShortLink = pendingShortLink != null,
            ),
            fullBleedContent = shellContentFullBleed(currentShellSnapshot),
        ) {
            val shortLinkCode = pendingShortLink
            PredictiveBackHandler(enabled = shortLinkCode != null) { progress ->
                // The gesture can be cancelled mid-way: the flow only completes when the
                // user commits the back gesture, so the overlay stays unless it completes.
                progress.collect { }
                pendingShortLink = null
            }
            Box(modifier = Modifier.fillMaxSize()) {
                if (shortLinkCode != null) {
                    ShortLinkScreen(
                        container = container,
                        code = shortLinkCode,
                        onBack = { pendingShortLink = null },
                        onOpenRoute = { route ->
                            pendingShortLink = null
                            backStack.navigate(route)
                        },
                    )
                } else {
                    BilumeNavDisplay(
                        backStack = backStack,
                        container = container,
                        authState = authState,
                        onShowMessage = showMessage,
                        unreadMessages = unreadMessages,
                    )
                }
            }
        }
    }
    if (playbackNotificationRationale) {
        PlaybackNotificationRationaleDialog(
            onConfirm = onConfirmPlaybackNotification,
            onDismiss = onDismissPlaybackNotification,
        )
    }
}

@Composable
private fun PlaybackNotificationRationaleDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = {
            Text(
                text = "开启播放通知",
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
        },
        text = {
            Text(
                text = "用于显示播放控制与进度；开启后可在通知栏暂停、继续或切换视频。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            BilumeButton(
                text = "开启",
                onClick = onConfirm,
                style = BilumeButtonStyle.Primary,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            ) {
                Text(
                    text = "暂不",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        },
    )
}
