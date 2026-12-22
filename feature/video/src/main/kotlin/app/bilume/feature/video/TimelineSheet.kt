package app.bilume.feature.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.player.TimelineMarkSource

/** 时间轴节点列表（章节/高能/赞助等）；点击跳转到对应起点。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoTimelineSheet(
    marks: List<TimelineMark>,
    onSeek: (Long) -> Unit,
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
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "章节与空降",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                BilumeIconButton(
                    icon = BilumeIcons.Close,
                    contentDescription = "关闭章节列表",
                    onClick = onDismiss,
                )
            }
            if (marks.isEmpty()) {
                BilumeStateMessage(
                    state = BilumeState.Empty(
                        title = "当前视频没有时间轴节点",
                        description = "视频没有提供章节或空降信息",
                        icon = BilumeIcons.History,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 260.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 8.dp,
                        vertical = 8.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(
                        items = marks,
                        key = { "${it.startMs}:${it.endMs}:${it.kind}:${it.label}" },
                        contentType = { "timeline-mark" },
                    ) { mark ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .clickable {
                                    onSeek(mark.startMs)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp)
                                .semantics {
                                    contentDescription = "跳转到 ${formatPlaybackTime(mark.startMs)} ${mark.label}"
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = formatPlaybackTime(mark.startMs),
                                style = MaterialTheme.typography.labelLargeEmphasized,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mark.label.ifBlank { mark.kind.defaultLabel() },
                                    style = MaterialTheme.typography.titleSmallEmphasized,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = mark.kind.defaultLabel(),
                                    style = MaterialTheme.typography.labelMediumEmphasized,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            BilumeIcon(
                                icon = BilumeIcons.ChevronRight,
                                contentDescription = null,
                                size = 18.dp,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun TimelineMarkKind.defaultLabel(): String = when (this) {
    TimelineMarkKind.Chapter -> "章节"
    TimelineMarkKind.HighEnergy -> "高能"
    TimelineMarkKind.Sponsor -> "赞助"
    TimelineMarkKind.Intro -> "片头"
    TimelineMarkKind.Outro -> "片尾"
    TimelineMarkKind.Filler -> "无关内容"
    TimelineMarkKind.SelfPromo -> "自我推广"
    TimelineMarkKind.Interaction -> "互动提醒"
    TimelineMarkKind.Preview -> "预览"
    TimelineMarkKind.Other -> "其他"
}

private fun TimelineMarkSource.label(): String = when (this) {
    TimelineMarkSource.SponsorBlock -> "SponsorBlock"
    TimelineMarkSource.ViewPoints -> "章节"
    TimelineMarkSource.LocalDanmaku -> "高能"
    TimelineMarkSource.Custom -> "自定义"
}
