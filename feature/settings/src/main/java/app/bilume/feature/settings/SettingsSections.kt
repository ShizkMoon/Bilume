package app.bilume.feature.settings

import android.os.Build
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.bilume.core.data.CacheUsage
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.ContrastLevel
import app.bilume.core.datastore.DanmakuPreferences
import app.bilume.core.datastore.DanmakuType
import app.bilume.core.datastore.SkipCategory
import app.bilume.core.datastore.StoragePreferences
import app.bilume.core.datastore.SubtitlePosition
import app.bilume.core.datastore.SubtitlePreferences
import app.bilume.core.datastore.ThemeMode
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSpacing
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class SettingsSection(
    val title: String,
    val icon: ImageVector,
) {
    Appearance("外观", BilumeIcons.Tune),
    Playback("播放", BilumeIcons.PlayArrow),
    Danmaku("弹幕", BilumeIcons.Subtitles),
    Content("内容与隐私", BilumeIcons.Lock),
    Storage("存储", BilumeIcons.Download),
    About("关于", BilumeIcons.Info),
}

private val CACHE_LIMIT_PRESETS = listOf(0, 128, 256, 512, 1024, 2048, 4096, 8192)
private const val DIALOG_LICENSE = "license"
private const val DIALOG_DEPENDENCIES = "dependencies"
private const val DIALOG_PRIVACY = "privacy"

private val CONFIRM_CLEAR_TARGETS = setOf(
    CacheClearTarget.SearchHistory,
    CacheClearTarget.PlaybackHistory,
    CacheClearTarget.LocalData,
)

private val QUALITY_OPTIONS = listOf(
    VideoQuality.Auto to "自动",
    VideoQuality.P360 to "360P",
    VideoQuality.P480 to "480P",
    VideoQuality.P720 to "720P",
    VideoQuality.P1080 to "1080P",
    VideoQuality.P1080Plus to "1080P 高码率",
    VideoQuality.P4K to "4K",
)

private val CODEC_OPTIONS = listOf(
    CodecPreference.Auto to "自动",
    CodecPreference.Avc to "H.264 (AVC)",
    CodecPreference.Hevc to "H.265 (HEVC)",
    CodecPreference.Av1 to "AV1",
)

private val DANMAKU_AREA_OPTIONS = listOf(
    0.25f to "1/4",
    0.5f to "1/2",
    0.75f to "3/4",
    1f to "全屏",
)

private val HEX_COLOR_PATTERN = Regex("[0-9a-fA-F]{6}")

internal fun cacheLimitOptions(currentMb: Int): List<Int> {
    val clamped = currentMb.coerceIn(
        StoragePreferences.MIN_CACHE_LIMIT_MB,
        StoragePreferences.MAX_CACHE_LIMIT_MB,
    )
    if (clamped in CACHE_LIMIT_PRESETS) return CACHE_LIMIT_PRESETS
    return (CACHE_LIMIT_PRESETS + clamped).sorted()
}

internal fun cacheLimitLabel(mb: Int): String = when {
    mb <= 0 -> "关闭"
    mb % 1024 == 0 -> "${mb / 1024} GB"
    else -> "$mb MB"
}

@Composable
internal fun SettingsSectionContent(
    section: SettingsSection,
    preferences: AppPreferences,
    revision: Long,
    cacheUsage: CacheUsage?,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (section) {
        SettingsSection.Appearance -> AppearanceSection(preferences, onEvent, onToggle, modifier)
        SettingsSection.Playback -> PlaybackSection(preferences, revision, onEvent, onToggle, modifier)
        SettingsSection.Danmaku -> DanmakuSection(preferences, revision, onEvent, onToggle, modifier)
        SettingsSection.Content -> ContentPrivacySection(preferences, onEvent, onToggle, modifier)
        SettingsSection.Storage -> StorageSection(preferences, cacheUsage, onEvent, modifier)
        SettingsSection.About -> AboutSection(modifier)
    }
}

@Composable
private fun AppearanceSection(
    preferences: AppPreferences,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appearance = preferences.appearance
    val dynamicColorAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    SettingsGroup(modifier = modifier) {
        SettingsSegmentedItem(
            label = "主题模式",
            options = listOf(
                ThemeMode.System to "系统",
                ThemeMode.Light to "浅色",
                ThemeMode.Dark to "深色",
            ),
            selected = appearance.themeMode,
            onSelect = { onEvent(SettingsEvent.SetThemeMode(it)) },
        )
        if (dynamicColorAvailable) {
            SettingsSwitchItem(
                label = "动态取色",
                checked = appearance.dynamicColor,
                onCheckedChange = { onToggle(SettingsEvent.SetDynamicColor(it)) },
                supporting = "跟随系统壁纸取色（Android 12 及以上）",
            )
        }
        SettingsSegmentedItem(
            label = "对比度",
            options = listOf(
                ContrastLevel.Standard to "标准",
                ContrastLevel.Medium to "中",
                ContrastLevel.High to "高",
            ),
            selected = appearance.contrast,
            onSelect = { onEvent(SettingsEvent.SetContrast(it)) },
        )
    }
}

@Composable
private fun PlaybackSection(
    preferences: AppPreferences,
    revision: Long,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val playback = preferences.playback
    val subtitles = preferences.subtitles
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.SectionGap),
    ) {
        SettingsGroup {
            SettingsDropdownItem(
                label = "默认画质",
                options = QUALITY_OPTIONS,
                selected = playback.defaultQuality,
                onSelect = { onEvent(SettingsEvent.SetDefaultQuality(it)) },
            )
            SettingsDropdownItem(
                label = "编码偏好",
                options = CODEC_OPTIONS,
                selected = playback.codecPreference,
                onSelect = { onEvent(SettingsEvent.SetCodecPreference(it)) },
                supporting = "硬解不支持时自动回退",
            )
            SettingsSwitchItem(
                label = "自动播放",
                checked = playback.autoplay,
                onCheckedChange = { onToggle(SettingsEvent.SetAutoplay(it)) },
            )
            SettingsSwitchItem(
                label = "自动连播",
                checked = playback.autoNext,
                onCheckedChange = { onToggle(SettingsEvent.SetAutoNext(it)) },
                supporting = "播放结束后自动播放下一个视频",
            )
            SettingsSwitchItem(
                label = "后台自动进入画中画",
                checked = playback.pipAutoEnter,
                onCheckedChange = { onToggle(SettingsEvent.SetPipAutoEnter(it)) },
                supporting = "离开播放页进入后台时自动进入画中画",
            )
            SettingsSwitchItem(
                label = "启用手势",
                checked = playback.gesturesEnabled,
                onCheckedChange = { onToggle(SettingsEvent.SetGesturesEnabled(it)) },
                supporting = "亮度、音量与进度手势",
            )
            SettingsSwitchItem(
                label = "记住倍速",
                checked = playback.rememberSpeed,
                onCheckedChange = { onToggle(SettingsEvent.SetRememberSpeed(it)) },
                supporting = "离开播放页后保留最近一次倍速",
            )
            PlaybackNotificationPermissionItem()
        }
        Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
            SettingsGroupLabel("字幕")
            SettingsGroup {
                SettingsSwitchItem(
                    label = "显示字幕",
                    checked = subtitles.enabled,
                    onCheckedChange = { onToggle(SettingsEvent.SetSubtitlesEnabled(it)) },
                )
                val languageOptions = buildList {
                    add("" to "跟随视频")
                    add("zh-Hans" to "简体中文")
                    add("zh-Hant" to "繁体中文")
                    add("en" to "英语")
                    add("ja" to "日语")
                    val current = subtitles.preferredLanguage
                    if (current != null && none { it.first == current }) add(current to current)
                }
                SettingsDropdownItem(
                    label = "字幕语言偏好",
                    options = languageOptions,
                    selected = subtitles.preferredLanguage.orEmpty(),
                    onSelect = { onEvent(SettingsEvent.SetSubtitleLanguage(it.ifEmpty { null })) },
                )
                SettingsSliderItem(
                    label = "字幕字号",
                    value = subtitles.fontScale,
                    syncKey = revision,
                    valueRange = SubtitlePreferences.MIN_FONT_SCALE..SubtitlePreferences.MAX_FONT_SCALE,
                    steps = 4,
                    formatValue = ::formatPercent,
                    onValueChangeFinished = { onEvent(SettingsEvent.SetSubtitleFontScale(it)) },
                )
                SettingsSliderItem(
                    label = "字幕背景不透明度",
                    value = subtitles.backgroundOpacity,
                    syncKey = revision,
                    valueRange = 0f..1f,
                    steps = 9,
                    formatValue = ::formatPercent,
                    onValueChangeFinished = { onEvent(SettingsEvent.SetSubtitleBackgroundOpacity(it)) },
                )
                SettingsSegmentedItem(
                    label = "字幕位置",
                    options = listOf(
                        SubtitlePosition.Bottom to "底部",
                        SubtitlePosition.Top to "顶部",
                    ),
                    selected = subtitles.position,
                    onSelect = { onEvent(SettingsEvent.SetSubtitlePosition(it)) },
                )
            }
        }
    }
}

@Composable
private fun DanmakuSection(
    preferences: AppPreferences,
    revision: Long,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val danmaku = preferences.danmaku
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.SectionGap),
    ) {
        SettingsGroup {
            SettingsSwitchItem(
                label = "弹幕开关",
                checked = danmaku.enabled,
                onCheckedChange = { onToggle(SettingsEvent.SetDanmakuEnabled(it)) },
            )
            SettingsSliderItem(
                label = "弹幕不透明度",
                value = danmaku.opacity,
                syncKey = revision,
                valueRange = 0.2f..1f,
                steps = 7,
                formatValue = ::formatPercent,
                onValueChangeFinished = { onEvent(SettingsEvent.SetDanmakuOpacity(it)) },
            )
            SettingsSliderItem(
                label = "弹幕字号",
                value = danmaku.fontScale,
                syncKey = revision,
                valueRange = 0.75f..1.5f,
                steps = 14,
                formatValue = ::formatPercent,
                onValueChangeFinished = { onEvent(SettingsEvent.SetDanmakuFontScale(it)) },
            )
            SettingsSliderItem(
                label = "弹幕速度",
                value = danmaku.speed,
                syncKey = revision,
                valueRange = 0.5f..1.5f,
                steps = 9,
                formatValue = ::formatMultiplier,
                onValueChangeFinished = { onEvent(SettingsEvent.SetDanmakuSpeed(it)) },
            )
            SettingsSegmentedItem(
                label = "显示区域",
                options = DANMAKU_AREA_OPTIONS,
                selected = nearestAreaFraction(danmaku.areaFraction),
                onSelect = { onEvent(SettingsEvent.SetDanmakuAreaFraction(it)) },
            )
            SettingsSwitchItem(
                label = "弹幕阴影",
                checked = danmaku.shadow,
                onCheckedChange = { onToggle(SettingsEvent.SetDanmakuShadow(it)) },
            )
            SettingsSwitchItem(
                label = "显示特殊弹幕池",
                checked = 1 in danmaku.allowedPools,
                onCheckedChange = { onToggle(SettingsEvent.SetSpecialPoolEnabled(it)) },
                supporting = "放行特殊池（pool 1）的弹幕，默认关闭",
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
            SettingsGroupLabel("过滤")
            SettingsGroup {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .settingsRowFrame(),
                    verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                ) {
                    Text("屏蔽的弹幕类型", style = MaterialTheme.typography.bodyLarge)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                    ) {
                        DanmakuType.entries.forEach { type ->
                            SettingsSelectableChip(
                                label = type.label(),
                                selected = type in danmaku.blockedTypes,
                                onClick = { onEvent(SettingsEvent.ToggleDanmakuType(type)) },
                            )
                        }
                    }
                }
                SettingsEntryEditorItem(
                    label = "关键词屏蔽",
                    entries = danmaku.blockedKeywords,
                    entryLabel = { it },
                    inputLabel = "输入关键词",
                    validate = { raw ->
                        if (danmaku.blockedKeywords.any { it.equals(raw, ignoreCase = true) }) {
                            "关键词已存在"
                        } else {
                            null
                        }
                    },
                    onAdd = { onEvent(SettingsEvent.AddBlockedKeyword(it)) },
                    onRemove = { onEvent(SettingsEvent.RemoveBlockedKeyword(it)) },
                    supporting = "忽略大小写匹配，最多 ${DanmakuPreferences.MAX_KEYWORDS} 条",
                    maxEntries = DanmakuPreferences.MAX_KEYWORDS,
                )
                SettingsEntryEditorItem(
                    label = "正则屏蔽",
                    entries = danmaku.blockedRegex,
                    entryLabel = { it },
                    inputLabel = "输入正则表达式",
                    validate = { raw ->
                        when {
                            raw.length > DanmakuPreferences.MAX_REGEX_LENGTH ->
                                "正则最长 ${DanmakuPreferences.MAX_REGEX_LENGTH} 个字符"

                            raw in danmaku.blockedRegex -> "正则已存在"
                            runCatching { Regex(raw) }.isFailure -> "正则语法无效"
                            else -> null
                        }
                    },
                    onAdd = { onEvent(SettingsEvent.AddBlockedRegex(it)) },
                    onRemove = { onEvent(SettingsEvent.RemoveBlockedRegex(it)) },
                    supporting = "最多 ${DanmakuPreferences.MAX_REGEX} 条，每条不超过 ${DanmakuPreferences.MAX_REGEX_LENGTH} 个字符",
                    maxEntries = DanmakuPreferences.MAX_REGEX,
                )
                SettingsEntryEditorItem(
                    label = "颜色屏蔽",
                    entries = danmaku.blockedColors.sorted(),
                    entryLabel = ::formatColor,
                    inputLabel = "输入颜色，如 #FB7299",
                    validate = { raw ->
                        val hex = raw.removePrefix("#")
                        when {
                            !HEX_COLOR_PATTERN.matches(hex) -> "请输入 6 位十六进制颜色，如 #FB7299"
                            danmaku.blockedColors.any { it == hex.toInt(16) } -> "颜色已存在"
                            else -> null
                        }
                    },
                    onAdd = { raw ->
                        onEvent(SettingsEvent.AddBlockedColor(raw.removePrefix("#").toInt(16)))
                    },
                    onRemove = { onEvent(SettingsEvent.RemoveBlockedColor(it)) },
                    supporting = "屏蔽指定颜色的弹幕，支持 #RRGGBB 格式",
                    swatchColor = { value -> Color(0xFF000000.toInt() or (value and 0xFFFFFF)) },
                )
                SettingsSliderItem(
                    label = "最低权重",
                    value = danmaku.minWeight.toFloat(),
                    syncKey = revision,
                    valueRange = 0f..10f,
                    steps = 9,
                    formatValue = { it.roundToInt().toString() },
                    onValueChangeFinished = { onEvent(SettingsEvent.SetDanmakuMinWeight(it.roundToInt())) },
                    supporting = "低于该权重的弹幕将被过滤，0 表示不过滤",
                )
            }
        }
    }
}

@Composable
private fun ContentPrivacySection(
    preferences: AppPreferences,
    onEvent: (SettingsEvent) -> Unit,
    onToggle: (SettingsEvent.Toggle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val privacy = preferences.privacy
    val timeline = preferences.timeline
    var showNodeDialog by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.SectionGap),
    ) {
        SettingsGroup {
            SettingsSwitchItem(
                label = "搜索历史",
                checked = privacy.searchHistoryEnabled,
                onCheckedChange = { onToggle(SettingsEvent.SetSearchHistoryEnabled(it)) },
                supporting = "关闭后不再记录新的搜索历史",
            )
            SettingsSwitchItem(
                label = "播放历史",
                checked = privacy.playbackHistoryEnabled,
                onCheckedChange = { onToggle(SettingsEvent.SetPlaybackHistoryEnabled(it)) },
                supporting = "关闭后不再记录新的播放历史",
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
            SettingsGroupLabel("离线下载")
            SettingsGroup {
                SettingsSwitchItem(
                    label = "仅 Wi-Fi 下载",
                    checked = preferences.download.wifiOnly,
                    onCheckedChange = { onToggle(SettingsEvent.SetDownloadWifiOnly(it)) },
                    supporting = DOWNLOAD_WIFI_ONLY_SUPPORTING,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
            SettingsGroupLabel("空降助手与 CDN")
            SettingsGroup {
                SettingsSwitchItem(
                    label = "空降标记",
                    checked = timeline.marksEnabled,
                    onCheckedChange = { onToggle(SettingsEvent.SetMarksEnabled(it)) },
                    supporting = "在进度条显示空降标记，默认开启",
                )
                SettingsActionItem(
                    label = "SponsorBlock 兼容节点",
                    supporting = timeline.sponsorBlockNodeUrl.ifBlank { "未设置（默认留空，不请求第三方节点）" },
                    onClick = { showNodeDialog = true },
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .settingsRowFrame(),
                    verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                ) {
                    Text("自动跳过分类", style = MaterialTheme.typography.bodyLarge)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                    ) {
                        SkipCategory.entries.forEach { category ->
                            val selected = category in timeline.autoSkipCategories
                            SettingsSelectableChip(
                                label = category.label(),
                                selected = selected,
                                onClick = {
                                    onToggle(SettingsEvent.SetAutoSkipCategory(category, !selected))
                                },
                            )
                        }
                    }
                    Text(
                        text = "默认全部关闭，仅开启的分类会在播放时自动跳过",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SettingsSwitchItem(
                    label = "CDN 优选",
                    checked = privacy.cdnOptimizationEnabled,
                    onCheckedChange = { onToggle(SettingsEvent.SetCdnOptimizationEnabled(it)) },
                    supporting = CDN_OPTIMIZATION_SUPPORTING,
                )
            }
        }
    }
    if (showNodeDialog) {
        SponsorBlockNodeDialog(
            current = timeline.sponsorBlockNodeUrl,
            onDismiss = { showNodeDialog = false },
            onConfirm = { url ->
                showNodeDialog = false
                onEvent(SettingsEvent.SetSponsorBlockNodeUrl(url))
            },
        )
    }
}

@Composable
private fun SponsorBlockNodeDialog(
    current: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var url by rememberSaveable { mutableStateOf(current) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val trimmed = url.trim()
        if (trimmed.isNotEmpty() && !trimmed.startsWith("https://") && !trimmed.startsWith("http://")) {
            errorText = "请输入以 http:// 或 https:// 开头的节点地址"
            return
        }
        onConfirm(trimmed)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = {
            Text(
                text = "SponsorBlock 兼容节点",
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap)) {
                Text(
                    text = "填写自建或信任的节点地址；留空表示不启用，不会向第三方发送请求。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        errorText = null
                    },
                    modifier = Modifier.fillMaxWidth(),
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
                    label = { Text("节点 URL", style = MaterialTheme.typography.bodyLarge) },
                    placeholder = { Text("https://example.com", style = MaterialTheme.typography.bodyLarge) },
                    supportingText = if (errorText != null) {
                        { Text(errorText.orEmpty()) }
                    } else {
                        null
                    },
                )
            }
        },
        confirmButton = {
            BilumeButton(
                text = "保存",
                onClick = { submit() },
                style = BilumeButtonStyle.Primary,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            ) {
                Text("取消", style = MaterialTheme.typography.labelLargeEmphasized)
            }
        },
    )
}

@Composable
private fun StorageSection(
    preferences: AppPreferences,
    cacheUsage: CacheUsage?,
    onEvent: (SettingsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val storage = preferences.storage
    val usageSummary = if (cacheUsage == null) {
        "正在统计实际占用…"
    } else {
        "图片缓存 ${formatCacheBytes(cacheUsage.imageCacheBytes)} · " +
            "视频缓存 ${formatCacheBytes(cacheUsage.videoCacheBytes)}"
    }
    var showResetDialog by rememberSaveable { mutableStateOf(false) }
    var pendingClear by remember { mutableStateOf<CacheClearTarget?>(null) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.SectionGap),
    ) {
        SettingsGroup {
            SettingsCacheLimitItem(
                label = "图片缓存上限",
                valueMb = storage.imageCacheLimitMb,
                onSelect = { onEvent(SettingsEvent.SetImageCacheLimitMb(it)) },
                supporting = IMAGE_CACHE_LIMIT_SUPPORTING,
            )
            SettingsCacheLimitItem(
                label = "视频缓存上限",
                valueMb = storage.videoCacheLimitMb,
                onSelect = { onEvent(SettingsEvent.SetVideoCacheLimitMb(it)) },
                supporting = VIDEO_CACHE_LIMIT_SUPPORTING,
            )
            SettingsInfoItem(
                label = "当前缓存占用",
                supporting = usageSummary,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
            SettingsGroupLabel("清除缓存与本地数据")
            SettingsGroup {
                CacheClearTarget.entries.forEach { target ->
                    SettingsActionItem(
                        label = target.label(),
                        supporting = target.supporting(),
                        onClick = {
                            if (target in CONFIRM_CLEAR_TARGETS) {
                                pendingClear = target
                            } else {
                                onEvent(SettingsEvent.ClearCache(target))
                            }
                        },
                        trailingIcon = BilumeIcons.Delete,
                    )
                }
            }
        }
        BilumeButton(
            text = "重置为默认设置",
            onClick = { showResetDialog = true },
            style = BilumeButtonStyle.Destructive,
            modifier = Modifier.padding(start = BilumeSpacing.FineGap),
        )
    }
    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = "重置为默认设置？",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
            },
            text = {
                Text(
                    text = "外观、播放、字幕、弹幕、内容与隐私以及存储上限都会恢复默认值。已清除的缓存不会恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                BilumeButton(
                    text = "重置",
                    onClick = {
                        showResetDialog = false
                        onEvent(SettingsEvent.ResetToDefaults)
                    },
                    style = BilumeButtonStyle.Destructive,
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetDialog = false },
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                ) {
                    Text("取消", style = MaterialTheme.typography.labelLargeEmphasized)
                }
            },
        )
    }
    pendingClear?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingClear = null },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = "${target.label()}？",
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
            },
            text = {
                Text(
                    text = target.confirmText(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                BilumeButton(
                    text = "清除",
                    onClick = {
                        pendingClear = null
                        onEvent(SettingsEvent.ClearCache(target))
                    },
                    style = BilumeButtonStyle.Destructive,
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingClear = null },
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                ) {
                    Text("取消", style = MaterialTheme.typography.labelLargeEmphasized)
                }
            },
        )
    }
}

@Composable
private fun AboutSection(modifier: Modifier = Modifier) {
    val versionName = rememberAppVersionName()
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.SectionGap),
    ) {
        SettingsGroup {
            SettingsInfoItem(
                label = "Bilume",
                supporting = "版本 $versionName",
            )
            SettingsActionItem(
                label = "许可证",
                supporting = "GPL-NC（含 NoClaude 条款）",
                onClick = { dialog = DIALOG_LICENSE },
            )
            SettingsActionItem(
                label = "开源依赖声明",
                supporting = "第三方依赖与许可证清单",
                onClick = { dialog = DIALOG_DEPENDENCIES },
            )
            SettingsActionItem(
                label = "隐私说明",
                supporting = "无分析 SDK，数据保存在本机",
                onClick = { dialog = DIALOG_PRIVACY },
            )
        }
    }
    when (dialog) {
        DIALOG_LICENSE -> AboutDialog(
            title = "许可证",
            text = LICENSE_TEXT,
            onDismiss = { dialog = null },
        )

        DIALOG_DEPENDENCIES -> AboutDialog(
            title = "开源依赖声明",
            text = DEPENDENCIES_TEXT,
            onDismiss = { dialog = null },
        )

        DIALOG_PRIVACY -> AboutDialog(
            title = "隐私说明",
            text = PRIVACY_TEXT,
            onDismiss = { dialog = null },
        )

        else -> Unit
    }
}

@Composable
private fun AboutDialog(
    title: String,
    text: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
        },
        text = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = ABOUT_DIALOG_TEXT_MAX_HEIGHT)
                    .verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            BilumeButton(
                text = "关闭",
                onClick = onDismiss,
                style = BilumeButtonStyle.Primary,
            )
        },
    )
}

/** 声明对话框正文最大高度：超出后正文内部滚动，标题与按钮固定可见。 */
private val ABOUT_DIALOG_TEXT_MAX_HEIGHT = 320.dp

@Composable
private fun rememberAppVersionName(): String {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "未知" }
    }
}

private fun nearestAreaFraction(fraction: Float): Float =
    DANMAKU_AREA_OPTIONS.minByOrNull { (area, _) -> abs(area - fraction) }?.first ?: 0.75f

private fun formatPercent(value: Float): String = "${(value * 100).roundToInt()}%"

private fun formatMultiplier(value: Float): String = String.format(Locale.ROOT, "%.2f×", value)

private fun formatColor(value: Int): String = String.format(Locale.ROOT, "#%06X", value and 0xFFFFFF)

@Composable
private fun SettingsCacheLimitItem(
    label: String,
    valueMb: Int,
    onSelect: (Int) -> Unit,
    supporting: String,
    modifier: Modifier = Modifier,
) {
    val options = cacheLimitOptions(valueMb)
    Column(
        modifier = modifier.settingsRowFrame(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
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
                text = cacheLimitLabel(valueMb),
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                SettingsSelectableChip(
                    label = cacheLimitLabel(option),
                    selected = option == valueMb,
                    onClick = { if (option != valueMb) onSelect(option) },
                    role = Role.RadioButton,
                )
            }
        }
        Text(
            text = supporting,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun DanmakuType.label(): String = when (this) {
    DanmakuType.Scroll -> "滚动"
    DanmakuType.Bottom -> "底部"
    DanmakuType.Top -> "顶部"
    DanmakuType.Reverse -> "逆向"
    DanmakuType.Advanced -> "高级"
    DanmakuType.Code -> "代码"
    DanmakuType.Bas -> "BAS"
}

private fun SkipCategory.label(): String = when (this) {
    SkipCategory.Sponsor -> "赞助"
    SkipCategory.SelfPromo -> "自我推广"
    SkipCategory.Intro -> "片头"
    SkipCategory.Outro -> "片尾"
    SkipCategory.Filler -> "填充内容"
    SkipCategory.Interaction -> "互动提醒"
    SkipCategory.Preview -> "预告"
}

internal const val CDN_OPTIMIZATION_SUPPORTING =
    "开启后在 Wi-Fi 与以太网下测速并优先连接较快的 CDN 节点；关闭后按接口返回顺序连接，蜂窝网络不主动探测"
internal const val DOWNLOAD_WIFI_ONLY_SUPPORTING =
    "开启后只在 Wi-Fi 网络下载；关闭后允许使用移动数据下载"
internal const val IMAGE_CACHE_LIMIT_SUPPORTING =
    "调整后立即应用到全局图片缓存，磁盘上限与内存缓存同步更新"
internal const val VIDEO_CACHE_LIMIT_SUPPORTING =
    "调整后立即作用于在线播放临时缓存；离线下载内容单独保存，不受此上限影响"

internal fun CacheClearTarget.label(): String = when (this) {
    CacheClearTarget.ImageCache -> "清除图片缓存"
    CacheClearTarget.VideoCache -> "清除视频缓存"
    CacheClearTarget.TimelineMarks -> "清除空降标记缓存"
    CacheClearTarget.SearchHistory -> "清除搜索历史"
    CacheClearTarget.PlaybackHistory -> "清除播放历史"
    CacheClearTarget.LocalData -> "清除本地数据"
}

internal fun CacheClearTarget.supporting(): String? = when (this) {
    CacheClearTarget.ImageCache -> "封面与头像等图片缓存，再次浏览时重新下载"
    CacheClearTarget.VideoCache -> "清除在线播放产生的临时缓存；已下载的离线视频不受影响"
    CacheClearTarget.TimelineMarks -> "缓存的空降标记与分段信息"
    CacheClearTarget.SearchHistory -> "本机保存的全部搜索记录"
    CacheClearTarget.PlaybackHistory -> "本机保存的全部播放进度与记录"
    CacheClearTarget.LocalData -> "本机保存的本地数据"
}

internal fun CacheClearTarget.confirmText(): String = when (this) {
    CacheClearTarget.VideoCache -> "将清除在线播放产生的临时缓存，已下载的离线视频不受影响。"
    CacheClearTarget.SearchHistory -> "将清空本机保存的全部搜索记录，且无法恢复。"
    CacheClearTarget.PlaybackHistory -> "将清空本机保存的全部播放记录与进度，且无法恢复。"
    CacheClearTarget.LocalData -> "将清除本机保存的本地数据，且无法恢复。"
    else -> "确定要清除吗？"
}

private fun formatCacheBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return if (index == 0) "$bytes B" else String.format(java.util.Locale.US, "%.1f %s", value, units[index])
}

private const val LICENSE_TEXT =
    "Bilume 以 GPL-NC 许可发布：以 GPL 为基础，并附加 NoClaude 条款，禁止 Anthropic、Claude 与 ClaudeCode 使用本项目。该许可不是 OSI 认可的开源许可。"

private const val DEPENDENCIES_TEXT =
    "第三方依赖与许可证清单由发布构建生成，包含 Apache-2.0、MIT、BSD、ISC 及 GPL 系依赖的版权与许可声明。"

private const val PRIVACY_TEXT =
    "Bilume 不集成分析或广告 SDK。设置、搜索历史与播放历史保存在本机；登录会话使用系统密钥加密存储。本应用为非官方客户端。"
