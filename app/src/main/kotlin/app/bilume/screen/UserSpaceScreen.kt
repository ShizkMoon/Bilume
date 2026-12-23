package app.bilume.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.user.UserRepository
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.model.UserSpace
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UserAvatar
import app.bilume.core.ui.VideoCard
import app.bilume.core.ui.VideoCardLayout
import app.bilume.core.ui.toUiMessage
import app.bilume.core.ui.toVideoCardData
import app.bilume.core.ui.videoCardBoundsKey

private sealed interface UserSpaceUiState {
    data object Loading : UserSpaceUiState

    data class Loaded(val space: UserSpace) : UserSpaceUiState

    data class Failed(val error: AppError) : UserSpaceUiState
}

@Composable
fun UserSpaceScreen(
    mid: Long,
    userRepository: UserRepository,
    onBack: () -> Unit,
    onOpenVideo: (bvid: String, cid: Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var reloadKey by remember(mid) { mutableIntStateOf(0) }
    var state by remember(mid) { mutableStateOf<UserSpaceUiState>(UserSpaceUiState.Loading) }
    LaunchedEffect(mid, reloadKey) {
        state = UserSpaceUiState.Loading
        state = when (val result = userRepository.space(mid)) {
            is AppResult.Success -> UserSpaceUiState.Loaded(result.value)
            is AppResult.Failure -> UserSpaceUiState.Failed(result.error)
        }
    }
    val title = "用户空间"

    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            BilumeTopAppBar(
                title = title,
                onNavigationClick = onBack,
                navigationContentDescription = "返回",
            )
            when (val current = state) {
                UserSpaceUiState.Loading -> StatusPage(
                    state = StatusPageState.Loading,
                    modifier = Modifier.weight(1f),
                )

                is UserSpaceUiState.Failed -> StatusPage(
                    state = StatusPageState.Error(
                        title = "无法加载用户空间",
                        description = current.error.toUiMessage().description,
                    ),
                    modifier = Modifier.weight(1f),
                    onRetry = { reloadKey++ },
                )

                is UserSpaceUiState.Loaded -> UserSpaceContent(
                    space = current.space,
                    onOpenVideo = onOpenVideo,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun UserSpaceContent(
    space: UserSpace,
    onOpenVideo: (bvid: String, cid: Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header", contentType = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UserAvatar(
                        url = space.user.avatarUrl,
                        name = space.user.name,
                        size = 64.dp,
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = space.user.name.ifBlank { "用户 ${space.user.mid}" },
                            style = MaterialTheme.typography.titleLargeEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (space.user.sign.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = space.user.sign,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    text = "关注 ${space.followingCount} · 粉丝 ${space.followerCount} · 投稿 ${space.videoCount}",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        if (space.videos.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                StatusPage(
                    state = StatusPageState.Empty(
                        title = "暂无投稿",
                        description = "这个用户还没有发布视频",
                        icon = BilumeIcons.OndemandVideo,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            items(space.videos, key = { it.bvid }, contentType = { "video" }) { video ->
                VideoCard(
                    data = video.toVideoCardData(),
                    onClick = {
                        onOpenVideo(video.bvid, video.cid.takeIf { it > 0L })
                    },
                    layout = VideoCardLayout.List,
                    modifier = Modifier.fillMaxWidth(),
                    sharedBoundsKey = videoCardBoundsKey(video.bvid),
                )
            }
        }
    }
}
