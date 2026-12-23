package app.bilume.feature.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumePaneSheet
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.player.SubtitleTrack

/** Subtitle settings panel: enablement, track, font scale, and position. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoSubtitleSheet(
    enabled: Boolean,
    tracks: List<SubtitleTrack>,
    selectedLan: String?,
    fontScale: Float,
    atTop: Boolean,
    onToggleEnabled: () -> Unit,
    onSelectTrack: (String?) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onPositionChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isWide: Boolean = false,
) {
    var draftScale by remember(fontScale) { mutableFloatStateOf(fontScale) }
    BilumePaneSheet(
        isWide = isWide,
        onDismissRequest = onDismiss,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "字幕设置",
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "显示字幕",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = enabled,
                    onCheckedChange = { onToggleEnabled() },
                    modifier = Modifier
                        .bilumeFocusBorder(MaterialTheme.shapes.extraLarge)
                        .semantics { contentDescription = "显示字幕" },
                )
            }

            Text(
                text = "语言",
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (tracks.isEmpty()) {
                Text(
                    text = "该视频暂无字幕",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            } else {
                tracks.forEach { track ->
                    val selected = enabled && selectedLan == track.lan
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 8.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .bilumeFocusBorder(MaterialTheme.shapes.medium)
                            .clickable { onSelectTrack(track.lan) }
                            .semantics { contentDescription = "字幕语言 ${track.lanDoc.ifBlank { track.lan }}" }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = track.lanDoc.ifBlank { track.lan },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            BilumeIcon(
                                icon = BilumeIcons.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "字号",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(draftScale * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Slider(
                    value = draftScale.coerceIn(0.75f, 2f),
                    onValueChange = { draftScale = it },
                    onValueChangeFinished = { onFontScaleChange(draftScale) },
                    valueRange = 0.75f..2f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bilumeFocusBorder(MaterialTheme.shapes.small)
                        .semantics { contentDescription = "字幕字号" },
                )
            }

            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "位置",
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleButton(
                        checked = !atTop,
                        onCheckedChange = { checked -> if (checked) onPositionChange(false) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .bilumeFocusBorder(MaterialTheme.shapes.medium)
                            .semantics { contentDescription = "字幕显示在底部" },
                    ) {
                        Text(text = "底部", style = MaterialTheme.typography.labelLargeEmphasized)
                    }
                    ToggleButton(
                        checked = atTop,
                        onCheckedChange = { checked -> if (checked) onPositionChange(true) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .bilumeFocusBorder(MaterialTheme.shapes.medium)
                            .semantics { contentDescription = "字幕显示在顶部" },
                    ) {
                        Text(text = "顶部", style = MaterialTheme.typography.labelLargeEmphasized)
                    }
                }
            }
        }
    }
}
