package app.bilume.feature.profile

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.designsystem.BilumeLinearProgressIndicator
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.offline.DownloadRecord
import app.bilume.core.offline.DownloadStatus
import app.bilume.core.offline.DownloadText
import app.bilume.core.offline.OfflineDownloads
import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.launch

/** 离线下载列表筛选。 */
enum class OfflineDownloadFilter(val label: String) {
    All("全部"),
    Active("下载中"),
    Completed("已完成"),
    Failed("失败"),
    ;

    fun matches(record: DownloadRecord): Boolean = when (this) {
        All -> true
        Active -> record.status == DownloadStatus.Queued ||
            record.status == DownloadStatus.Downloading ||
            record.status == DownloadStatus.Paused
        Completed -> record.status == DownloadStatus.Completed
        Failed -> record.status == DownloadStatus.Failed
    }
}

/**
 * 离线下载管理页：容量汇总、筛选、进度与状态管理、删除确认、已完成条目离线播放。
 */
@Composable
fun OfflineDownloadsScreen(
    offlineDownloads: OfflineDownloads,
    onBack: () -> Unit,
    onPlayVideo: (bvid: String, cid: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by offlineDownloads.state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(OfflineDownloadFilter.All) }
    var pendingDelete by remember { mutableStateOf<DownloadRecord?>(null) }
    var usageBytes by remember { mutableStateOf(0L) }
    var availableBytes by remember { mutableStateOf(0L) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val widthClass = bilumeContentWidthClass(currentBilumeContentWidth)
    val horizontalPadding = widthClass.horizontalPadding

    LaunchedEffect(offlineDownloads) {
        offlineDownloads.refresh()
    }
    LaunchedEffect(offlineDownloads, state.records) {
        usageBytes = offlineDownloads.usageBytes()
        availableBytes = offlineDownloads.availableBytes()
    }

    fun runAction(successMessage: String, action: suspend () -> AppResult<Unit>) {
        scope.launch {
            when (val result = action()) {
                is AppResult.Success -> snackbarHostState.showSnackbar(successMessage)
                is AppResult.Failure -> snackbarHostState.showSnackbar(actionErrorText(result.error))
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            BilumeTopAppBar(
                title = "离线下载",
                onNavigationClick = onBack,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = BilumeWidthTokens.List)
                        .fillMaxSize(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "离线内容占用 ${DownloadText.formatBytes(usageBytes)} · " +
                                "设备可用 ${DownloadText.formatBytes(availableBytes)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.waitingForRequirements) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "等待 Wi-Fi 连接后继续下载；可在设置中关闭“仅 Wi-Fi 下载”",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        val loadError = state.loadError
                        if (!loadError.isNullOrBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = loadError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f),
                                )
                                BilumeButton(
                                    text = "重试",
                                    style = BilumeButtonStyle.Secondary,
                                    onClick = { scope.launch { offlineDownloads.refresh() } },
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OfflineDownloadFilter.entries.forEach { option ->
                                val selected = option == filter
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
                                    onCheckedChange = { checked -> if (checked) filter = option },
                                    shapes = shapes,
                                    interactionSource = interactionSource,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .bilumeFocusBorder(focusShape)
                                        .semantics { role = Role.RadioButton },
                                ) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelLargeEmphasized,
                                    )
                                }
                            }
                        }
                    }
                    val visible = state.records.filter(filter::matches)
                    when {
                        state.records.isEmpty() && !state.loadError.isNullOrBlank() -> Unit
                        state.loading && state.records.isEmpty() -> {
                            BilumeStateMessage(
                                state = BilumeState.Loading,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        visible.isEmpty() -> {
                            BilumeStateMessage(
                                state = BilumeState.Empty(
                                    title = if (filter == OfflineDownloadFilter.All) {
                                        "还没有离线下载"
                                    } else {
                                        "没有${filter.label}的下载"
                                    },
                                    description = if (filter == OfflineDownloadFilter.All) {
                                        "在视频详情页点“下载”，选择清晰度与分P后即可离线观看"
                                    } else {
                                        "切换筛选查看其他下载"
                                    },
                                    icon = BilumeIcons.Download,
                                ),
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    horizontal = horizontalPadding,
                                    vertical = 8.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                items(visible, key = { it.id }) { record ->
                                    OfflineDownloadRow(
                                        record = record,
                                        onPause = {
                                            runAction("已暂停下载") { offlineDownloads.pause(record.id) }
                                        },
                                        onResume = {
                                            runAction("已继续下载") { offlineDownloads.resume(record.id) }
                                        },
                                        onRetry = {
                                            runAction("已重新开始下载") { offlineDownloads.retry(record.id) }
                                        },
                                        onDelete = { pendingDelete = record },
                                        onPlay = { onPlayVideo(record.bvid, record.cid) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        BilumeSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    pendingDelete?.let { record ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = {
                Text(
                    text = "删除下载",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                )
            },
            text = {
                Text(
                    text = "将删除《${record.displayTitle}》的离线文件，删除后需联网重新下载。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                BilumeButton(
                    text = "删除",
                    style = BilumeButtonStyle.Destructive,
                    onClick = {
                        pendingDelete = null
                        runAction("已删除下载") { offlineDownloads.remove(record.id) }
                    },
                )
            },
            dismissButton = {
                BilumeButton(
                    text = "取消",
                    style = BilumeButtonStyle.Secondary,
                    onClick = { pendingDelete = null },
                )
            },
        )
    }
}

@Composable
private fun OfflineDownloadRow(
    record: DownloadRecord,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val completed = record.status == DownloadStatus.Completed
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
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = record.displayTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    append(DownloadText.qualityLabel(record.qn))
                    append(" · ")
                    append(DownloadText.statusLabel(record.status))
                    if (!completed) {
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
                    text = meta,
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
                    BilumeIconButton(
                        icon = BilumeIcons.PlayArrow,
                        contentDescription = "播放离线视频 ${record.displayTitle}",
                        onClick = onPlay,
                    )
                }
            }
            BilumeIconButton(
                icon = BilumeIcons.Delete,
                contentDescription = "删除下载 ${record.displayTitle}",
                onClick = onDelete,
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

internal fun actionErrorText(error: AppError): String = when (error) {
    is AppError.Unknown -> error.cause?.message?.takeIf { it.isNotBlank() } ?: "操作失败，请重试"
    else -> "操作失败，请重试"
}
