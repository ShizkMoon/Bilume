package app.bilume.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.auth.AuthState
import app.bilume.core.common.AppResult
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private const val LIBRARY_LIST_LIMIT = 100

@Composable
fun HistoryScreen(
    libraryRepository: LibraryRepository,
    authState: AuthState,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onOpenVideo: (bvid: String, cid: Long?) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val historyItems by remember(libraryRepository) {
        libraryRepository.observeHistory(LIBRARY_LIST_LIMIT)
    }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var syncing by remember { mutableStateOf(false) }
    val loggedIn = authState is AuthState.LoggedIn
    val refresh: () -> Unit = {
        if (!loggedIn) {
            onLogin()
        } else if (!syncing) {
            scope.launch {
                syncing = true
                try {
                    val result = libraryRepository.syncHistory()
                    if (result is AppResult.Failure) {
                        onShowMessage(result.error.toUiMessage().description)
                    }
                } finally {
                    syncing = false
                }
            }
        }
    }

    LibraryPage(
        title = "历史记录",
        onBack = onBack,
        onRefresh = refresh,
        syncing = syncing,
        modifier = modifier,
    ) {
        when {
            syncing && historyItems.isEmpty() -> StatusPage(
                state = StatusPageState.Loading,
                modifier = Modifier.weight(1f),
            )

            historyItems.isEmpty() -> LibraryEmpty(
                title = "还没有观看记录",
                description = if (loggedIn) "看过的视频会出现在这里" else "登录后同步观看历史",
                loggedIn = loggedIn,
                onLogin = onLogin,
                modifier = Modifier.weight(1f),
            )

            else -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(historyItems, key = { it.bvid }, contentType = { "history" }) { item ->
                    HistoryRow(item = item, onClick = { onOpenVideo(item.bvid, item.cid.takeIf { it > 0L }) })
                }
            }
        }
    }
}

@Composable
fun FavoritesScreen(
    routeMediaId: String?,
    libraryRepository: LibraryRepository,
    authState: AuthState,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onOpenVideo: (bvid: String) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val folders by remember(libraryRepository) {
        libraryRepository.observeFavoriteFolders(LIBRARY_LIST_LIMIT)
    }.collectAsState(initial = emptyList())
    var selectedMediaId by rememberSaveable(routeMediaId) {
        mutableStateOf(routeMediaId)
    }
    val emptyItemsFlow = remember { flowOf(emptyList<FavoriteItem>()) }
    val itemsFlow = remember(libraryRepository, selectedMediaId) {
        selectedMediaId?.let { libraryRepository.observeFavoriteItems(it, LIBRARY_LIST_LIMIT) }
    }
    val favoriteItems by (itemsFlow ?: emptyItemsFlow).collectAsState(initial = emptyList())
    val selectedFolder = folders.firstOrNull { it.mediaId == selectedMediaId }
    val scope = rememberCoroutineScope()
    var syncing by remember { mutableStateOf(false) }
    val loggedIn = authState as? AuthState.LoggedIn
    val refresh: () -> Unit = {
        if (loggedIn == null) {
            onLogin()
        } else if (!syncing) {
            scope.launch {
                syncing = true
                try {
                    val folderKey = selectedMediaId
                    val result: AppResult<*> = if (folderKey == null) {
                        libraryRepository.syncFavoriteFolders(loggedIn.mid)
                    } else {
                        libraryRepository.syncFavoriteItems(folderKey)
                    }
                    if (result is AppResult.Failure) {
                        onShowMessage(result.error.toUiMessage().description)
                    }
                } finally {
                    syncing = false
                }
            }
        }
    }
    val handleBack: () -> Unit = {
        if (routeMediaId == null && selectedMediaId != null) {
            selectedMediaId = null
        } else {
            onBack()
        }
    }

    LibraryPage(
        title = selectedFolder?.title?.takeIf { it.isNotBlank() } ?: "收藏",
        onBack = handleBack,
        onRefresh = refresh,
        syncing = syncing,
        modifier = modifier,
    ) {
        when {
            syncing && selectedMediaId == null && folders.isEmpty() -> StatusPage(
                state = StatusPageState.Loading,
                modifier = Modifier.weight(1f),
            )

            selectedMediaId == null && folders.isEmpty() -> LibraryEmpty(
                title = "还没有收藏夹",
                description = if (loggedIn != null) "收藏视频后会出现在这里" else "登录后同步收藏夹",
                loggedIn = loggedIn != null,
                onLogin = onLogin,
                modifier = Modifier.weight(1f),
            )

            selectedMediaId == null -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(folders, key = { it.mediaId }, contentType = { "favorite_folder" }) { folder ->
                    LibraryRow(
                        title = folder.title.ifBlank { "未命名收藏夹" },
                        subtitle = "${folder.count} 个视频",
                        onClick = { selectedMediaId = folder.mediaId },
                    )
                }
            }

            favoriteItems.isEmpty() -> LibraryEmpty(
                title = "该收藏夹暂无视频",
                description = "切换其他收藏夹，或在视频页添加收藏",
                loggedIn = loggedIn != null,
                onLogin = onLogin,
                modifier = Modifier.weight(1f),
            )

            else -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(favoriteItems, key = { "${it.mediaId}:${it.bvid}" }, contentType = { "favorite_item" }) { item ->
                    LibraryRow(
                        title = item.title.ifBlank { item.bvid },
                        subtitle = item.upName,
                        onClick = { onOpenVideo(item.bvid) },
                    )
                }
            }
        }
    }
}

@Composable
fun WatchLaterScreen(
    libraryRepository: LibraryRepository,
    authState: AuthState,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onOpenVideo: (bvid: String) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val watchLaterItems by remember(libraryRepository) {
        libraryRepository.observeWatchLater(LIBRARY_LIST_LIMIT)
    }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var syncing by remember { mutableStateOf(false) }
    val loggedIn = authState is AuthState.LoggedIn
    val refresh: () -> Unit = {
        if (!loggedIn) {
            onLogin()
        } else if (!syncing) {
            scope.launch {
                syncing = true
                try {
                    val result = libraryRepository.syncWatchLater()
                    if (result is AppResult.Failure) {
                        onShowMessage(result.error.toUiMessage().description)
                    }
                } finally {
                    syncing = false
                }
            }
        }
    }

    LibraryPage(
        title = "稍后再看",
        onBack = onBack,
        onRefresh = refresh,
        syncing = syncing,
        modifier = modifier,
    ) {
        when {
            syncing && watchLaterItems.isEmpty() -> StatusPage(
                state = StatusPageState.Loading,
                modifier = Modifier.weight(1f),
            )

            watchLaterItems.isEmpty() -> LibraryEmpty(
                title = "稍后再看为空",
                description = if (loggedIn) "在视频页选择稍后再看即可添加" else "登录后同步稍后再看",
                loggedIn = loggedIn,
                onLogin = onLogin,
                modifier = Modifier.weight(1f),
            )

            else -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(watchLaterItems, key = { it.bvid }, contentType = { "watch_later" }) { item ->
                    LibraryRow(
                        title = item.title.ifBlank { item.bvid },
                        subtitle = item.upName,
                        progress = if (item.durationMs > 0L) {
                            (item.progressMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                        } else {
                            null
                        },
                        onClick = { onOpenVideo(item.bvid) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryPage(
    title: String,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    syncing: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            BilumeTopAppBar(
                title = title,
                onNavigationClick = onBack,
                navigationContentDescription = "返回",
                actions = {
                    BilumeIconButton(
                        icon = BilumeIcons.Refresh,
                        contentDescription = "刷新",
                        onClick = onRefresh,
                        enabled = !syncing,
                    )
                },
            )
            content()
        }
    }
}

@Composable
private fun LibraryEmpty(
    title: String,
    description: String,
    loggedIn: Boolean,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StatusPage(
        state = StatusPageState.Empty(
            title = title,
            description = description,
            actionLabel = if (loggedIn) null else "登录",
        ),
        modifier = modifier,
        onRetry = if (loggedIn) null else onLogin,
    )
}

@Composable
private fun HistoryRow(
    item: HistoryItem,
    onClick: () -> Unit,
) {
    LibraryRow(
        title = item.title.ifBlank { item.bvid },
        subtitle = item.upName,
        progress = item.progressFraction.takeIf { it > 0f },
        onClick = onClick,
    )
}

@Composable
private fun LibraryRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
) {
    BilumeCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (progress != null) {
            val reduceMotion = rememberReduceMotion()
            val progressModifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
            if (reduceMotion) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = progressModifier,
                )
            } else {
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = progressModifier,
                )
            }
        }
    }
}
