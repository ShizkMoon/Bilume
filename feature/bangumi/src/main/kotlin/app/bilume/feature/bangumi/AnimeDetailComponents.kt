package app.bilume.feature.bangumi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.model.AnimeSubject

/** 番剧详情页统一二级顶栏：原生 M3 LargeTopAppBar，随内容滚动折叠。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimeDetailTopAppBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    LargeTopAppBar(
        title = {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier = modifier,
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = BilumeIcons.ArrowBack,
                    contentDescription = "返回",
                )
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        scrollBehavior = scrollBehavior,
    )
}

/** 番剧详情页头部：封面、标题、评分信息、地区与标签。 */
@OptIn(ExperimentalLayoutApi::class)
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
            shape = MaterialTheme.shapes.large,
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
            val areas = subject.areas.map { it.trim() }.filter { it.isNotEmpty() }.take(2)
            if (areas.isNotEmpty()) {
                Text(
                    text = areas.joinToString(" / "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val tags = subject.tags.map { it.trim() }.filter { it.isNotEmpty() }.take(3)
            if (tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                    verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                ) {
                    tags.forEach { tag ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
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
    val enabled = playable && !loading
    val hasSupporting = secondaryTitle.isNotBlank() || meta.isNotEmpty() || !playable
    ListItem(
        headlineContent = {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmallEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = if (hasSupporting) {
            {
                Column {
                    if (secondaryTitle.isNotBlank()) {
                        Text(
                            text = secondaryTitle,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!playable) {
                        Text(
                            text = "该集暂无可用播放地址",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        } else {
            null
        },
        trailingContent = if (loading) {
            {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            }
        } else {
            null
        },
        colors = ListItemDefaults.colors(
            containerColor = if (playable) {
                MaterialTheme.colorScheme.surfaceContainerLow
            } else {
                MaterialTheme.colorScheme.surface
            },
            headlineColor = if (playable) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BilumeSpacing.TouchTarget)
            .clip(MaterialTheme.shapes.medium)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
    )
}
