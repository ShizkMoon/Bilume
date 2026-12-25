package app.bilume.feature.video

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.designsystem.BilumeLinearProgressIndicator
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumePaneSheet
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoPage
import app.bilume.core.offline.DownloadRecord
import app.bilume.core.offline.DownloadStatus
import app.bilume.core.offline.DownloadText
import app.bilume.core.offline.DownloadUiState

/**
 * 视频详情下载面板：选择分 P 与清晰度，管理当前视频已有的下载（进度/暂停/继续/重试/删除）。
 *
 * 使用设计系统 [BilumePaneSheet] 与扁平列表，不做嵌套卡片。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoDownloadSheet(
    isWide: Boolean,
    detail: VideoDetail?,
    initialPage: VideoPage?,
    initialQuality: VideoQuality,
    isLoggedIn: Boolean,
    downloadState: DownloadUiState,
    onDismiss: () -> Unit,
    onDownload: (VideoPage, VideoQuality) -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    onPlayVideo: (String, Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages = detail?.pages.orEmpty()
    var selectedPage by remember(detail?.bvid) {
        mutableStateOf(
            initialPage ?: pages.firstOrNull { it.cid == initialPage?.cid } ?: pages.firstOrNull(),
        )
    }
    var selectedQuality by remember(detail?.bvid) { mutableStateOf(initialQuality) }
    val activeOption = qualityOptions.firstOrNull { it.quality == selectedQuality }
    val canDownload = detail != null && selectedPage != null && activeOption != null &&
        !(activeOption.requiresLogin && !isLoggedIn)
    val records = downloadState.records.filter { record -> record.bvid == detail?.bvid }

    BilumePaneSheet(
        isWide = isWide,
        onDismissRequest = onDismiss,
        modifier = modifier,
        requiresFullExpansion = true,
        title = {
            Text(
                text = "离线下载",
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        headerTrailing = {
            BilumeIconButton(
                icon = BilumeIcons.Close,
                contentDescription = "关闭离线下载面板",
                onClick = onDismiss,
            )
        },
        footer = {
            BilumeButton(
                text = "开始下载",
                onClick = {
                    val page = selectedPage
                    if (page != null) onDownload(page, selectedQuality)
                },
                enabled = canDownload,
                modifier = Modifier.fillMaxWidth(),
                icon = BilumeIcons.Download,
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (isWide) 0.dp else 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
        ) {
            if (detail == null) {
                Text(
                    text = "视频信息加载中，请稍候",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (pages.size > 1) {
                    Text(
                        text = "选择分P",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pages.forEach { page ->
                            val selected = page.cid == selectedPage?.cid && page.page == selectedPage?.page
                            ToggleButton(
                                checked = selected,
                                onCheckedChange = { checked -> if (checked) selectedPage = page },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .bilumeFocusBorder(MaterialTheme.shapes.medium)
                                    .semantics { contentDescription = "第 ${page.page} P，${page.title}" },
                            ) {
                                Text(
                                    text = "P${page.page} ${page.title}",
                                    style = MaterialTheme.typography.labelLargeEmphasized,
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "选择清晰度",
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    qualityOptions.forEach { option ->
                        val selected = option.quality == selectedQuality
                        val enabled = !(option.requiresLogin && !isLoggedIn)
                        ToggleButton(
                            checked = selected,
                            onCheckedChange = { checked -> if (checked) selectedQuality = option.quality },
                            enabled = enabled,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .bilumeFocusBorder(MaterialTheme.shapes.medium),
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelLargeEmphasized,
                            )
                        }
                    }
                }
                if (qualityOptions.any { it.requiresLogin } && !isLoggedIn) {
                    Text(
                        text = "登录后可下载 1080P 及以上清晰度",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (downloadState.waitingForRequirements) {
                Text(
                    text = "等待 Wi-Fi 连接后继续下载；可在设置中关闭“仅 Wi-Fi 下载”",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (records.isNotEmpty()) {
                Text(
                    text = "本视频的下载",
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = BilumeSpacing.CompactGap),
                )
                records.forEach { record ->
                    DownloadRow(
                        record = record,
                        onPause = { onPause(record.id) },
                        onResume = { onResume(record.id) },
                        onRetry = { onRetry(record.id) },
                        onRemove = { onRemove(record.id) },
                        onPlay = { onPlayVideo(record.bvid, record.cid) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun DownloadRow(
    record: DownloadRecord,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    onPlay: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.displayTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
                val progressText = buildString {
                    append(DownloadText.statusLabel(record.status))
                    append(" · ${qualityLabel(VideoQuality.entries.firstOrNull { it.qn == record.qn } ?: VideoQuality.Auto)}")
                    if (record.status != DownloadStatus.Completed) {
                        append(" · ${record.percent}%")
                    }
                    if (record.status == DownloadStatus.Downloading && record.speedBytesPerSec > 0L) {
                        append(" · ${DownloadText.formatSpeed(record.speedBytesPerSec)}")
                    }
                    if (record.totalBytes > 0L) {
                        append(
                            " · ${DownloadText.formatBytes(record.downloadedBytes)}/" +
                                DownloadText.formatBytes(record.totalBytes),
                        )
                    }
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val error = record.errorMessage
                if (record.status == DownloadStatus.Failed && !error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            when (record.status) {
                DownloadStatus.Downloading, DownloadStatus.Queued -> {
                    BilumeIconButton(
                        icon = BilumeIcons.Pause,
                        contentDescription = "暂停下载 ${record.displayTitle}",
                        onClick = onPause,
                    )
                }
                DownloadStatus.Paused -> {
                    BilumeIconButton(
                        icon = BilumeIcons.PlayArrow,
                        contentDescription = "继续下载 ${record.displayTitle}",
                        onClick = onResume,
                    )
                }
                DownloadStatus.Failed -> {
                    BilumeIconButton(
                        icon = BilumeIcons.Refresh,
                        contentDescription = "重试下载 ${record.displayTitle}",
                        onClick = onRetry,
                    )
                }
                DownloadStatus.Completed -> {
                    if (onPlay != null) {
                        BilumeIconButton(
                            icon = BilumeIcons.PlayArrow,
                            contentDescription = "播放离线视频 ${record.displayTitle}",
                            onClick = onPlay,
                        )
                    }
                }
            }
            BilumeIconButton(
                icon = BilumeIcons.Delete,
                contentDescription = "删除下载 ${record.displayTitle}",
                onClick = onRemove,
            )
        }
        if (record.status == DownloadStatus.Downloading ||
            record.status == DownloadStatus.Queued ||
            record.status == DownloadStatus.Paused
        ) {
            BilumeLinearProgressIndicator(
                progress = { record.percent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}
