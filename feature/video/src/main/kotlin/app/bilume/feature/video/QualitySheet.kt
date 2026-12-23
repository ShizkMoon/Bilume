package app.bilume.feature.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumePaneSheet
import app.bilume.core.designsystem.bilumeFocusBorder

/**
 * Quality and codec panel. Codec selection lives in the second-level section of the quality panel,
 * keeping the player bottom bar free of a separate codec pill.
 */
@Composable
fun VideoQualitySheet(
    currentQuality: VideoQuality,
    currentCodec: CodecPreference,
    isLoggedIn: Boolean,
    onSelectQuality: (VideoQuality) -> Unit,
    onSelectCodec: (CodecPreference) -> Unit,
    onDismiss: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    isWide: Boolean = false,
) {
    var showLoginHint by remember { mutableStateOf(false) }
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
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "画质",
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            qualityOptions.forEach { option ->
                val locked = option.requiresLogin && !isLoggedIn
                QualityRow(
                    text = option.label,
                    selected = option.quality == currentQuality,
                    locked = locked,
                    onClick = {
                        if (locked) {
                            showLoginHint = true
                        } else {
                            onSelectQuality(option.quality)
                            onDismiss()
                        }
                    },
                )
            }
            if (showLoginHint) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "登录后可选 1080P 及以上",
                            style = MaterialTheme.typography.titleSmallEmphasized,
                        )
                        BilumeButton(
                            text = "登录",
                            onClick = onLogin,
                            style = BilumeButtonStyle.Primary,
                            icon = BilumeIcons.AccountCircle,
                        )
                    }
                }
            }
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Text(
                text = "编码",
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            CodecPreference.entries.forEach { option ->
                QualityRow(
                    text = codecLabel(option),
                    selected = option == currentCodec,
                    locked = false,
                    onClick = { onSelectCodec(option) },
                )
            }
        }
    }
}

@Composable
private fun QualityRow(
    text: String,
    selected: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp)
            .clip(MaterialTheme.shapes.medium)
            .bilumeFocusBorder(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = if (locked) "$text，需要登录" else text
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (locked) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f),
        )
        if (locked) {
            BilumeIcon(
                icon = BilumeIcons.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (selected) {
            BilumeIcon(
                icon = BilumeIcons.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
