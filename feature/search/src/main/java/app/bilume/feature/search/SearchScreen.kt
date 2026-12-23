package app.bilume.feature.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.common.AppError
import app.bilume.core.common.formatCount
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.ui.LevelBadge
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UserAvatar
import app.bilume.core.ui.VideoCard
import app.bilume.core.ui.VideoCardLayout
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.flow.distinctUntilChanged

private val SearchFieldMaxWidth: Dp = 720.dp
private val ResultsMaxWidth: Dp = 1280.dp
private val ReadingMaxWidth: Dp = 720.dp
private val SearchFieldHeight: Dp = 56.dp
private val SearchFieldFocusedHorizontalPadding: Dp = 12.dp
private val SearchFieldUnfocusedHorizontalPadding: Dp = 24.dp
private val SearchFieldIconGap: Dp = 12.dp
private val UserRowMinHeight: Dp = 72.dp
private const val SearchFieldLabel: String = "搜索"

/**
 * 搜索页公开入口。
 *
 * 收集 [SearchViewModel.uiState]（不做 composition 内 Flow 读取），自动聚焦搜索框，
 * 处理 IME/返回键，按 [LocalBilumeWidthClass] 在五档宽度上重排。初始关键词通过
 * `SearchViewModel.factory(repository, initialQuery)` 传入。
 *
 * @param onBack 返回上一页；软键盘可见时返回键先收起键盘。
 * @param onVideoClick 点击视频结果，参数为 bvid。
 * @param onUserClick 点击用户结果，参数为 mid。
 */
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onBack: () -> Unit,
    onVideoClick: (String) -> Unit,
    onUserClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var autoFocused by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!autoFocused) {
            focusRequester.requestFocus()
            keyboard?.show()
            autoFocused = true
        }
    }

    BackHandler {
        if (imeVisible) {
            focusManager.clearFocus()
            keyboard?.hide()
        } else {
            onBack()
        }
    }

    SearchScreenContent(
        state = state,
        focusRequester = focusRequester,
        onBack = onBack,
        onQueryChange = viewModel::onQueryChange,
        onSearch = {
            viewModel.onSearch()
            focusManager.clearFocus()
            keyboard?.hide()
        },
        onClearQuery = {
            viewModel.onClearQuery()
            focusRequester.requestFocus()
            keyboard?.show()
        },
        onHistoryClick = viewModel::onHistoryClick,
        onDeleteHistory = viewModel::onDeleteHistory,
        onRequestClearHistory = viewModel::onRequestClearHistory,
        onDismissClearHistory = viewModel::onDismissClearHistory,
        onConfirmClearHistory = viewModel::onConfirmClearHistory,
        onTabSelected = viewModel::onTabSelected,
        onListScrolled = viewModel::onListScrolled,
        onRetry = viewModel::onRetry,
        onRetryLoadMore = viewModel::onRetryLoadMore,
        onVideoClick = onVideoClick,
        onUserClick = onUserClick,
        modifier = modifier,
    )
}

@Composable
internal fun SearchScreenContent(
    state: SearchUiState,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClearQuery: () -> Unit,
    onHistoryClick: (String) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onRequestClearHistory: () -> Unit,
    onDismissClearHistory: () -> Unit,
    onConfirmClearHistory: () -> Unit,
    onTabSelected: (SearchTab) -> Unit,
    onListScrolled: (Int) -> Unit,
    onRetry: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onVideoClick: (String) -> Unit,
    onUserClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val horizontalPadding = currentBilumeWidthClass.horizontalPadding
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                SearchField(
                    state = state,
                    focusRequester = focusRequester,
                    onQueryChange = onQueryChange,
                    onSearch = onSearch,
                    onClearQuery = onClearQuery,
                    onBack = onBack,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.TopCenter,
            ) {
                when {
                    state.showingResults -> SearchResults(
                        state = state,
                        horizontalPadding = horizontalPadding,
                        onTabSelected = onTabSelected,
                        onListScrolled = onListScrolled,
                        onRetry = onRetry,
                        onRetryLoadMore = onRetryLoadMore,
                        onVideoClick = onVideoClick,
                        onUserClick = onUserClick,
                        modifier = Modifier.fillMaxSize(),
                    )

                    state.showHistory -> SearchHistory(
                        state = state,
                        horizontalPadding = horizontalPadding,
                        onHistoryClick = onHistoryClick,
                        onDeleteHistory = onDeleteHistory,
                        onRequestClearHistory = onRequestClearHistory,
                        modifier = Modifier.fillMaxSize(),
                    )

                    else -> SearchSuggestions(
                        state = state,
                        horizontalPadding = horizontalPadding,
                        onSuggestionClick = onHistoryClick,
                        onSearch = onSearch,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
    if (state.showClearHistoryDialog) {
        ClearHistoryDialog(
            onConfirm = onConfirmClearHistory,
            onDismiss = onDismissClearHistory,
        )
    }
}

@Composable
private fun SearchField(
    state: SearchUiState,
    focusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClearQuery: () -> Unit,
    onBack: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val fieldPadding = if (focused) {
        SearchFieldFocusedHorizontalPadding
    } else {
        SearchFieldUnfocusedHorizontalPadding
    }
    Row(
        modifier = Modifier
            .widthIn(max = SearchFieldMaxWidth)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BilumeIconButton(
            icon = BilumeIcons.ArrowBack,
            contentDescription = "返回",
            onClick = onBack,
        )
        Spacer(Modifier.width(4.dp))
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(SearchFieldHeight),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = fieldPadding,
                        end = if (state.query.isNotEmpty()) 0.dp else fieldPadding,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BilumeIcon(
                    icon = BilumeIcons.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(SearchFieldIconGap))
                BasicTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .focusRequester(focusRequester)
                        .onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = SearchFieldLabel },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (state.query.isEmpty()) {
                                Text(
                                    text = SearchFieldLabel,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                if (state.query.isNotEmpty()) {
                    BilumeIconButton(
                        icon = BilumeIcons.Close,
                        contentDescription = "清除搜索内容",
                        onClick = onClearQuery,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchHistory(
    state: SearchUiState,
    horizontalPadding: Dp,
    onHistoryClick: (String) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onRequestClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.history.isEmpty()) {
        StatusPage(
            state = StatusPageState.Empty(
                title = "暂无搜索历史",
                description = "搜索视频或用户后，记录会显示在这里",
                icon = BilumeIcons.History,
            ),
            modifier = modifier,
        )
        return
    }
    Box(
        modifier = modifier.padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = ReadingMaxWidth)
                .fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "history-header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = BilumeSpacing.TouchTarget),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "搜索历史",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BilumeButton(
                        text = "清空",
                        onClick = onRequestClearHistory,
                        style = BilumeButtonStyle.Secondary,
                    )
                }
            }
            items(
                items = state.history,
                key = { query -> "history:$query" },
                contentType = { "history" },
            ) { query ->
                HistoryRow(
                    query = query,
                    onClick = { onHistoryClick(query) },
                    onDelete = { onDeleteHistory(query) },
                )
            }
        }
    }
}

@Composable
private fun HistoryRow(
    query: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BilumeCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = PaddingValues(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BilumeIcon(
                icon = BilumeIcons.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = query,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BilumeIconButton(
                icon = BilumeIcons.Delete,
                contentDescription = "删除历史记录：$query",
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun SearchSuggestions(
    state: SearchUiState,
    horizontalPadding: Dp,
    onSuggestionClick: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trimmedQuery = state.query.trim()
    Box(
        modifier = modifier.padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = ReadingMaxWidth)
                .fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "suggestion-direct") {
                BilumeCard(
                    onClick = onSearch,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.largeIncreased,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = BilumeSpacing.TouchTarget),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BilumeIcon(
                            icon = BilumeIcons.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "搜索“$trimmedQuery”",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (state.suggestions.isNotEmpty()) {
                item(key = "suggestion-header") {
                    Text(
                        text = "历史记录",
                        modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(
                    items = state.suggestions,
                    key = { suggestion -> "suggestion:$suggestion" },
                    contentType = { "suggestion" },
                ) { suggestion ->
                    BilumeCard(
                        onClick = { onSuggestionClick(suggestion) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.largeIncreased,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = BilumeSpacing.TouchTarget),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BilumeIcon(
                                icon = BilumeIcons.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(12.dp))
                            HighlightedText(
                                text = suggestion,
                                keyword = trimmedQuery,
                                style = MaterialTheme.typography.titleMediumEmphasized,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResults(
    state: SearchUiState,
    horizontalPadding: Dp,
    onTabSelected: (SearchTab) -> Unit,
    onListScrolled: (Int) -> Unit,
    onRetry: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onVideoClick: (String) -> Unit,
    onUserClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val widthClass = LocalBilumeWidthClass.current
    val baseColumns = when (widthClass) {
        BilumeWidthClass.Compact -> 1
        BilumeWidthClass.Medium -> 2
        BilumeWidthClass.Expanded, BilumeWidthClass.Large, BilumeWidthClass.XL -> 3
    }
    val isUserTab = state.selectedTab == SearchTab.User
    val columns = if (isUserTab) 1 else baseColumns
    val maxWidth = if (isUserTab) ReadingMaxWidth else ResultsMaxWidth

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            PrimaryTabRow(
                selectedTabIndex = state.selectedTab.ordinal,
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth(),
            ) {
                SearchTab.entries.forEach { tab ->
                    val selected = state.selectedTab == tab
                    Tab(
                        selected = selected,
                        onClick = { onTabSelected(tab) },
                        modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                        text = {
                            Text(
                                text = tab.label,
                                style = if (selected) {
                                    MaterialTheme.typography.titleSmallEmphasized
                                } else {
                                    MaterialTheme.typography.titleSmall
                                },
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                            )
                        },
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f),
            contentAlignment = Alignment.TopCenter,
        ) {
            val initialError = state.initialError
            when {
                state.isInitialLoading -> StatusPage(
                    state = StatusPageState.Loading,
                    modifier = Modifier.fillMaxSize(),
                )

                initialError != null -> StatusPage(
                    state = initialError.toStatusPageState(),
                    modifier = Modifier.fillMaxSize(),
                    onRetry = onRetry,
                )

                state.isEmpty -> StatusPage(
                    state = StatusPageState.Empty(
                        title = "没有找到相关结果",
                        description = emptyDescription(state.selectedTab),
                    ),
                    modifier = Modifier.fillMaxSize(),
                )

                else -> SearchResultGrid(
                    state = state,
                    columns = columns,
                    maxWidth = maxWidth,
                    horizontalPadding = horizontalPadding,
                    onListScrolled = onListScrolled,
                    onRetry = onRetry,
                    onRetryLoadMore = onRetryLoadMore,
                    onVideoClick = onVideoClick,
                    onUserClick = onUserClick,
                )
            }
        }
    }
}

@Composable
private fun SearchResultGrid(
    state: SearchUiState,
    columns: Int,
    maxWidth: Dp,
    horizontalPadding: Dp,
    onListScrolled: (Int) -> Unit,
    onRetry: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onVideoClick: (String) -> Unit,
    onUserClick: (Long) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val bannerError = state.refreshError?.takeIf { state.results.isNotEmpty() }
    val headerCount = if (bannerError != null) 1 else 0
    val resultCount = state.results.size
    val latestHeaderCount by rememberUpdatedState(headerCount)
    val latestResultCount by rememberUpdatedState(resultCount)

    LaunchedEffect(state.selectedTab, state.submittedQuery) {
        gridState.scrollToItem(0)
    }
    LaunchedEffect(gridState) {
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (visible < latestHeaderCount || latestResultCount == 0) {
                -1
            } else {
                (visible - latestHeaderCount).coerceAtMost(latestResultCount - 1)
            }
        }
            .distinctUntilChanged()
            .collect { index -> if (index >= 0) onListScrolled(index) }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        modifier = Modifier
            .widthIn(max = maxWidth)
            .fillMaxSize(),
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        if (bannerError != null) {
            item(
                key = "error-banner",
                contentType = "error_banner",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                ErrorBanner(
                    error = bannerError,
                    onRetry = onRetry,
                )
            }
        }
        items(
            items = state.results,
            key = { item -> item.key },
            span = { item ->
                if (item is SearchResultItem.Video && columns > 1) {
                    GridItemSpan(1)
                } else {
                    GridItemSpan(maxLineSpan)
                }
            },
            contentType = { item ->
                when (item) {
                    is SearchResultItem.Video -> "video"
                    is SearchResultItem.User -> "user"
                }
            },
        ) { item ->
            when (item) {
                is SearchResultItem.Video -> VideoCard(
                    data = item.card,
                    onClick = onVideoClick,
                    layout = if (columns == 1) VideoCardLayout.List else VideoCardLayout.Grid,
                )

                is SearchResultItem.User -> Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    UserRow(
                        item = item,
                        onClick = { onUserClick(item.mid) },
                        modifier = Modifier
                            .widthIn(max = ReadingMaxWidth)
                            .fillMaxWidth(),
                    )
                }
            }
        }
        item(
            key = "results-footer",
            span = { GridItemSpan(maxLineSpan) },
        ) {
            ResultsFooter(
                state = state,
                onRetryLoadMore = onRetryLoadMore,
            )
        }
    }
}

@Composable
private fun UserRow(
    item: SearchResultItem.User,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BilumeCard(
        onClick = onClick,
        modifier = modifier.heightIn(min = UserRowMinHeight),
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(
                url = item.avatarUrl,
                name = item.name,
                size = 48.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HighlightedText(
                        text = item.name,
                        keyword = item.keyword,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (item.level > 0) {
                        Spacer(Modifier.width(6.dp))
                        LevelBadge(level = item.level)
                    }
                }
                if (item.sign.isNotBlank()) {
                    HighlightedText(
                        text = item.sign,
                        keyword = item.keyword,
                        style = MaterialTheme.typography.labelMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    text = userMeta(item),
                    modifier = Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.labelMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun userMeta(item: SearchResultItem.User): String {
    val fans = "${formatCount(item.fanCount.toLong())}粉丝"
    return if (item.videoCount > 0) {
        "$fans · ${formatCount(item.videoCount.toLong())}投稿"
    } else {
        fans
    }
}

@Composable
private fun ResultsFooter(
    state: SearchUiState,
    onRetryLoadMore: () -> Unit,
) {
    when {
        state.isLoadingMore -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            contentAlignment = Alignment.Center,
        ) {
            BilumeLoading()
        }

        state.loadMoreError != null -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "加载更多失败",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            BilumeButton(
                text = "重试",
                onClick = onRetryLoadMore,
                style = BilumeButtonStyle.Secondary,
            )
        }

        state.end && state.results.isNotEmpty() -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "没有更多了",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        else -> Spacer(Modifier.height(0.dp))
    }
}

@Composable
private fun ErrorBanner(
    error: AppError,
    onRetry: () -> Unit,
) {
    val message = error.toUiMessage()
    BilumeCard(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${message.title}，${message.description}",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (message.canRetry) {
                Spacer(Modifier.width(8.dp))
                BilumeButton(
                    text = "重试",
                    onClick = onRetry,
                    style = BilumeButtonStyle.Secondary,
                )
            }
        }
    }
}

@Composable
private fun HighlightedText(
    text: String,
    keyword: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    val highlightColor = MaterialTheme.colorScheme.primary
    val annotated: AnnotatedString = remember(text, keyword, highlightColor) {
        buildAnnotatedString {
            highlightSegments(text, keyword).forEach { segment ->
                if (segment.highlighted) {
                    withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.SemiBold)) {
                        append(segment.text)
                    }
                } else {
                    append(segment.text)
                }
            }
        }
    }
    Text(
        text = annotated,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ClearHistoryDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    SearchDialog(
        onDismissRequest = onDismiss,
        title = "清空搜索历史",
        text = "将删除全部搜索记录，此操作无法撤销。",
        confirmLabel = "清空",
        onConfirm = onConfirm,
        dismissLabel = "取消",
        onDismiss = onDismiss,
    )
}

/** 搜索模块对话框封装：统一 extraLarge 形状、surfaceContainerHigh 容器与强调字阶。 */
@Composable
private fun SearchDialog(
    onDismissRequest: () -> Unit,
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
        },
        text = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            BilumeButton(
                text = confirmLabel,
                onClick = onConfirm,
                style = BilumeButtonStyle.Destructive,
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = dismissLabel, style = MaterialTheme.typography.labelLargeEmphasized)
            }
        },
    )
}

private fun AppError.toStatusPageState(): StatusPageState {
    val message = toUiMessage()
    return if (this == AppError.NetworkUnavailable) {
        StatusPageState.Offline(
            title = message.title,
            description = message.description,
            canRetry = message.canRetry,
        )
    } else {
        StatusPageState.Error(
            title = message.title,
            description = message.description,
            canRetry = message.canRetry,
        )
    }
}

private fun emptyDescription(tab: SearchTab): String = when (tab) {
    SearchTab.All -> "换一个关键词试试"
    SearchTab.Video -> "没有找到相关视频，换一个关键词试试"
    SearchTab.User -> "没有找到相关用户，换一个关键词试试"
}
