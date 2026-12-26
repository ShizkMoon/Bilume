package app.bilume.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.bilumeFocusBorder

@Composable
internal fun SettingsGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    BilumeCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(BilumeSpacing.FineGap),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

@Composable
internal fun SettingsSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
) {
    Row(
        modifier = modifier.padding(horizontal = BilumeSpacing.FineGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        if (leadingIcon != null) {
            Surface(
                modifier = Modifier.size(32.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    BilumeIcon(icon = leadingIcon, contentDescription = null, size = 18.dp)
                }
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun SettingsGroupLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = BilumeSpacing.FineGap),
    )
}

/** Minimum height of every settings row. */
private val SettingsRowMinHeight = 56.dp

/** Horizontal padding of every settings row. */
private val SettingsRowHorizontalPadding = 12.dp

/** Vertical padding of every settings row. */
private val SettingsRowVerticalPadding = 10.dp

/**
 * Shared outer frame of every settings row: full width, [SettingsRowMinHeight] minimum height and
 * the 12/10dp padding contract. Row types (switch, action, segmented, dropdown, slider, entry
 * editor) all build on this frame so sizing never diverges.
 */
internal fun Modifier.settingsRowFrame(): Modifier = this
    .fillMaxWidth()
    .heightIn(min = SettingsRowMinHeight)
    .padding(horizontal = SettingsRowHorizontalPadding, vertical = SettingsRowVerticalPadding)

/**
 * Shared row layout for settings controls. Rows meet the 48dp touch target and keep trailing
 * controls vertically centered against the primary and supporting text column.
 */
@Composable
private fun SettingsRow(
    modifier: Modifier = Modifier,
    interactionModifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .bilumeFocusBorder(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primary,
                width = 2.dp,
            )
            .then(interactionModifier)
            .settingsRowFrame(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        if (leadingContent != null) {
            leadingContent()
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
        if (trailingContent != null) {
            trailingContent()
        }
    }
}

@Composable
private fun SettingsSupportingText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
internal fun SettingsSwitchItem(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    enabled: Boolean = true,
) {
    SettingsRow(
        modifier = modifier,
        interactionModifier = Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ),
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        },
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (supporting != null) {
            SettingsSupportingText(supporting)
        }
    }
}

@Composable
internal fun SettingsInfoItem(
    label: String,
    supporting: String,
    modifier: Modifier = Modifier,
) {
    SettingsRow(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        SettingsSupportingText(supporting)
    }
}

@Composable
internal fun SettingsActionItem(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = BilumeIcons.ChevronRight,
    enabled: Boolean = true,
) {
    SettingsRow(
        modifier = modifier,
        interactionModifier = Modifier.clickable(
            enabled = enabled,
            role = Role.Button,
            onClick = onClick,
        ),
        leadingContent = if (leadingIcon != null) {
            { BilumeIcon(icon = leadingIcon, contentDescription = null) }
        } else {
            null
        },
        trailingContent = if (trailingIcon != null) {
            { BilumeIcon(icon = trailingIcon, contentDescription = null) }
        } else {
            null
        },
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (supporting != null) {
            SettingsSupportingText(supporting)
        }
    }
}

@Composable
internal fun <T> SettingsSegmentedItem(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.settingsRowFrame(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.SettingsSegmentedMax)
                .fillMaxWidth(),
        ) {
            options.forEachIndexed { index, (value, text) ->
                SegmentedButton(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun <T> SettingsDropdownItem(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedText = options.firstOrNull { it.first == selected }?.second.orEmpty()
    Column(
        modifier = modifier.settingsRowFrame(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.FineGap),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
        ) {
            OutlinedTextField(
                value = selectedText,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                shape = MaterialTheme.shapes.largeIncreased,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                textStyle = MaterialTheme.typography.bodyLargeEmphasized,
                modifier = Modifier
                    .widthIn(max = BilumeWidthTokens.SettingsDropdownMax)
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                shape = MaterialTheme.shapes.large,
            ) {
                options.forEach { (value, text) ->
                    DropdownMenuItem(
                        text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
                        onClick = {
                            expanded = false
                            onSelect(value)
                        },
                        modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
        if (supporting != null) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A slider row. Dragging only updates local state; [onValueChangeFinished] commits the value to
 * the repository. When [value] or [syncKey] changes (a repository emission or a failed save), the
 * thumb snaps back to the committed value.
 */
@Composable
internal fun SettingsSliderItem(
    label: String,
    value: Float,
    syncKey: Any?,
    valueRange: ClosedFloatingPointRange<Float>,
    formatValue: (Float) -> String,
    onValueChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    supporting: String? = null,
) {
    val sliderState = remember(value, syncKey) {
        SliderState(value, steps, valueRange)
    }
    val currentFormat by rememberUpdatedState(formatValue)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)
    Column(
        modifier = modifier.settingsRowFrame(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.FineGap),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = currentFormat(sliderState.value),
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val rangeText = "${currentFormat(valueRange.start)} 至 ${currentFormat(valueRange.endInclusive)}"
        val stepText = if (steps > 0) {
            val increment = (valueRange.endInclusive - valueRange.start) / (steps + 1)
            "，步进 ${currentFormat(increment)}"
        } else {
            ""
        }
        Slider(
            state = sliderState,
            onValueChange = { sliderState.value = it },
            onValueChangeFinished = { currentOnFinished(sliderState.value) },
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = "$label，当前 ${currentFormat(sliderState.value)}，范围 $rangeText$stepText"
                },
        )
        if (supporting != null) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Selectable chip shared by multi-choice toggles and single-choice preset groups. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsSelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: Role = Role.Checkbox,
) {
    val shapes = ToggleButtonDefaults.shapesFor(ToggleButtonDefaults.size)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focusShape = when {
        pressed -> shapes.pressedShape
        selected -> shapes.checkedShape
        else -> shapes.shape
    }
    ToggleButton(
        checked = selected,
        onCheckedChange = { onClick() },
        shapes = shapes,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = BilumeSpacing.TouchTarget)
            .bilumeFocusBorder(focusShape)
            .semantics { this.role = role },
        contentPadding = PaddingValues(horizontal = BilumeSpacing.CardPadding, vertical = 0.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLargeEmphasized,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsRemovableChip(
    label: String,
    leadingContent: (@Composable () -> Unit)?,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onRemove,
        modifier = modifier
            .bilumeFocusBorder(MaterialTheme.shapes.small)
            .semantics { contentDescription = "移除 $label" },
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = BilumeSpacing.TouchTarget)
                .padding(start = BilumeSpacing.ListItemGap, end = BilumeSpacing.CompactGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
        ) {
            if (leadingContent != null) {
                leadingContent()
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BilumeIcon(icon = BilumeIcons.Close, contentDescription = null, size = 18.dp)
        }
    }
}

/**
 * A list editor for short string entries (blocked keywords, regexes, colors). Entries are chips
 * with a remove action; new entries are validated and submitted explicitly so keystrokes never
 * write to the repository.
 */
@Composable
internal fun <T> SettingsEntryEditorItem(
    label: String,
    entries: List<T>,
    entryLabel: (T) -> String,
    inputLabel: String,
    validate: (String) -> String?,
    onAdd: (String) -> Unit,
    onRemove: (T) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    maxEntries: Int = Int.MAX_VALUE,
    keyboardType: KeyboardType = KeyboardType.Text,
    swatchColor: ((T) -> Color)? = null,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val limitReached = entries.size >= maxEntries

    fun submit() {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        if (limitReached) {
            errorText = "最多添加 $maxEntries 条"
            return
        }
        val validation = validate(trimmed)
        if (validation != null) {
            errorText = validation
            return
        }
        onAdd(trimmed)
        input = ""
        errorText = null
    }

    val supportingText: (@Composable () -> Unit)? = if (errorText != null) {
        {
            Text(
                text = errorText.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    } else {
        null
    }

    Column(
        modifier = modifier.settingsRowFrame(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (entries.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
            ) {
                entries.forEach { entry ->
                    val text = entryLabel(entry)
                    SettingsRemovableChip(
                        label = text,
                        leadingContent = if (swatchColor != null) {
                            {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .background(swatchColor(entry), CircleShape),
                                )
                            }
                        } else {
                            null
                        },
                        onRemove = { onRemove(entry) },
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    errorText = null
                },
                modifier = Modifier.weight(1f),
                singleLine = true,
                shape = MaterialTheme.shapes.largeIncreased,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                textStyle = MaterialTheme.typography.bodyLarge,
                isError = errorText != null,
                label = { Text(inputLabel, style = MaterialTheme.typography.bodyLarge) },
                supportingText = supportingText,
                keyboardOptions = KeyboardOptions(
                    keyboardType = keyboardType,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            BilumeButton(
                text = "添加",
                onClick = { submit() },
                style = BilumeButtonStyle.Secondary,
                enabled = input.isNotBlank() && !limitReached,
            )
        }
        if (supporting != null) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (limitReached) {
            Text(
                text = "已达上限（$maxEntries 条）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
