package app.bilume.feature.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.data.action.ActionState
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.model.Comment
import app.bilume.core.model.CommentKind
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoPage
import app.bilume.core.model.VideoStat
import app.bilume.core.model.VideoSummary
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import app.bilume.core.player.SubtitleState
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.player.TimelineMarkSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private val PREVIEW_UP = UserSummary(
    mid = 1001L,
    name = "示例 UP 主",
    avatarUrl = "",
    level = 6,
    isVip = true,
    vipLabel = "年度大会员",
    sign = "预览用签名",
)

private val PREVIEW_PAGES = listOf(
    VideoPage(cid = 2001L, page = 1, title = "开场", durationSec = 600L),
    VideoPage(cid = 2002L, page = 2, title = "正片", durationSec = 600L),
)

private val PREVIEW_DETAIL = VideoDetail(
    bvid = "BV1xx411c7mD",
    aid = 123456L,
    cid = 2001L,
    title = "示例视频标题：用 Material 3 Expressive 构建播放页",
    coverUrl = "",
    description = "这是无网络预览使用的示例简介，包含展开与收起状态。\n第二行说明文字。",
    durationSec = 600L,
    publishedAtSec = 1_700_000_000L,
    up = PREVIEW_UP,
    stat = VideoStat(
        viewCount = 123_456L,
        danmakuCount = 2_345L,
        likeCount = 9_876L,
        coinCount = 1_234L,
        favoriteCount = 3_456L,
        shareCount = 567L,
        replyCount = 890L,
    ),
    pages = PREVIEW_PAGES,
    related = listOf(
        VideoSummary(
            bvid = "BV1yy411c7mE",
            aid = 123457L,
            cid = 2003L,
            title = "相关推荐示例",
            coverUrl = "",
            durationSec = 420L,
            up = PREVIEW_UP,
            stat = VideoStat(viewCount = 50_000L, danmakuCount = 300L),
            publishedAtSec = 1_700_100_000L,
            description = "",
            progressMs = 0L,
        ),
    ),
    categoryName = "科技",
)

private val PREVIEW_COMMENT = Comment(
    rpid = 9001L,
    oid = 123456L,
    rootId = 0L,
    parentId = 0L,
    author = UserSummary(
        mid = 2001L,
        name = "示例观众",
        avatarUrl = "",
        level = 5,
        isVip = false,
        vipLabel = "",
        sign = "",
    ),
    content = "预览评论：界面使用 MaterialTheme token，没有网络请求。",
    likeCount = 128,
    liked = false,
    replyCount = 3,
    replies = emptyList(),
    isPinned = true,
    createdAtSec = 1_700_000_500L,
    kind = CommentKind.Text,
    rawType = null,
)

private val PREVIEW_UI_STATE = VideoUiState(
    bvid = PREVIEW_DETAIL.bvid,
    detail = PREVIEW_DETAIL,
    detailLoading = false,
    related = PREVIEW_DETAIL.related,
    selectedCid = PREVIEW_PAGES.first().cid,
    selectedPage = 1,
    actionState = ActionState(
        likeCount = 44_000,
        coinCount = 12_300,
        favoriteCount = 8_100,
        forwardCount = 1_200,
    ),
    upActionState = ActionState(followerCount = 88_000),
    isLoggedIn = true,
    timelineMarks = listOf(
        TimelineMark(
            startMs = 0L,
            endMs = 30_000L,
            kind = TimelineMarkKind.Intro,
            label = "开场",
            source = TimelineMarkSource.ViewPoints,
        ),
        TimelineMark(
            startMs = 120_000L,
            endMs = 150_000L,
            kind = TimelineMarkKind.Sponsor,
            label = "赞助片段",
            source = TimelineMarkSource.SponsorBlock,
        ),
    ),
)

private class PreviewPlayerEngine : PlayerEngine {
    override val isPlaying: StateFlow<Boolean> = MutableStateFlow(true)
    override fun currentPositionMs(): Long = 42_000L
    override val state: StateFlow<PlayerState> = MutableStateFlow(
        PlayerState.Ready(
            durationMs = 600_000L,
            playWhenReady = true,
            isPlaying = true,
            isBuffering = false,
            speed = 1f,
        ),
    )
    override val positionMs: StateFlow<Long> = MutableStateFlow(42_000L)
    override val durationMs: Long = 600_000L
    override fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) = Unit
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun setSpeed(speed: Float) = Unit
    override fun setVolume(volume: Float) = Unit
    override fun release() = Unit
}

@Preview(name = "Video info light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun VideoInfoPreview() {
    BilumeTheme {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            VideoInfoSection(
                uiState = PREVIEW_UI_STATE,
                onPageSelected = {},
                onUserClick = {},
                onToggleLike = {},
                onAddCoin = {},
                onToggleFavorite = {},
                onForward = {},
                onShare = {},
                onToggleFollow = {},
            )
        }
    }
}

@Preview(name = "Video player", widthDp = 640, heightDp = 360, showBackground = true)
@Composable
private fun VideoPlayerPreview() {
    BilumeTheme {
        val engine = PreviewPlayerEngine()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
        ) {
            VideoPlayerPane(
                engine = engine,
                playerState = engine.state.value,
                positionMs = engine.positionMs,
                uiState = PREVIEW_UI_STATE,
                subtitleState = SubtitleState(),
                danmakuConfig = DanmakuConfig(),
                danmakuSegments = emptyMap(),
                currentDanmakuSegment = 0,
                skippableMark = PREVIEW_UI_STATE.timelineMarks.lastOrNull(),
                controlsVisible = true,
                onControlsVisibleChange = {},
                locked = false,
                onLockedChange = {},
                isFullscreen = false,
                onToggleFullscreen = {},
                inPip = false,
                actions = PlayerActions(),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Preview(name = "Video comments page", widthDp = 412, heightDp = 640, showBackground = true)
@Composable
private fun VideoCommentsPreview() {
    BilumeTheme {
        VideoCommentsPage(
            state = CommentSheetUiState(
                visible = true,
                items = listOf(PREVIEW_COMMENT),
                initialized = true,
            ),
            isLoggedIn = true,
            upAuthorMid = PREVIEW_UP.mid,
            onSortChange = {},
            onRefresh = {},
            onLoadMore = {},
            onDraftChange = {},
            onSend = {},
            onLike = {},
            onDislike = {},
            onReplyTarget = {},
            onLogin = {},
            listState = rememberLazyListState(),
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        )
    }
}
