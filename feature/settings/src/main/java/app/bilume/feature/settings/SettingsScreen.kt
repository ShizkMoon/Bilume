package app.bilume.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.designsystem.BilumeIcon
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
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.designsystem.rememberSkeletonVisible


private const val MAX_READING_WIDTH_DP = 720

private val TWO_PANE_WIDTH_CLASSES = setOf(
    BilumeWidthClass.Expanded,
    BilumeWidthClass.Large,
    BilumeWidthClass.XL,
)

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
    SettingsScreenContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onEvent = viewModel::onEvent,
        onToggle = viewModel::onToggle,
        modifier = modifier,
    )
}

@Composable
internal fun SettingsScreenContent(
    state: SettingsUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val widthClass = currentBilumeWidthClass
    val horizontalPadding = widthClass.horizontalPadding
    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                BilumeMediumFlexibleTopAppBar(
                    title = "设置",
                    onNavigationClick = onBack,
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

                    widthClass in TWO_PANE_WIDTH_CLASSES -> SettingsTwoPane(
                        preferences = preferences,
                        revision = state.revision,
                        horizontalPadding = horizontalPadding,
                        onEvent = onEvent,
                        onToggle = onToggle,
                    )

                    else -> SettingsSingleColumn(
                        preferences = preferences,
                        revision = state.revision,
                        horizontalPadding = horizontalPadding,
                        onEvent = onEvent,
                        onToggle = onToggle,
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
    horizontalPadding: Dp,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = MAX_READING_WIDTH_DP.dp)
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
private fun SettingsTwoPane(
    preferences: AppPreferences,
    revision: Long,
    horizontalPadding: Dp,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedName by rememberSaveable { mutableStateOf(SettingsSection.Appearance.name) }
    val selectedSection = SettingsSection.entries.firstOrNull { it.name == selectedName }
        ?: SettingsSection.Appearance
    val firstItemFocus = remember { FocusRequester() }
    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(end = horizontalPadding),
    ) {
        NavigationRail(
            modifier = Modifier.fillMaxHeight(),
            containerColor = Color.Transparent,
        ) {
            Spacer(Modifier.height(BilumeSpacing.ListItemGap))
            SettingsSection.entries.forEachIndexed { index, section ->
                NavigationRailItem(
                    selected = section == selectedSection,
                    onClick = { selectedName = section.name },
                    icon = {
                        BilumeIcon(icon = section.icon, contentDescription = null)
                    },
                    label = {
                        Text(
                            text = section.title,
                            style = MaterialTheme.typography.labelMediumEmphasized,
                        )
                    },
                    modifier = if (index == 0) {
                        Modifier.bilumeInitialFocus(firstItemFocus)
                    } else {
                        Modifier
                    },
                )
            }
        }
        Spacer(Modifier.width(BilumeSpacing.SectionGap))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(top = BilumeSpacing.CardPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = MAX_READING_WIDTH_DP.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(bottom = BilumeSpacing.SectionGap),
            ) {
                item(key = "title-${selectedSection.name}", contentType = "section_title") {
                    SettingsSectionTitle(
                        text = selectedSection.title,
                        leadingIcon = selectedSection.icon,
                        modifier = Modifier.padding(bottom = BilumeSpacing.CompactGap),
                    )
                }
                item(key = selectedSection.name, contentType = "section") {
                    SettingsSectionContent(
                        section = selectedSection,
                        preferences = preferences,
                        revision = revision,
                        onEvent = onEvent,
                        onToggle = onToggle,
                    )
                }
                item(key = "end_spacer", contentType = "spacer") {
                    Spacer(Modifier.height(BilumeSpacing.SectionGap))
                }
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
    Column(
        modifier = Modifier
            .fillMaxSize()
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
