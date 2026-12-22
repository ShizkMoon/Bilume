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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.InputChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.data.danmaku.DanmakuSendPhase
import app.bilume.core.data.danmaku.DanmakuSendState
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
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

private val DANMAKU_SEND_MODES: List<Pair<DanmakuMode, String>> = listOf(
    DanmakuMode.Scroll to "滚动",
    DanmakuMode.Top to "顶部",
    DanmakuMode.Bottom to "底部",
)

/** 弹幕设置 BottomSheet；每次修改立即回调，由 ViewModel 更新配置并持久化。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoDanmakuSettingsSheet(
    prefs: DanmakuPreferences,
    onUpdate: ((DanmakuPreferences) -> DanmakuPreferences) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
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
            DanmakuSwitchRow(
                label = "显示弹幕",
                checked = prefs.enabled,
                onCheckedChange = { value -> onUpdate { it.copy(enabled = value) } },
            )
            DanmakuSwitchRow(
                label = "文字描边",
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
            DanmakuSliderRow(
                label = "最低权重",
                valueText = prefs.minWeight.toString(),
                value = prefs.minWeight.toFloat(),
                range = 0f..10f,
                steps = 9,
                onValueChange = { value -> onUpdate { it.copy(minWeight = value.roundToInt()) } },
            )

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

@Composable
private fun DanmakuSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp),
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
                onCheckedChange = onCheckedChange,
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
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
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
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
                    .semantics { contentDescription = "$label，$valueText" },
            )
        }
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

/** 发送弹幕 BottomSheet；草稿、发送中与失败状态由 ViewModel/仓库保留。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoDanmakuSendSheet(
    cid: Long,
    state: DanmakuSendState,
    isLoggedIn: Boolean,
    onDraftChange: (String, DanmakuMode) -> Unit,
    onClearDraft: () -> Unit,
    onSend: (String, DanmakuMode) -> Unit,
    onDismiss: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 发送弹幕需要输入法，全屏展开避免半屏高度被键盘遮挡输入框。
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var text by rememberSaveable(cid) { mutableStateOf(state.draft?.content.orEmpty()) }
    var mode by rememberSaveable(cid) { mutableStateOf(state.draft?.mode ?: DanmakuMode.Scroll) }
    LaunchedEffect(state.draft?.updatedAtMs) {
        val draft = state.draft
        if (draft != null && text.isEmpty() && draft.content.isNotEmpty()) {
            text = draft.content
            mode = draft.mode
        }
    }
    LaunchedEffect(state.phase) {
        if (state.phase == DanmakuSendPhase.Confirmed) {
            text = ""
        }
    }
    val limit = state.charLimit
    val submitting = state.phase == DanmakuSendPhase.Submitting
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                    text = "发送弹幕",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                BilumeIconButton(
                    icon = BilumeIcons.Close,
                    contentDescription = "关闭发送弹幕",
                    onClick = onDismiss,
                )
            }
            state.draft?.let { draft ->
                if (draft.progressMs > 0) {
                    Text(
                        text = "发送位置 ${formatPlaybackTime(draft.progressMs.toLong())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DANMAKU_SEND_MODES.forEach { (candidate, label) ->
                    ToggleButton(
                        checked = mode == candidate,
                        onCheckedChange = { checked ->
                            if (checked) {
                                mode = candidate
                                onDraftChange(text, candidate)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "弹幕模式：$label" },
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLargeEmphasized,
                        )
                    }
                }
            }
            OutlinedTextField(
                value = text,
                onValueChange = { value ->
                    val limited = if (limit != null && value.length > limit) value.take(limit) else value
                    text = limited
                    onDraftChange(limited, mode)
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !submitting,
                shape = MaterialTheme.shapes.extraLarge,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                placeholder = { Text("发一条弹幕吧") },
                maxLines = 4,
                supportingText = {
                    Text(
                        text = if (limit != null) "${text.length}/$limit" else "${text.length}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
            if (submitting) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "发送中…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val error = state.error
            if (state.phase == DanmakuSendPhase.Failed && error != null) {
                val message = if (error.isLoginRelated()) {
                    "登录后可发送弹幕，草稿已保留"
                } else {
                    "弹幕发送接口暂不可用，草稿已保留"
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (state.phase == DanmakuSendPhase.Cooldown) {
                Text(
                    text = "发送过于频繁，请稍后再试，草稿已保留",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (state.pending.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    state.pending.take(5).forEach { pending ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = when (pending.phase) {
                                    DanmakuSendPhase.Submitting -> "发送中"
                                    DanmakuSendPhase.Confirmed -> "已发送"
                                    else -> "待确认"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = pending.content,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = formatPlaybackTime(pending.progressMs.toLong()),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = {
                        text = ""
                        onClearDraft()
                    },
                    shapes = ButtonDefaults.shapes(),
                    enabled = text.isNotEmpty() && !submitting,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = "清空弹幕草稿" },
                ) {
                    Text(
                        text = "清空草稿",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (!isLoggedIn) {
                    BilumeButton(
                        text = "登录后发送",
                        onClick = onLogin,
                        style = BilumeButtonStyle.Primary,
                        icon = BilumeIcons.AccountCircle,
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                } else {
                    DanmakuSendButton(
                        submitting = submitting,
                        enabled = text.isNotBlank() && !submitting,
                        onClick = { onSend(text, mode) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DanmakuSendButton(
    submitting: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        if (submitting) {
            CircularWavyProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = LocalContentColor.current,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "发送中…",
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        } else {
            BilumeIcon(
                icon = BilumeIcons.Send,
                contentDescription = null,
                size = 18.dp,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "发送",
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        }
    }
}
