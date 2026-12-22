package app.bilume.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeTheme

private val previewVideo = VideoCardData(
    id = "BV1xx411c7mD",
    title = "示例视频标题：用两行文字说明这条视频的内容",
    coverUrl = "",
    upName = "示例 UP 主",
    playCount = 123_456L,
    durationSec = 253L,
)

private val previewErrorMessage = UiMessage(
    title = "网络不可用",
    description = "检查网络连接后重试",
    canRetry = true,
    nextAction = UiNextAction.CheckNetwork,
)

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun VideoCardGridPreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                VideoCard(
                    data = previewVideo,
                    onClick = {},
                    modifier = Modifier.weight(1f),
                )
                VideoCard(
                    data = previewVideo.copy(id = "BV2", title = "第二条视频"),
                    onClick = {},
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun VideoCardListPreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                VideoCard(
                    data = previewVideo,
                    onClick = {},
                    layout = VideoCardLayout.List,
                )
                VideoCard(
                    data = previewVideo.copy(id = "BV2", title = "另一条视频", durationSec = 3725L),
                    onClick = {},
                    layout = VideoCardLayout.List,
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun UserAvatarPreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                UserAvatar(url = "", name = "林")
                UserAvatar(url = null, name = "程序员", contentDescription = "程序员的头像")
                UserAvatar(url = "", name = "", size = 24.dp, contentDescription = "回复者")
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 420)
@Composable
private fun StatusPagePreviews() {
    BilumeTheme(dynamicColor = false) {
        Column(modifier = Modifier.fillMaxWidth()) {
            StatusPage(
                state = StatusPageState.Offline(),
                onRetry = {},
                modifier = Modifier.weight(1f),
            )
            StatusPage(
                state = StatusPageState.Empty(
                    title = "还没有收藏",
                    description = "去视频页点收藏",
                ),
                modifier = Modifier.weight(1f),
            )
            StatusPage(
                state = StatusPageState.Error(
                    title = previewErrorMessage.title,
                    description = previewErrorMessage.description,
                ),
                onRetry = {},
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun RichTextPreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            RichText(
                text = "简介里的链接：https://b23.tv/BV1xx411c7mD，非链接 http://legacy.example.com/page 以及 javascript:alert(1)。",
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun SectionHeaderPreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SectionHeader(
                title = "继续观看",
                subtitle = "最近 10 条记录",
                actionLabel = "查看全部",
                onActionClick = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun SkeletonGridPreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SkeletonGrid(
                columns = 2,
                rows = 2,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun SkeletonListPreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SkeletonGrid(
                columns = 1,
                rows = 3,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun VideoDetailSkeletonPreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            VideoDetailSkeleton()
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun BadgePreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SemanticBadge(text = "置顶")
                SemanticBadge(text = "12:34")
                LevelBadge(level = 6)
                LevelBadge(level = 0)
            }
        }
    }
}
