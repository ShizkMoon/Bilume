package app.bilume.feature.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumePaneSheet
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.datastore.DanmakuPreferences
import app.bilume.core.datastore.DanmakuType
import kotlin.math.roundToInt

private val DANMAKU_TYPE_LABELS: List<Pair<DanmakuType, String>> = listOf(
    DanmakuType.Scroll to "滚动",
    DanmakuType.Top to "顶部",
    DanmakuType.Bottom to "底部",
    DanmakuType.Reverse to "逆向",
    DanmakuType.Advanced to "高级",
    DanmakuType.Code to "代码",
    DanmakuType.Bas to "BAS",
)

private val DANMAKU_COLOR_PRESETS: List<Pair<String, Int>> = listOf(
    "白色" to 0xFFFFFF,
    "红色" to 0xFE0302,
    "橙色" to 0xFF7204,
    "黄色" to 0xFFD302,
    "绿色" to 0x00CD00,
    "蓝色" to 0x4266BE,
    "紫色" to 0x894BF8,
    "粉色" to 0xFF6EA5,
)

/** 弹幕设置面板；每次修改立即回调，由 ViewModel 更新配置并持久化。 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoDanmakuSettingsSheet(
    prefs: DanmakuPreferences,
    onUpdate: ((DanmakuPreferences) -> DanmakuPreferences) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isWide: Boolean = false,
) {
    BilumePaneSheet(
        isWide = isWide,
        onDismissRequest = onDismiss,
        modifier = modifier,
        requiresFullExpansion = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "弹幕设置",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                BilumeIconButton(
                    icon = BilumeIcons.Close,
                    contentDescription = "关闭弹幕设置",
                    onClick = onDismiss,
                )
            }
            DanmakuSettingsGroup(title = "显示") {
                DanmakuSwitchRow(
                    label = "显示弹幕",
                    checked = prefs.enabled,
                    onCheckedChange = { value -> onUpdate { it.copy(enabled = value) } },
                )
                DanmakuSwitchRow(
                    label = "文字阴影",
                    checked = prefs.shadow,
                    onCheckedChange = { value -> onUpdate { it.copy(shadow = value) } },
                )
                DanmakuSliderRow(
                    label = "不透明度",
                    valueText = "${(prefs.opacity * 100).roundToInt()}%",
                    value = prefs.opacity,
                    range = 0.2f..1f,
                    onValueChange = { value -> onUpdate { it.copy(opacity = value) } },
                )
                DanmakuSliderRow(
                    label = "字号",
                    valueText = "${(prefs.fontScale * 100).roundToInt()}%",
                    value = prefs.fontScale,
                    range = 0.75f..1.5f,
                    onValueChange = { value -> onUpdate { it.copy(fontScale = value) } },
                )
                DanmakuSliderRow(
                    label = "速度",
                    valueText = "${(prefs.speed * 100).roundToInt()}%",
                    value = prefs.speed,
                    range = 0.5f..1.5f,
                    onValueChange = { value -> onUpdate { it.copy(speed = value) } },
                )
                DanmakuSliderRow(
                    label = "显示区域",
                    valueText = "${(prefs.areaFraction * 100).roundToInt()}%",
                    value = prefs.areaFraction,
                    range = 0.25f..1f,
                    onValueChange = { value -> onUpdate { it.copy(areaFraction = value) } },
                )
            }
            DanmakuSettingsGroup(title = "过滤") {
                DanmakuSliderRow(
                    label = "最低权重",
                    valueText = prefs.minWeight.toString(),
                    value = prefs.minWeight.toFloat(),
                    range = 0f..10f,
                    steps = 9,
                    onValueChange = { value -> onUpdate { it.copy(minWeight = value.roundToInt()) } },
                )
            }

            DanmakuSettingsGroup(title = "屏蔽") {
                Text(
                    text = "屏蔽类型",
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DANMAKU_TYPE_LABELS.forEach { (type, label) ->
                        val blocked = type in prefs.blockedTypes
                        ToggleButton(
                            checked = blocked,
                            onCheckedChange = { checked ->
                                if (checked != blocked) {
                                    onUpdate { current ->
                                        current.copy(
                                            blockedTypes = if (blocked) {
                                                current.blockedTypes - type
                                            } else {
                                                current.blockedTypes + type
                                            },
                                        )
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .bilumeFocusBorder(MaterialTheme.shapes.medium)
                                .semantics {
                                    contentDescription = if (blocked) "取消屏蔽$label 弹幕" else "屏蔽$label 弹幕"
                                },
                        ) {
                            Text(text = label, style = MaterialTheme.typography.labelLargeEmphasized)
                        }
                    }
                }

                Text(
                    text = "屏蔽颜色",
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DANMAKU_COLOR_PRESETS.forEach { (name, rgb) ->
                        val blocked = rgb in prefs.blockedColors
                        ToggleButton(
                            checked = blocked,
                            onCheckedChange = { checked ->
                                if (checked != blocked) {
                                    onUpdate { current ->
                                        current.copy(
                                            blockedColors = if (blocked) {
                                                current.blockedColors - rgb
                                            } else {
                                                current.blockedColors + rgb
                                            },
                                        )
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .bilumeFocusBorder(MaterialTheme.shapes.medium)
                                .semantics {
                                    contentDescription = if (blocked) "取消屏蔽$name 弹幕" else "屏蔽$name 弹幕"
                                },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(Color(rgb))
                                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(text = name, style = MaterialTheme.typography.labelLargeEmphasized)
                        }
                    }
                }

                DanmakuListEditor(
                    title = "屏蔽关键词",
                    items = prefs.blockedKeywords,
                    placeholder = "输入关键词",
                    maxCount = 100,
                    validate = { it.isNotBlank() },
                    errorMessage = "关键词不能为空",
                    onAdd = { value -> onUpdate { it.copy(blockedKeywords = it.blockedKeywords + value) } },
                    onRemove = { value -> onUpdate { it.copy(blockedKeywords = it.blockedKeywords - value) } },
                )

                DanmakuListEditor(
                    title = "屏蔽正则",
                    items = prefs.blockedRegex,
                    placeholder = "输入正则表达式",
                    maxCount = 20,
                    validate = { value ->
                        value.isNotBlank() && value.length <= 64 && runCatching { Regex(value) }.isSuccess
                    },
                    errorMessage = "正则表达式无效或过长",
                    onAdd = { value -> onUpdate { it.copy(blockedRegex = it.blockedRegex + value) } },
                    onRemove = { value -> onUpdate { it.copy(blockedRegex = it.blockedRegex - value) } },
                )
            }
        }
    }
}

@Composable
private fun DanmakuSettingsGroup(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun DanmakuSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .bilumeFocusBorder(MaterialTheme.shapes.medium)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun DanmakuSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    steps: Int = 0,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            modifier = Modifier
                .fillMaxWidth()
                .bilumeFocusBorder(MaterialTheme.shapes.small)
                .semantics { contentDescription = "$label，$valueText" },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DanmakuListEditor(
    title: String,
    items: List<String>,
    placeholder: String,
    maxCount: Int,
    validate: (String) -> Boolean,
    errorMessage: String,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    fun submit() {
        val value = input.trim()
        if (!validate(value)) {
            error = errorMessage
            return
        }
        if (items.size >= maxCount) {
            error = "最多添加 $maxCount 条"
            return
        }
        if (value !in items) {
            onAdd(value)
        }
        input = ""
        error = null
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    error = null
                },
                modifier = Modifier.weight(1f),
                singleLine = true,
                isError = error != null,
                shape = MaterialTheme.shapes.extraLarge,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                placeholder = { Text(placeholder) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                supportingText = error?.let { message -> { Text(message) } },
            )
            BilumeButton(
                text = "添加",
                onClick = { submit() },
                enabled = input.isNotBlank(),
                style = BilumeButtonStyle.Secondary,
                icon = BilumeIcons.Add,
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
        if (items.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items.forEach { item ->
                    InputChip(
                        selected = false,
                        onClick = { onRemove(item) },
                        label = { Text(text = item, style = MaterialTheme.typography.labelLargeEmphasized) },
                        trailingIcon = {
                            BilumeIcon(
                                icon = BilumeIcons.Close,
                                contentDescription = null,
                                size = 16.dp,
                            )
                        },
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "移除屏蔽项 $item" },
                    )
                }
            }
        }
    }
}

