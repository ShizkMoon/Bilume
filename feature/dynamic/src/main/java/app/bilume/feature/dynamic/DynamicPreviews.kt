package app.bilume.feature.dynamic

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.bilume.core.common.AppError
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.model.DynamicItem
import app.bilume.core.model.DynamicStats
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoStat
import app.bilume.core.model.VideoSummary

private const val PreviewNowSec = 1_735_000_000L

private val previewAuthor = UserSummary(
    mid = 1L,
    name = "林间放映室",
    avatarUrl = "",
    level = 5,
    isVip = true,
    vipLabel = "大会员",
)

private val previewVideo = VideoSummary(
    bvid = "BV1xx411c7mD",
    aid = 1001L,
    title = "示例视频标题：用两行文字说明这条视频的内容",
    coverUrl = "",
    durationSec = 253L,
    up = previewAuthor,
    stat = VideoStat(viewCount = 123_456L),
    publishedAtSec = PreviewNowSec - 3_600L,
)

private val previewStats = DynamicStats(
    likeCount = 1234,
    liked = false,
    forwardCount = 12,
    commentCount = 56,
)

private val previewVideoItem = DynamicItem.Video(
    id = "video-1",
    author = previewAuthor,
    publishedAtSec = PreviewNowSec - 1_800L,
    stats = previewStats,
    content = "新视频上线，欢迎在评论区聊聊你的看法。",
    video = previewVideo,
)

private val previewImageItem = DynamicItem.ImageText(
    id = "image-1",
    author = previewAuthor,
    publishedAtSec = PreviewNowSec - 7_200L,
    stats = previewStats,
    content = "今天的片单整理好了，九张图按顺序放。",
    images = (1..9).map { "" },
    title = "周末片单",
)

private val previewTextItem = DynamicItem.Text(
    id = "text-1",
    author = previewAuthor,
    publishedAtSec = PreviewNowSec - 86_400L,
    stats = previewStats,
    content = "这是一条纯文字动态，用来检查长文折叠与展开按钮的排版。".repeat(6),
)

private val previewForwardItem = DynamicItem.Forward(
    id = "forward-1",
    author = previewAuthor,
    publishedAtSec = PreviewNowSec - 3_600L,
    stats = previewStats,
    content = "转发一条值得收藏的动态。",
    original = previewImageItem.copy(id = "image-original"),
)

private val previewArticleItem = DynamicItem.Article(
    id = "article-1",
    author = previewAuthor,
    publishedAtSec = PreviewNowSec - 172_800L,
    stats = previewStats,
    title = "一篇示例文章标题",
    summary = "文章摘要用两到三行文字说明主要内容，不加载网页内容。",
    coverUrl = "",
)

private val previewUnknownItem = DynamicItem.Unknown(
    id = "unknown-1",
    author = previewAuthor,
    publishedAtSec = PreviewNowSec - 10_000L,
    stats = previewStats,
)

@Composable
private fun PreviewCard(item: DynamicItem) {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            DynamicCard(
                card = DynamicCardUi(item = item, stats = item.stats),
                nowSec = PreviewNowSec,
                onUserClick = {},
                onVideoClick = {},
                onCommentClick = {},
                onLikeClick = {},
                onForwardClick = {},
                onFollowClick = {},
                onImageClick = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun DynamicVideoCardPreview() {
    PreviewCard(previewVideoItem.copy(stats = previewStats.copy(liked = true)))
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun DynamicImageTextCardPreview() {
    PreviewCard(previewImageItem)
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun DynamicTextCardPreview() {
    PreviewCard(previewTextItem)
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun DynamicForwardCardPreview() {
    PreviewCard(previewForwardItem)
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun DynamicArticleAndUnknownPreview() {
    BilumeTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DynamicCard(
                    card = DynamicCardUi(item = previewArticleItem, stats = previewArticleItem.stats),
                    nowSec = PreviewNowSec,
                    onUserClick = {},
                    onVideoClick = {},
                    onCommentClick = {},
                    onLikeClick = {},
                    onForwardClick = {},
                    onFollowClick = {},
                    onImageClick = {},
                )
                DynamicCard(
                    card = DynamicCardUi(item = previewUnknownItem, stats = previewUnknownItem.stats),
                    nowSec = PreviewNowSec,
                    onUserClick = {},
                    onVideoClick = {},
                    onCommentClick = {},
                    onLikeClick = {},
                    onForwardClick = {},
                    onFollowClick = {},
                    onImageClick = {},
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 720)
@Composable
private fun DynamicScreenContentPreview() {
    val items = listOf(previewVideoItem, previewImageItem, previewTextItem).map { item ->
        DynamicCardUi(
            item = item,
            stats = item.stats,
            authorFollowed = item.id == previewVideoItem.id,
        )
    }
    BilumeTheme(dynamicColor = false) {
        DynamicScreenContent(
            state = DynamicUiState(items = items, initialized = true),
            snackbarHostState = remember { SnackbarHostState() },
            onRefresh = {},
            onRetry = {},
            onRetryLoadMore = {},
            onVisibleIndexChanged = {},
            onUserClick = {},
            onVideoClick = {},
            onCommentClick = {},
            onLikeClick = {},
            onForwardClick = {},
            onFollowClick = {},
            onLoginClick = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 520)
@Composable
private fun DynamicScreenSkeletonPreview() {
    BilumeTheme(dynamicColor = false) {
        DynamicFeedSkeletonPreviewHost()
    }
}

@Composable
private fun DynamicFeedSkeletonPreviewHost() {
    DynamicScreenContent(
        state = DynamicUiState(initialized = false),
        snackbarHostState = remember { SnackbarHostState() },
        onRefresh = {},
        onRetry = {},
        onRetryLoadMore = {},
        onVisibleIndexChanged = {},
        onUserClick = {},
        onVideoClick = {},
        onCommentClick = {},
        onLikeClick = {},
        onForwardClick = {},
        onFollowClick = {},
        onLoginClick = {},
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 520)
@Composable
private fun DynamicScreenErrorPreview() {
    BilumeTheme(dynamicColor = false) {
        DynamicScreenContent(
            state = DynamicUiState(initialized = true, refreshError = AppError.NetworkUnavailable),
            snackbarHostState = remember { SnackbarHostState() },
            onRefresh = {},
            onRetry = {},
            onRetryLoadMore = {},
            onVisibleIndexChanged = {},
            onUserClick = {},
            onVideoClick = {},
            onCommentClick = {},
            onLikeClick = {},
            onForwardClick = {},
            onFollowClick = {},
            onLoginClick = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 520)
@Composable
private fun DynamicScreenLoginRequiredPreview() {
    BilumeTheme(dynamicColor = false) {
        DynamicScreenContent(
            state = DynamicUiState(loginRequired = true),
            snackbarHostState = remember { SnackbarHostState() },
            onRefresh = {},
            onRetry = {},
            onRetryLoadMore = {},
            onVisibleIndexChanged = {},
            onUserClick = {},
            onVideoClick = {},
            onCommentClick = {},
            onLikeClick = {},
            onForwardClick = {},
            onFollowClick = {},
            onLoginClick = {},
        )
    }
}
