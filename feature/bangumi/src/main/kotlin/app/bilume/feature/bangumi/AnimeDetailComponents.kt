package app.bilume.feature.bangumi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.model.AnimeSubject

/** 番剧详情页头部：封面、标题、评分信息、地区与标签。 */
@Composable
internal fun AnimeDetailHeader(
    subject: AnimeSubject,
    compact: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CardPadding)) {
        AnimeCover(
            url = subject.coverUrl,
            contentDescription = "${subject.displayTitle()}封面",
            modifier = Modifier
                .width(if (compact) 104.dp else 160.dp)
                .aspectRatio(2f / 3f),
            shape = RoundedCornerShape(16.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
        ) {
            Text(
                text = subject.displayTitle(),
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = subject.subtitle.trim()
            if (subtitle.isNotEmpty() && subtitle != subject.displayTitle()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val info = biliSubjectInfoLine(subject)
            if (info.isNotEmpty()) {
                Text(
                    text = info,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val taxonomy = buildList {
                subject.areas.map { it.trim() }.filter { it.isNotEmpty() }.take(2)
                    .takeIf { it.isNotEmpty() }?.let { add(it.joinToString(" / ")) }
                subject.tags.map { it.trim() }.filter { it.isNotEmpty() }.take(3)
                    .takeIf { it.isNotEmpty() }?.let { add(it.joinToString(" · ")) }
            }.joinToString("\n")
            if (taxonomy.isNotEmpty()) {
                Text(
                    text = taxonomy,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 番剧详情页的剧集行：不可播放时置灰并说明原因，播放地址获取中时禁用并显示进度。
 */
@Composable
internal fun AnimeDetailEpisodeRow(
    label: String,
    secondaryTitle: String,
    meta: String,
    playable: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = playable && !loading,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BilumeSpacing.TouchTarget),
        shape = RoundedCornerShape(12.dp),
        color = if (playable) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surface
        },
        contentColor = if (playable) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        },
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = BilumeSpacing.CardPadding,
                vertical = BilumeSpacing.CompactGap,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (secondaryTitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = secondaryTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!playable) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "该集暂无可用播放地址",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (loading) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}
