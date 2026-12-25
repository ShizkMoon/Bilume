package app.bilume.feature.bangumi

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.common.AppResult
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.EmbyPlayRequest
import app.bilume.core.designsystem.BilumeCircularProgressIndicator
import app.bilume.core.designsystem.BilumeFixedColors
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.bilumeInitialFocus

/**
 * Emby 直接播放页：先向仓库取得流地址与认证头，再交给 [AnimePlayerScreen] 的直链模式播放。
 *
 * 路由只传 seriesId 与 episodeExternalId，[EmbyPlayRequest.headers] 仅在内存中交给 Media3，
 * 不写入路由状态、不打印日志。加载失败时显示明确原因并支持重试或返回。
 */
@Composable
fun EmbyAnimePlayerScreen(
    repository: AnimeRepository,
    subjectId: Long,
    subjectTitle: String,
    episodeLabel: String,
    episodeSort: Double,
    episodeExternalId: String,
    container: String,
    onBack: () -> Unit,
    danmakuConfig: DanmakuConfig = DanmakuConfig(),
    modifier: Modifier = Modifier,
) {
    var retryKey by remember(episodeExternalId, container) { mutableIntStateOf(0) }
    var request by remember(episodeExternalId, container) { mutableStateOf<EmbyPlayRequest?>(null) }
    var loading by remember(episodeExternalId, container) { mutableStateOf(true) }
    var errorMessage by remember(episodeExternalId, container) { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(episodeExternalId, container, retryKey) {
        loading = true
        errorMessage = null
        when (val result = safeAnimeCall { repository.embyPlayRequest(episodeExternalId, container) }) {
            is AppResult.Success -> {
                request = result.value
                loading = false
            }

            is AppResult.Failure -> {
                request = null
                errorMessage = result.error.toAnimeMessage()
                loading = false
            }
        }
    }

    val media = request
    if (media != null) {
        AnimePlayerScreen(
            repository = repository,
            subjectId = subjectId,
            subjectTitle = subjectTitle,
            episodeLabel = episodeLabel,
            episodeSort = episodeSort,
            ruleId = "",
            ruleName = "Emby",
            matchedTitle = "",
            chapterTitle = "",
            pageUrl = "",
            onBack = onBack,
            danmakuConfig = danmakuConfig,
            directMedia = media,
            modifier = modifier,
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BilumeFixedColors.PlayerBackground)
            .bilumeInitialFocus(focusRequester)
            .semantics { contentDescription = "播放器" }
            .focusable(),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 4.dp, end = 16.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
            ) {
                BilumeIcon(
                    icon = BilumeIcons.ArrowBack,
                    contentDescription = "返回",
                    tint = BilumeFixedColors.PlayerChrome,
                    size = 24.dp,
                )
            }
            Text(
                text = episodeLabel.ifBlank { subjectTitle },
                style = MaterialTheme.typography.titleMedium,
                color = BilumeFixedColors.PlayerChrome,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (loading) {
                BilumeCircularProgressIndicator(
                    modifier = Modifier.size(36.dp),
                    color = BilumeFixedColors.PlayerChrome,
                    strokeWidth = 2.dp,
                    contentDescription = "正在准备播放地址",
                    liveRegion = LiveRegionMode.Polite,
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "正在准备播放地址",
                    style = MaterialTheme.typography.titleMedium,
                    color = BilumeFixedColors.PlayerChrome,
                )
            } else {
                Text(
                    text = "无法获取播放地址",
                    style = MaterialTheme.typography.titleMedium,
                    color = BilumeFixedColors.PlayerChrome,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = errorMessage ?: "检查 Emby 源配置后重试",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BilumeFixedColors.PlayerChrome.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = { retryKey++ },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BilumeFixedColors.PlayerChrome,
                        contentColor = BilumeFixedColors.PlayerBackground,
                    ),
                ) {
                    Text("重试")
                }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onBack,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("返回", color = BilumeFixedColors.PlayerChrome)
                }
            }
        }
    }
}
