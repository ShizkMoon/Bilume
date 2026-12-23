package app.bilume.feature.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumePaneSheet
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.bilumeFocusBorder
import kotlin.math.abs

/**
 * 自定义播放倍速面板：滑块按 0.05 步进调整，拖动时大数字跟随草稿，松手后提交；
 * 另提供常用倍速预设与 1x 重置。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoSpeedSheet(
    currentSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isWide: Boolean = false,
) {
    var draft by remember(currentSpeed) { mutableFloatStateOf(currentSpeed) }
    val selectedPreset = playbackSpeedOptions.firstOrNull { abs(it - draft) < 0.005f }

    BilumePaneSheet(
        isWide = isWide,
        onDismissRequest = onDismiss,
        modifier = modifier,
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
                    text = "播放速度",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                BilumeIconButton(
                    icon = BilumeIcons.Close,
                    contentDescription = "关闭倍速设置",
                    onClick = onDismiss,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = formatSpeed(draft),
                    style = MaterialTheme.typography.displaySmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(bottom = 6.dp),
                ) {
                    Text(
                        text = "当前",
                        style = MaterialTheme.typography.labelMediumEmphasized,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = "0.5x–2.0x",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 6.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }

            Column {
                Slider(
                    value = draft.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED),
                    onValueChange = { draft = it },
                    onValueChangeFinished = {
                        val quantized = quantizePlaybackSpeed(draft)
                        draft = quantized
                        onSpeedChange(quantized)
                    },
                    valueRange = MIN_PLAYBACK_SPEED..MAX_PLAYBACK_SPEED,
                    steps = 29,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bilumeFocusBorder(MaterialTheme.shapes.small)
                        .semantics { contentDescription = "播放速度" },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "0.5x",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "2.0x",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                playbackSpeedOptions.chunked(3).forEach { rowOptions ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowOptions.forEach { option ->
                            ToggleButton(
                                checked = selectedPreset == option,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        draft = option
                                        onSpeedChange(option)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .bilumeFocusBorder(MaterialTheme.shapes.medium),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    text = formatSpeed(option),
                                    style = MaterialTheme.typography.labelLargeEmphasized,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = {
                        draft = 1f
                        onSpeedChange(1f)
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .bilumeFocusBorder(MaterialTheme.shapes.medium),
                ) {
                    Text(
                        text = "重置为 1x",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
        }
    }
}
