package app.bilume.feature.dynamic

import android.content.ActivityNotFoundException
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.model.CommentTarget
import app.bilume.core.model.DynamicItem
import app.bilume.core.model.DynamicStats
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoStat
import app.bilume.core.model.VideoSummary
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h2400dp")
class DynamicScreenClickTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val snackbarHostState = SnackbarHostState()

    private class RecordingUriHandler(
        private val failingUrls: Set<String> = emptySet(),
    ) : UriHandler {
        val opened = mutableListOf<String>()
        var attempts = 0

        override fun openUri(uri: String) {
            attempts += 1
            if (uri in failingUrls) throw ActivityNotFoundException("no activity for $uri")
            opened += uri
        }
    }

    private fun author(mid: Long = 42L) = UserSummary(
        mid = mid,
        name = "测试作者",
        avatarUrl = "https://127.0.0.1:1/avatar.jpg",
    )

    private fun videoItem(
        id: String = "video-1",
        content: String = "视频动态正文",
        bvid: String = "BV1xx411c7mD",
    ) = DynamicItem.Video(
        id = id,
        author = author(),
        publishedAtSec = 1_700_000_000L,
        stats = DynamicStats(likeCount = 12, forwardCount = 3, commentCount = 4),
        content = content,
        video = VideoSummary(
            bvid = bvid,
            aid = 100L,
            title = "示例视频",
            coverUrl = "https://127.0.0.1:1/cover.jpg",
            durationSec = 120L,
            up = author(),
            stat = VideoStat(viewCount = 1000L),
        ),
        commentTarget = CommentTarget(oid = 9001L, type = 11),
    )

    private fun imageTextItem(
        id: String = "image-1",
        images: List<String> = listOf(
            "",
            "https://127.0.0.1:1/a.jpg",
            "file:///bad",
            "https://127.0.0.1:1/b.jpg",
        ),
    ) = DynamicItem.ImageText(
        id = id,
        author = author(),
        publishedAtSec = 1_700_000_000L,
        stats = DynamicStats(likeCount = 2, forwardCount = 0, commentCount = 1),
        content = "图文动态正文",
        images = images,
        title = "图文标题",
        commentTarget = CommentTarget(oid = 9002L, type = 11),
    )

    private fun articleItem(
        id: String = "article-1",
        url: String? = "https://example.com/article",
    ) = DynamicItem.Article(
        id = id,
        author = author(),
        publishedAtSec = 1_700_000_000L,
        stats = DynamicStats(likeCount = 5, forwardCount = 1, commentCount = 5),
        title = "示例文章",
        summary = "文章摘要",
        coverUrl = "https://127.0.0.1:1/article.jpg",
        url = url,
        commentTarget = CommentTarget(oid = 9003L, type = 12),
    )

    private fun card(item: DynamicItem) = DynamicCardUi(item = item, stats = item.stats)

    private fun setContent(
        state: DynamicUiState,
        uriHandler: UriHandler = RecordingUriHandler(),
        onUserClick: (Long) -> Unit = {},
        onVideoClick: (String) -> Unit = {},
        onCommentClick: (CommentTarget) -> Unit = {},
        onLikeClick: (DynamicItem) -> Unit = {},
        onForwardClick: (DynamicItem) -> Unit = {},
        onFollowClick: (DynamicItem) -> Unit = {},
        onArticleClick: ((String) -> Unit)? = null,
        onLinkClick: ((String) -> Unit)? = null,
    ) {
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                    DynamicScreenContent(
                        state = state,
                        snackbarHostState = snackbarHostState,
                        onRefresh = {},
                        onRetry = {},
                        onRetryLoadMore = {},
                        onVisibleIndexChanged = {},
                        onUserClick = onUserClick,
                        onVideoClick = onVideoClick,
                        onCommentClick = onCommentClick,
                        onLikeClick = onLikeClick,
                        onForwardClick = onForwardClick,
                        onFollowClick = onFollowClick,
                        onLoginClick = {},
                        onArticleClick = onArticleClick,
                        onLinkClick = onLinkClick,
                    )
                }
            }
        }
    }

    @Test
    fun `video card dispatches every click callback and toggles expand safely`() {
        val userClicks = mutableListOf<Long>()
        val videoClicks = mutableListOf<String>()
        val commentClicks = mutableListOf<CommentTarget>()
        val likeClicks = mutableListOf<DynamicItem>()
        val forwardClicks = mutableListOf<DynamicItem>()
        val followClicks = mutableListOf<DynamicItem>()
        val longContent = (1..12).joinToString("\n") { "第 $it 行很长的视频动态正文内容" } +
            "\nhttps://example.com/read-more"
        val item = videoItem(content = longContent)
        setContent(
            state = DynamicUiState(items = listOf(card(item)), initialized = true),
            onUserClick = { userClicks += it },
            onVideoClick = { videoClicks += it },
            onCommentClick = { commentClicks += it },
            onLikeClick = { likeClicks += it },
            onForwardClick = { forwardClicks += it },
            onFollowClick = { followClicks += it },
        )

        composeRule.onNodeWithTag("dynamic-author").performClick()
        composeRule.onNodeWithTag("dynamic-follow").performClick()
        composeRule.onNodeWithTag("dynamic-video").performClick()
        composeRule.onNodeWithTag("dynamic-comment").performClick()
        composeRule.onNodeWithTag("dynamic-like").performClick()
        composeRule.onNodeWithTag("dynamic-forward").performClick()
        composeRule.onNodeWithTag("dynamic-expand").assertTextContains("展开").performClick()
        composeRule.onNodeWithTag("dynamic-expand").assertTextContains("收起").performClick()
        composeRule.onNodeWithTag("dynamic-expand").assertTextContains("展开")

        assertEquals(listOf(42L), userClicks)
        assertEquals(listOf<DynamicItem>(item), followClicks)
        assertEquals(listOf("BV1xx411c7mD"), videoClicks)
        assertEquals(listOf(CommentTarget(oid = 9001L, type = 11)), commentClicks)
        assertEquals(listOf<DynamicItem>(item), likeClicks)
        assertEquals(listOf<DynamicItem>(item), forwardClicks)
    }

    @Test
    fun `image card opens viewer only for valid urls and resets after dismissal`() {
        val item = imageTextItem()
        setContent(
            state = DynamicUiState(items = listOf(card(item)), initialized = true),
        )

        composeRule.onAllNodesWithTag("dynamic-image")[0].performClick()
        composeRule.onAllNodesWithTag("dynamic-image-viewer").assertCountEquals(0)

        composeRule.onAllNodesWithTag("dynamic-image")[1].performClick()
        composeRule.onNodeWithTag("dynamic-image-viewer").assertExists()
        composeRule.onNodeWithContentDescription("关闭大图").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("dynamic-image-viewer").assertCountEquals(0)

        composeRule.onAllNodesWithTag("dynamic-image")[2].performClick()
        composeRule.onAllNodesWithTag("dynamic-image-viewer").assertCountEquals(0)

        composeRule.onAllNodesWithTag("dynamic-image")[3].performClick()
        composeRule.onNodeWithTag("dynamic-image-viewer").assertExists()
        composeRule.onNodeWithContentDescription("动态大图").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("dynamic-image-viewer").assertCountEquals(0)
    }

    @Test
    fun `valid article opens through the external handler`() {
        val uriHandler = RecordingUriHandler()
        setContent(
            state = DynamicUiState(items = listOf(card(articleItem())), initialized = true),
            uriHandler = uriHandler,
        )

        composeRule.onNodeWithTag("dynamic-article").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("https://example.com/article"), uriHandler.opened)
    }

    @Test
    fun `article callback receives the url when supplied`() {
        val clicks = mutableListOf<String>()
        setContent(
            state = DynamicUiState(items = listOf(card(articleItem())), initialized = true),
            onArticleClick = { clicks += it },
        )

        composeRule.onNodeWithTag("dynamic-article").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("https://example.com/article"), clicks)
    }

    @Test
    fun `invalid article scheme shows a snackbar without crashing`() {
        val uriHandler = RecordingUriHandler()
        setContent(
            state = DynamicUiState(
                items = listOf(card(articleItem(url = "javascript:alert(1)"))),
                initialized = true,
            ),
            uriHandler = uriHandler,
        )

        composeRule.onNodeWithTag("dynamic-article").performClick()
        composeRule.waitForIdle()

        assertEquals(0, uriHandler.attempts)
        assertTrue(uriHandler.opened.isEmpty())
        composeRule.onNodeWithText("无法打开文章链接").assertExists()
    }

    @Test
    fun `uri handler failure shows a snackbar without crashing`() {
        val url = "https://example.com/boom"
        val uriHandler = RecordingUriHandler(failingUrls = setOf(url))
        setContent(
            state = DynamicUiState(items = listOf(card(articleItem(url = url))), initialized = true),
            uriHandler = uriHandler,
        )

        composeRule.onNodeWithTag("dynamic-article").performClick()
        composeRule.waitForIdle()

        assertEquals(1, uriHandler.attempts)
        assertTrue(uriHandler.opened.isEmpty())
        composeRule.onNodeWithText("无法打开文章链接").assertExists()
    }

    @Test
    fun `inline content link uses the guarded opener`() {
        val uriHandler = RecordingUriHandler()
        val item = DynamicItem.Text(
            id = "link-1",
            author = author(),
            publishedAtSec = 1_700_000_000L,
            content = "https://example.com/inline",
        )
        setContent(
            state = DynamicUiState(items = listOf(card(item)), initialized = true),
            uriHandler = uriHandler,
        )

        composeRule.onNodeWithText("https://example.com/inline").performTouchInput { click() }
        composeRule.waitForIdle()

        assertEquals(listOf("https://example.com/inline"), uriHandler.opened)
    }

    @Test
    fun `feed with duplicate ids and empty fields renders and scrolls without key conflicts`() {
        val items = listOf(
            DynamicItem.Video(
                id = "dup",
                author = UserSummary(),
                content = "",
                video = VideoSummary(),
            ),
            DynamicItem.ImageText(
                id = "dup",
                author = UserSummary(),
                images = listOf("", "file:///bad"),
                title = null,
            ),
            DynamicItem.Text(id = "dup", author = UserSummary(), content = ""),
            DynamicItem.Article(
                id = "dup",
                author = UserSummary(),
                title = "",
                summary = "",
                coverUrl = null,
                url = null,
            ),
            DynamicItem.Forward(
                id = "dup",
                author = UserSummary(),
                content = "",
                original = null,
                originalUnavailable = true,
            ),
            DynamicItem.Unknown(id = "dup", author = UserSummary(), rawType = "8"),
            DynamicItem.Text(id = "dup", author = UserSummary(), content = "https://example.com/dup"),
        )
        val uriHandler = RecordingUriHandler()
        setContent(
            state = DynamicUiState(items = items.map(::card), initialized = true),
            uriHandler = uriHandler,
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dynamic-feed")
            .performScrollToNode(hasTestTag("dynamic-card-text:dup:6"))
        composeRule.onNodeWithText("https://example.com/dup").performTouchInput { click() }
        composeRule.waitForIdle()

        assertEquals(listOf("https://example.com/dup"), uriHandler.opened)
        composeRule.onNodeWithText("暂不支持展示这条动态").assertExists()
        composeRule.onNodeWithText("原动态已删除或不可见").assertExists()
    }

    @Test
    fun `empty author video and comment targets disable actions without crashing`() {
        val item = DynamicItem.Video(
            id = "",
            author = UserSummary(mid = 0L),
            content = "",
            video = VideoSummary(bvid = "   "),
            commentTarget = CommentTarget(oid = 0L, type = 0),
        )
        setContent(
            state = DynamicUiState(items = listOf(card(item)), initialized = true),
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dynamic-author").assertIsNotEnabled()
        composeRule.onNodeWithTag("dynamic-video").assertIsNotEnabled()
        composeRule.onAllNodesWithTag("dynamic-comment").assertCountEquals(0)
        composeRule.onAllNodesWithTag("dynamic-forward").assertCountEquals(0)
        composeRule.onAllNodesWithTag("dynamic-follow").assertCountEquals(0)
    }
}
