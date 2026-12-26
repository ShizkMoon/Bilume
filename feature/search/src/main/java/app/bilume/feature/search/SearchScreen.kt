@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.bilume.feature.search

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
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
import app.bilume.core.common.formatCount
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeInlineStateMessage
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.designsystem.rememberSkeletonVisible
import app.bilume.core.ui.LevelBadge
import app.bilume.core.ui.SkeletonGrid
import app.bilume.core.ui.UserAvatar
import app.bilume.core.ui.VideoCard
import app.bilume.core.ui.VideoCardLayout
import app.bilume.core.ui.videoCardBoundsKey
import app.bilume.core.ui.toBilumeState
import kotlinx.coroutines.flow.distinctUntilChanged

private const val SearchFieldHint: String = "搜索视频、UP 主"

/** Leading icons shared by search rows; tests assert suggestions never resemble history. */
internal val SearchDirectLeadingIcon = BilumeIcons.Search
internal val SearchSuggestionLeadingIcon = BilumeIcons.Search
internal val SearchHistoryLeadingIcon = BilumeIcons.History

private val SearchRowContentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)

/**
 * Card frame shared by history, suggestion, direct search and user rows.
 *
 * Clickable [BilumeCard] owns the card shape, press scale and the single 2dp focus border that
 * follows that shape, so rows must not add another focus border. The inner row keeps the 48dp
 * touch target without inflating single-line row density.
 */
@Composable
private fun SearchRowCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable RowScope.() -> Unit,
) {
    BilumeCard(
        onClick = onClick,
        modifier = modifier
            .semantics { role = Role.Button }
            .fillMaxWidth(),
        color = color,
        shape = MaterialTheme.shapes.large,
        contentPadding = SearchRowContentPadding,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BilumeSpacing.TouchTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
            content = content,
        )
    }
}

/** Result grid columns follow the home width ladder; the user tab stays a single reading column. */
internal fun searchResultColumns(widthClass: BilumeWidthClass, userResults: Boolean): Int {
    if (userResults) return 1
    return when (widthClass) {
        BilumeWidthClass.Compact -> 1
        BilumeWidthClass.Medium -> 2
        BilumeWidthClass.Expanded -> 3
        BilumeWidthClass.Large -> 4
        BilumeWidthClass.XL -> 5
    }
}

/**
 * 搜索页公开入口。
 *
 * 收集 [SearchViewModel.uiState]（不做 composition 内 Flow 读取），自动聚焦搜索框，
 * 处理 IME/返回键，按内容宽度类在五档宽度上重排。初始关键词通过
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
    val imeVisible = remember { mutableStateOf(false) }
    val handleBack: () -> Unit = {
        if (imeVisible.value) {
            focusManager.clearFocus()
            keyboard?.hide()
        } else {
            onBack()
        }
    }

    // 仅在软键盘可见时拦截返回键；键盘收起后交给导航处理，避免在 Predictive Back 下无条件拦截。
    PredictiveBackHandler(enabled = imeVisible.value) { progress ->
        progress.collect { }
        focusManager.clearFocus()
        keyboard?.hide()
    }

    SearchScreenContent(
        state = state,
        focusRequester = focusRequester,
        onBack = handleBack,
        onBrowseHome = onBack,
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
        onImeVisibleChanged = { visible ->
            if (imeVisible.value != visible) imeVisible.value = visible
        },
    )
}

@Composable
internal fun SearchScreenContent(
    state: SearchUiState,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onBrowseHome: () -> Unit,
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
    onImeVisibleChanged: (Boolean) -> Unit = {},
) {
    val horizontalPadding = bilumeContentWidthClass(currentBilumeContentWidth).horizontalPadding
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val focusSearchField: () -> Unit = {
        focusRequester.requestFocus()
        keyboard?.show()
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            SearchTopBar(
                state = state,
                focusRequester = focusRequester,
                onQueryChange = onQueryChange,
                onSearch = onSearch,
                onClearQuery = onClearQuery,
                onBack = onBack,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .onSizeChanged { onImeVisibleChanged(imeInsets.getBottom(density) > 0) },
        ) {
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
                        onEditQuery = focusSearchField,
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
                        onBrowseClick = onBrowseHome,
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
private fun SearchTopBar(
    state: SearchUiState,
    focusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClearQuery: () -> Unit,
    onBack: () -> Unit,
) {
    var touchFocusRequested by rememberSaveable { mutableStateOf(false) }
    val inputMode = LocalInputModeManager.current.inputMode
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(inputMode) {
        if (!touchFocusRequested && inputMode != InputMode.Keyboard) {
            withFrameNanos { }
            try {
                focusRequester.requestFocus()
                keyboard?.show()
                touchFocusRequested = true
            } catch (_: IllegalStateException) {
                // The field left composition before the first frame; nothing to focus.
            }
        }
    }
    TopAppBar(
        navigationIcon = {
            BilumeIconButton(
                icon = BilumeIcons.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
            )
        },
        title = {
            TextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .widthIn(max = BilumeWidthTokens.SearchFieldMax)
                    .fillMaxWidth()
                    .bilumeInitialFocus(
                        focusRequester = focusRequester,
                        enabled = !touchFocusRequested,
                    ),
                placeholder = {
                    Text(
                        text = SearchFieldHint,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    BilumeIcon(
                        icon = BilumeIcons.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = if (state.query.isNotEmpty()) {
                    {
                        BilumeIconButton(
                            icon = BilumeIcons.Close,
                            contentDescription = "清除搜索内容",
                            onClick = onClearQuery,
                        )
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    )
}

@Composable
private fun SearchHistory(
    state: SearchUiState,
    horizontalPadding: Dp,
    onBrowseClick: () -> Unit,
    onHistoryClick: (String) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onRequestClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.history.isEmpty()) {
        BilumeStateMessage(
            state = BilumeState.Empty(
                title = "暂无搜索历史",
                description = "可以先去首页逛逛，或直接搜索视频和 UP 主",
                icon = BilumeIcons.History,
                actionLabel = "去逛逛",
            ),
            onRetry = onBrowseClick,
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
                .widthIn(max = BilumeWidthTokens.Reading)
                .fillMaxSize(),
            contentPadding = PaddingValues(vertical = BilumeSpacing.CompactGap),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = onRequestClearHistory) {
                        Text(text = "清空", style = MaterialTheme.typography.labelLargeEmphasized)
                    }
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
    SearchRowCard(
        onClick = onClick,
        modifier = modifier.testTag("search-history-row:$query"),
    ) {
        BilumeIcon(
            icon = SearchHistoryLeadingIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
                .widthIn(max = BilumeWidthTokens.Reading)
                .fillMaxSize(),
            contentPadding = PaddingValues(vertical = BilumeSpacing.CompactGap),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
        ) {
            item(key = "suggestion-direct") {
                SearchRowCard(
                    onClick = onSearch,
                    modifier = Modifier.testTag("search-direct-row"),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    BilumeIcon(
                        icon = SearchDirectLeadingIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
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
            if (state.suggestions.isNotEmpty()) {
                item(key = "suggestion-header") {
                    Text(
                        text = "搜索建议",
                        modifier = Modifier.padding(
                            top = BilumeSpacing.CompactGap,
                            start = BilumeSpacing.FineGap,
                        ),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(
                    items = state.suggestions,
                    key = { suggestion -> "suggestion:$suggestion" },
                    contentType = { "suggestion" },
                ) { suggestion ->
                    SearchRowCard(
                        onClick = { onSuggestionClick(suggestion) },
                        modifier = Modifier.testTag("search-suggestion-row:$suggestion"),
                    ) {
                        BilumeIcon(
                            icon = SearchSuggestionLeadingIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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

@Composable
private fun SearchResults(
    state: SearchUiState,
    horizontalPadding: Dp,
    onEditQuery: () -> Unit,
    onTabSelected: (SearchTab) -> Unit,
    onListScrolled: (Int) -> Unit,
    onRetry: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onVideoClick: (String) -> Unit,
    onUserClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val widthClass = bilumeContentWidthClass(currentBilumeContentWidth)
    val isUserTab = state.selectedTab == SearchTab.User
    val columns = searchResultColumns(widthClass = widthClass, userResults = isUserTab)
    val maxWidth = if (isUserTab) BilumeWidthTokens.Reading else BilumeWidthTokens.List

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
                state.isInitialLoading -> SearchResultsSkeleton(
                    columns = columns,
                    userResults = isUserTab,
                    maxWidth = maxWidth,
                    horizontalPadding = horizontalPadding,
                    modifier = Modifier.fillMaxSize(),
                )

                initialError != null -> BilumeStateMessage(
                    state = initialError.toBilumeState(),
                    modifier = Modifier.fillMaxSize(),
                    onRetry = onRetry,
                )

                state.isEmpty -> BilumeStateMessage(
                    state = BilumeState.Empty(
                        title = "没有找到相关结果",
                        description = emptyDescription(state.selectedTab),
                        actionLabel = "修改关键词",
                    ),
                    onRetry = onEditQuery,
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
        contentPadding = PaddingValues(
            horizontal = horizontalPadding,
            vertical = BilumeSpacing.ListItemGap,
        ),
        horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        if (bannerError != null) {
            item(
                key = "error-banner",
                contentType = "error_banner",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                BilumeInlineStateMessage(
                    state = bannerError.toBilumeState(),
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
                    sharedBoundsKey = videoCardBoundsKey(item.card.id),
                )

                is SearchResultItem.User -> Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    UserRow(
                        item = item,
                        onClick = { onUserClick(item.mid) },
                        modifier = Modifier
                            .widthIn(max = BilumeWidthTokens.Reading)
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
private fun SearchResultsSkeleton(
    columns: Int,
    userResults: Boolean,
    maxWidth: Dp,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val visible = rememberSkeletonVisible(loading = true)
    val semanticsModifier = if (visible) {
        Modifier.semantics { contentDescription = "正在加载搜索结果" }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .then(semanticsModifier)
            .graphicsLayer { alpha = if (visible) 1f else 0f },
        contentAlignment = Alignment.TopCenter,
    ) {
        if (userResults) {
            Column(
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = BilumeSpacing.CompactGap),
            ) {
                repeat(5) {
                    UserRowSkeleton()
                }
            }
        } else {
            SkeletonGrid(
                columns = columns,
                rows = if (columns == 1) 6 else 3,
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = BilumeSpacing.ListItemGap),
            )
        }
    }
}

@Composable
private fun UserRowSkeleton() {
    BilumeCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        contentPadding = SearchRowContentPadding,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BilumeSpacing.TouchTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            BilumeSkeleton(
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
            ) {
                BilumeSkeleton(
                    modifier = Modifier
                        .width(160.dp)
                        .height(14.dp),
                    shape = MaterialTheme.shapes.small,
                )
                BilumeSkeleton(
                    modifier = Modifier
                        .width(96.dp)
                        .height(10.dp),
                    shape = MaterialTheme.shapes.small,
                )
            }
        }
    }
}

@Composable
private fun UserRow(
    item: SearchResultItem.User,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SearchRowCard(
        onClick = onClick,
        modifier = modifier.testTag("search-user-row:${item.mid}"),
    ) {
        UserAvatar(
            url = item.avatarUrl,
            name = item.name,
            size = 48.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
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
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val metaStyle = MaterialTheme.typography.labelMedium
                Text(
                    text = "${formatCount(item.fanCount.toLong())}粉丝",
                    style = metaStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (item.videoCount > 0) {
                    Text(
                        text = "${formatCount(item.videoCount.toLong())}投稿",
                        style = metaStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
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
            BilumeLoading(
                modifier = Modifier.semantics { contentDescription = "正在加载更多" },
            )
        }

        state.loadMoreError != null -> BilumeInlineStateMessage(
            state = state.loadMoreError.toBilumeState(),
            onRetry = onRetryLoadMore,
            modifier = Modifier.fillMaxWidth(),
        )

        state.end && state.results.isNotEmpty() -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BilumeSpacing.TouchTarget),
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


private fun emptyDescription(tab: SearchTab): String = when (tab) {
    SearchTab.All -> "换一个关键词试试"
    SearchTab.Video -> "没有找到相关视频，换一个关键词试试"
    SearchTab.User -> "没有找到相关用户，换一个关键词试试"
}
