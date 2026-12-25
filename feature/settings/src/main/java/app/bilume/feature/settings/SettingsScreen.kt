package app.bilume.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.data.CacheUsage
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMediumFlexibleTopAppBar
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.designsystem.rememberSkeletonVisible


/**
 * Public entry point of the settings feature.
 *
 * Collects [SettingsViewModel.uiState], shows [SettingsEffect]s as snackbars, and renders the
 * adaptive settings layout. [onBack] is wired to the top app bar navigation button.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            snackbarHostState.showSnackbar(effect.message())
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.refreshCacheUsage()
    }
    SettingsScreenContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onEvent = viewModel::onEvent,
        onToggle = viewModel::onToggle,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreenContent(
    state: SettingsUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val horizontalPadding = bilumeContentWidthClass(currentBilumeContentWidth).horizontalPadding
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                BilumeMediumFlexibleTopAppBar(
                    title = "设置",
                    onNavigationClick = onBack,
                    scrollBehavior = scrollBehavior,
                )
                val preferences = state.preferences
                when {
                    state.loadError -> BilumeStateMessage(
                        state = BilumeState.Error(
                            title = "无法读取设置",
                            description = "读取本机设置时出错，请重试。",
                            icon = BilumeIcons.Warning,
                            canRetry = true,
                        ),
                        onRetry = { onEvent(SettingsEvent.RetryLoad) },
                    )

                    preferences == null -> SettingsLoadingSkeleton(horizontalPadding = horizontalPadding)

                    else -> SettingsSingleColumn(
                        preferences = preferences,
                        revision = state.revision,
                        cacheUsage = state.cacheUsage,
                        horizontalPadding = horizontalPadding,
                        onEvent = onEvent,
                        onToggle = onToggle,
                        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                    )
                }
            }
            BilumeSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = horizontalPadding, vertical = BilumeSpacing.ListItemGap),
            )
        }
    }
}

@Composable
private fun SettingsSingleColumn(
    preferences: AppPreferences,
    revision: Long,
    cacheUsage: CacheUsage?,
    horizontalPadding: Dp,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = modifier
                .widthIn(max = BilumeWidthTokens.Reading)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = BilumeSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.SectionGap),
        ) {
            SettingsSection.entries.forEach { section ->
                item(key = section.name, contentType = "section") {
                    Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
                        SettingsSectionTitle(
                            text = section.title,
                            leadingIcon = section.icon,
                        )
                        SettingsSectionContent(
                            section = section,
                            preferences = preferences,
                            revision = revision,
                            cacheUsage = cacheUsage,
                            onEvent = onEvent,
                            onToggle = onToggle,
                        )
                    }
                }
            }
            item(key = "bottom_spacer", contentType = "spacer") {
                Spacer(modifier = Modifier.height(BilumeSpacing.SectionGap))
            }
        }
    }
}

@Composable
private fun SettingsLoadingSkeleton(horizontalPadding: Dp) {
    val skeletonVisible = rememberSkeletonVisible(loading = true)
    if (!skeletonVisible) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics(mergeDescendants = true) { contentDescription = "正在读取设置" },
        )
        return
    }
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.Reading)
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = BilumeSpacing.CardPadding)
                .semantics(mergeDescendants = true) { contentDescription = "正在读取设置" },
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            repeat(3) { groupIndex ->
                Spacer(modifier = Modifier.height(BilumeSpacing.CompactGap))
                BilumeSkeleton(
                    modifier = Modifier
                        .fillMaxWidth(0.35f)
                        .height(20.dp),
                )
                repeat(2) {
                    BilumeSkeleton(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp),
                    )
                }
                if (groupIndex < 2) {
                    Spacer(modifier = Modifier.height(BilumeSpacing.ListItemGap))
                }
            }
        }
    }
}

private fun SettingsEffect.message(): String = when (this) {
    SettingsEffect.SaveFailed -> "保存失败，已恢复为上次保存的值"
    SettingsEffect.OperationFailed -> "操作失败，请重试"
    SettingsEffect.ResetCompleted -> "已重置为默认设置"
    is SettingsEffect.CacheCleared -> "已${target.label()}"
    is SettingsEffect.CacheClearFailed -> "${target.label()}失败，请重试"
}

@Preview(name = "设置 Compact", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun SettingsCompactPreview() {
    SettingsPreview(widthClass = BilumeWidthClass.Compact)
}

@Preview(name = "设置 Expanded", widthDp = 1280, heightDp = 800, showBackground = true)
@Composable
private fun SettingsExpandedPreview() {
    SettingsPreview(widthClass = BilumeWidthClass.Expanded)
}

@Composable
private fun SettingsPreview(widthClass: BilumeWidthClass) {
    BilumeTheme {
        CompositionLocalProvider(LocalBilumeWidthClass provides widthClass) {
            SettingsScreenContent(
                state = SettingsUiState(preferences = AppPreferences(), revision = 1L),
                snackbarHostState = remember { SnackbarHostState() },
                onBack = {},
                onEvent = {},
                onToggle = {},
            )
        }
    }
}
