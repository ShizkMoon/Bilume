package app.bilume.feature.bangumi

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.AnimeRule
import app.bilume.core.data.anime.DandanplaySourceConfigSummary
import app.bilume.core.data.anime.EmbySourceConfigSummary
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.designsystem.currentBilumeWidthClass

private val RulesContentMaxWidth = 840.dp
private val RulesSheetMaxWidth = 640.dp

private enum class SourceClearTarget {
    EMBY,
    DANDANPLAY,
}

/**
 * 番剧源与弹幕：Emby 自建源、弹弹play 弹幕凭证与 Kazumi 规则的统一管理页。
 *
 * 凭证输入以密码方式遮挡且只在输入态短暂保存，保存成功后立即清空；页面对错误给出 Snackbar
 * 或字段下方提示，所有凭证仅在本机加密存储。
 *
 * @param repository 番剧仓库。
 * @param onBack 返回上一页。
 * @param modifier 页面布局修饰符。
 * @param viewModel 配置页状态持有者；默认按仓库创建。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimeRulesScreen(
    repository: AnimeRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AnimeRulesViewModel = viewModel(factory = AnimeRulesViewModel.factory(repository)),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingClear by remember { mutableStateOf<SourceClearTarget?>(null) }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            BilumeTopAppBar(
                title = "番剧源与弹幕",
                onNavigationClick = onBack,
                navigationContentDescription = "返回",
                actions = {
                    BilumeIconButton(
                        icon = BilumeIcons.Add,
                        contentDescription = "导入规则",
                        onClick = viewModel::openImport,
                    )
                },
            )
        },
        snackbarHost = { BilumeSnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        val widthClass = currentBilumeWidthClass
        val horizontalPadding = widthClass.horizontalPadding
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = RulesContentMaxWidth)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .imePadding(),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item(key = "emby_section") {
                    EmbySourceSection(
                        state = state,
                        horizontalPadding = horizontalPadding,
                        onBaseUrlChange = viewModel::onEmbyBaseUrlChange,
                        onApiKeyChange = viewModel::onEmbyApiKeyChange,
                        onToggleApiKeyVisible = viewModel::toggleEmbyApiKeyVisible,
                        onSave = viewModel::saveEmby,
                        onClear = { pendingClear = SourceClearTarget.EMBY },
                    )
                }
                item(key = "emby_divider") {
                    SectionDivider(horizontalPadding)
                }
                item(key = "dandanplay_section") {
                    DandanplaySection(
                        state = state,
                        horizontalPadding = horizontalPadding,
                        onAppIdChange = viewModel::onDandanplayAppIdChange,
                        onAppSecretChange = viewModel::onDandanplayAppSecretChange,
                        onToggleSecretVisible = viewModel::toggleDandanplaySecretVisible,
                        onSave = viewModel::saveDandanplay,
                        onToggleEnabled = viewModel::setDandanplayEnabled,
                        onClear = { pendingClear = SourceClearTarget.DANDANPLAY },
                    )
                }
                item(key = "dandanplay_divider") {
                    SectionDivider(horizontalPadding)
                }
                item(key = "rules_header") {
                    RulesSectionHeader(
                        horizontalPadding = horizontalPadding,
                        onOpenImport = viewModel::openImport,
                    )
                }
                if (state.rules.isEmpty()) {
                    item(key = "rules_empty") {
                        RulesEmptyInline(
                            horizontalPadding = horizontalPadding,
                            onOpenImport = viewModel::openImport,
                        )
                    }
                } else {
                    itemsIndexed(state.rules, key = { _, rule -> rule.id }) { index, rule ->
                        RuleItem(
                            rule = rule,
                            onToggle = { enabled -> viewModel.toggleRule(rule, enabled) },
                            onDelete = { viewModel.deleteRule(rule) },
                            modifier = Modifier.padding(horizontal = horizontalPadding),
                        )
                        if (index < state.rules.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = horizontalPadding),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.importSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::closeImport,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            ImportRuleSheet(
                input = state.input,
                importing = state.importing,
                inputError = state.inputError,
                onInputChange = viewModel::onInputChange,
                onCancel = viewModel::closeImport,
                onConfirm = viewModel::confirmImport,
            )
        }
    }

    pendingClear?.let { target ->
        ClearSourceDialog(
            target = target,
            clearing = when (target) {
                SourceClearTarget.EMBY -> state.embyClearing
                SourceClearTarget.DANDANPLAY -> state.dandanplayClearing
            },
            onDismiss = { pendingClear = null },
            onConfirm = {
                pendingClear = null
                when (target) {
                    SourceClearTarget.EMBY -> viewModel.clearEmby()
                    SourceClearTarget.DANDANPLAY -> viewModel.clearDandanplay()
                }
            },
        )
    }
}

@Composable
private fun SectionDivider(horizontalPadding: androidx.compose.ui.unit.Dp) {
    HorizontalDivider(
        modifier = Modifier.padding(
            horizontal = horizontalPadding,
            vertical = BilumeSpacing.SectionGap,
        ),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
    )
}

@Composable
private fun SectionTitle(
    title: String,
    description: String,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmbySourceSection(
    state: AnimeRulesUiState,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onBaseUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleApiKeyVisible: () -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        SectionTitle(
            title = "Emby 自建源",
            description = "连接自建 Emby 媒体库，在番剧首页直接浏览与播放。凭证仅本机加密保存。",
            horizontalPadding = horizontalPadding,
        )
        val config = state.embyConfig
        if (config != null && config.configured) {
            EmbyConfigSummary(
                config = config,
                clearing = state.embyClearing,
                horizontalPadding = horizontalPadding,
                onClear = onClear,
            )
        } else {
            Column(
                modifier = Modifier.padding(horizontal = horizontalPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = state.embyBaseUrl,
                    onValueChange = onBaseUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.embySaving,
                    singleLine = true,
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://emby.example.com") },
                    isError = state.embyError != null,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                )
                SecretTextField(
                    value = state.embyApiKey,
                    onValueChange = onApiKeyChange,
                    label = "API Key",
                    placeholder = "输入 Emby API Key",
                    visible = state.embyApiKeyVisible,
                    onToggleVisible = onToggleApiKeyVisible,
                    enabled = !state.embySaving,
                    isError = state.embyError != null,
                )
                if (state.embyError != null) {
                    Text(
                        text = state.embyError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                BilumeButton(
                    text = if (state.embySaving) "正在测试连接…" else "保存",
                    onClick = onSave,
                    enabled = !state.embySaving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun EmbyConfigSummary(
    config: EmbySourceConfigSummary,
    clearing: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = config.serverName.trim().ifBlank { "Emby 服务器" },
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (config.userName.isNotBlank()) {
            Text(
                text = "用户 ${config.userName.trim()}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = config.baseUrl,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        BilumeButton(
            text = if (clearing) "正在清除…" else "清除",
            onClick = onClear,
            enabled = !clearing,
            style = BilumeButtonStyle.Destructive,
        )
    }
}

@Composable
private fun DandanplaySection(
    state: AnimeRulesUiState,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onAppIdChange: (String) -> Unit,
    onAppSecretChange: (String) -> Unit,
    onToggleSecretVisible: () -> Unit,
    onSave: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onClear: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        SectionTitle(
            title = "弹弹play 弹幕",
            description = "优先使用弹弹play 弹幕；未配置或请求失败时自动回退 B 站弹幕。" +
                "前往 dev.dandanplay.com 申请凭证，仅本机加密保存。",
            horizontalPadding = horizontalPadding,
        )
        val config = state.dandanplayConfig
        if (config != null && config.configured) {
            DandanplayConfigSummary(
                config = config,
                toggling = state.dandanplayToggling,
                clearing = state.dandanplayClearing,
                horizontalPadding = horizontalPadding,
                onToggleEnabled = onToggleEnabled,
                onClear = onClear,
            )
        } else {
            Column(
                modifier = Modifier.padding(horizontal = horizontalPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = state.dandanplayAppId,
                    onValueChange = onAppIdChange,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.dandanplaySaving,
                    singleLine = true,
                    label = { Text("AppId") },
                    isError = state.dandanplayError != null,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                SecretTextField(
                    value = state.dandanplayAppSecret,
                    onValueChange = onAppSecretChange,
                    label = "AppSecret",
                    placeholder = "输入弹弹play AppSecret",
                    visible = state.dandanplaySecretVisible,
                    onToggleVisible = onToggleSecretVisible,
                    enabled = !state.dandanplaySaving,
                    isError = state.dandanplayError != null,
                )
                if (state.dandanplayError != null) {
                    Text(
                        text = state.dandanplayError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                BilumeButton(
                    text = if (state.dandanplaySaving) "正在保存…" else "保存并启用",
                    onClick = onSave,
                    enabled = !state.dandanplaySaving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DandanplayConfigSummary(
    config: DandanplaySourceConfigSummary,
    toggling: Boolean,
    clearing: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onToggleEnabled: (Boolean) -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "AppId ${config.appId.trim()}",
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "AppSecret 仅本机加密保存，不在界面显示。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "使用弹弹play 弹幕",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (config.enabled) "匹配时优先使用弹弹play" else "已停用，使用 B 站弹幕匹配",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = config.enabled,
                onCheckedChange = onToggleEnabled,
                enabled = !toggling,
                modifier = Modifier.semantics { contentDescription = "启用弹弹play 弹幕" },
            )
        }
        BilumeButton(
            text = if (clearing) "正在清除…" else "清除",
            onClick = onClear,
            enabled = !clearing,
            style = BilumeButtonStyle.Destructive,
        )
    }
}

@Composable
private fun SecretTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    enabled: Boolean,
    isError: Boolean,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        isError = isError,
        shape = RoundedCornerShape(12.dp),
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
        ),
        trailingIcon = {
            BilumeIconButton(
                icon = BilumeIcons.Visibility,
                contentDescription = if (visible) "隐藏 $label" else "显示 $label",
                onClick = onToggleVisible,
                enabled = enabled,
            )
        },
    )
}

@Composable
private fun RulesSectionHeader(
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onOpenImport: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Kazumi 规则",
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "导入 Kazumi 规则后，可在番剧详情选择片源。规则由第三方站点维护。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onOpenImport) {
            Text("导入规则")
        }
    }
}

@Composable
private fun RulesEmptyInline(
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onOpenImport: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            BilumeIcon(
                icon = BilumeIcons.Tune,
                contentDescription = null,
                size = 28.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "还没有播放源规则",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "支持规则链接或 JSON 文本",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BilumeButton(
            text = "导入规则",
            onClick = onOpenImport,
            modifier = Modifier.widthIn(min = 160.dp),
        )
    }
}

@Composable
private fun ClearSourceDialog(
    target: SourceClearTarget,
    clearing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val title: String
    val body: String
    when (target) {
        SourceClearTarget.EMBY -> {
            title = "清除 Emby 配置？"
            body = "清除后需重新填写服务器地址与 API Key。"
        }

        SourceClearTarget.DANDANPLAY -> {
            title = "清除弹弹play 配置？"
            body = "清除后弹幕匹配将回退到 B 站弹幕。"
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !clearing,
            ) {
                Text(
                    text = "清除",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !clearing,
            ) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun RuleItem(
    rule: AnimeRule,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .alpha(if (rule.enabled) 1f else 0.55f)
                .padding(vertical = 8.dp),
        ) {
            Text(
                text = rule.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildList {
                if (rule.version.isNotBlank()) add("v${rule.version.trim()}")
                if (rule.author.isNotBlank()) add(rule.author.trim())
            }.joinToString(" ")
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = rule.enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.semantics {
                contentDescription = "启用 ${rule.name}"
            },
        )
        BilumeIconButton(
            icon = BilumeIcons.Delete,
            contentDescription = "删除规则",
            onClick = onDelete,
        )
    }
}

@Composable
private fun ImportRuleSheet(
    input: String,
    importing: Boolean,
    inputError: String?,
    onInputChange: (String) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = RulesSheetMaxWidth)
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(top = 4.dp, bottom = 32.dp),
        ) {
            Text(
                text = "导入规则",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "粘贴 Kazumi 规则链接或 JSON，导入后即可在详情页选源。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                modifier = Modifier.fillMaxWidth(),
                enabled = !importing,
                label = { Text("规则链接或 JSON") },
                placeholder = { Text("https://... 或粘贴 { ... }") },
                isError = inputError != null,
                supportingText = inputError?.let { error ->
                    {
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                minLines = 4,
                maxLines = 8,
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onCancel,
                    enabled = !importing,
                ) {
                    Text("取消")
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onConfirm,
                    enabled = !importing,
                ) {
                    if (importing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("导入中")
                    } else {
                        Text("导入")
                    }
                }
            }
        }
    }
}
