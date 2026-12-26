package app.bilume.feature.video

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.bilume.core.data.action.ActionState
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.model.Comment
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoPage
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoCommentDetailUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `video detail shows full title and description without expand button`() {
        val longTitle =
            "这是一个用于验证视频详情标题完整显示并且不会被截断到两行的超长视频标题内容继续延伸直到超过两行所需长度"
        val longDescription = buildString {
            repeat(6) { index ->
                append("这是第${index + 1}段视频简介内容，用来确认简介全文展开显示而不会被折叠，也不会出现折叠或收起控件。")
            }
        }
        val page = VideoPage(cid = 1001L, page = 1, title = "正片", durationSec = 600L)
        val detail = testDetail(title = longTitle, pages = listOf(page))
            .copy(description = longDescription)
        var coined = false
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                Column(
                    modifier = Modifier
                        .width(260.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    VideoInfoSection(
                        uiState = VideoUiState(
                            bvid = detail.bvid,
                            detail = detail,
                            detailLoading = false,
                            selectedCid = page.cid,
                            selectedPage = 1,
                            actionState = ActionState(
                                likeCount = 10,
                                coinCount = 2,
                                favoriteCount = 3,
                            ),
                        ),
                        onPageSelected = {},
                        onUserClick = {},
                        onToggleLike = {},
                        onAddCoin = { coined = true },
                        onToggleFavorite = {},
                        onForward = {},
                        onShare = {},
                        onToggleFollow = {},
                        onDownload = {},
                    )
                }
            }
        }

        val titleLayout = composeRule.onNodeWithText(longTitle).textLayoutResult()
        assertTrue("标题应完整换行显示，实际 ${titleLayout.lineCount} 行", titleLayout.lineCount > 2)
        assertTrue("标题不应被截断", !titleLayout.hasVisualOverflow)
        val descriptionLayout = composeRule.onNodeWithText(longDescription).textLayoutResult()
        assertTrue("简介应完整展开，实际 ${descriptionLayout.lineCount} 行", descriptionLayout.lineCount > 3)
        assertTrue("简介不应被截断", !descriptionLayout.hasVisualOverflow)
        composeRule.onAllNodesWithText("展开简介", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("收起简介", substring = true).assertCountEquals(0)

        composeRule.onNodeWithContentDescription("投币 2").assertExists().performClick()
        composeRule.runOnIdle { assertTrue(coined) }
        composeRule.onNodeWithContentDescription("点赞 10").assertExists()
        composeRule.onNodeWithContentDescription("收藏 3").assertExists()
    }

    @Test
    fun `coin state follows coined flag instead of coin count`() {
        val page = VideoPage(cid = 1001L, page = 1, title = "正片", durationSec = 600L)
        val detail = testDetail(pages = listOf(page))
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                var action by remember {
                    mutableStateOf(
                        ActionState(likeCount = 10, coinCount = 2, favoriteCount = 3, coined = false),
                    )
                }
                Column(modifier = Modifier.width(360.dp)) {
                    VideoInfoSection(
                        uiState = VideoUiState(
                            bvid = detail.bvid,
                            detail = detail,
                            detailLoading = false,
                            selectedCid = page.cid,
                            selectedPage = 1,
                            actionState = action,
                        ),
                        onPageSelected = {},
                        onUserClick = {},
                        onToggleLike = {},
                        onAddCoin = {
                            action = action.copy(coinCount = action.coinCount + 1, coined = true)
                        },
                        onToggleFavorite = {},
                        onForward = {},
                        onShare = {},
                        onToggleFollow = {},
                    )
                }
            }
        }

        composeRule.onNodeWithContentDescription("投币 2")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "未投币"))
        composeRule.onNodeWithContentDescription("投币 2").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("投币 3")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已投币"))
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp")
    fun `action bar labels stay visible on narrow large font layout`() {
        val page = VideoPage(cid = 1001L, page = 1, title = "正片", durationSec = 600L)
        val detail = testDetail(pages = listOf(page))
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 1.2f),
            ) {
                BilumeTheme(dynamicColor = false) {
                    var added by remember { mutableStateOf(false) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        VideoInfoSection(
                            uiState = VideoUiState(
                                bvid = detail.bvid,
                                detail = detail,
                                detailLoading = false,
                                selectedCid = page.cid,
                                selectedPage = 1,
                                actionState = ActionState(
                                    likeCount = 10,
                                    coinCount = 2,
                                    favoriteCount = 3,
                                ),
                                watchLaterAdded = added,
                            ),
                            onPageSelected = {},
                            onUserClick = {},
                            onToggleLike = {},
                            onAddCoin = {},
                            onToggleFavorite = {},
                            onForward = { added = !added },
                            onShare = {},
                            onToggleFollow = {},
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithContentDescription("稍后再看")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "未加入稍后再看"))
        listOf("10", "2", "3", "稍后", "分享", "下载").forEach { label ->
            val layout = composeRule.onAllNodesWithText(label, useUnmergedTree = true)
                .onFirst()
                .textLayoutResult()
            val ellipsized = layout.lineCount > 0 && layout.isLineEllipsized(layout.lineCount - 1)
            assertTrue(
                "标签 $label 不应被省略 size=${layout.size} lineCount=${layout.lineCount} ellipsized=$ellipsized",
                !ellipsized && layout.lineCount == 1,
            )
        }

        composeRule.onNodeWithContentDescription("稍后再看").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("稍后再看")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已加入稍后再看"))
        val addedLayout = composeRule.onAllNodesWithText("已加入", useUnmergedTree = true)
            .onFirst()
            .textLayoutResult()
        assertTrue(
            "已加入标签不应被省略",
            !(addedLayout.lineCount > 0 && addedLayout.isLineEllipsized(addedLayout.lineCount - 1)),
        )
    }

    @Test
    fun `guest comment input opens login and cannot edit`() {
        var loginClicks = 0
        var draftChanges = 0
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                VideoCommentsPage(
                    state = CommentSheetUiState(
                        initialized = true,
                        end = true,
                        draft = "",
                    ),
                    isLoggedIn = false,
                    upAuthorMid = null,
                    onSortChange = {},
                    onRefresh = {},
                    onLoadMore = {},
                    onDraftChange = { draftChanges++ },
                    onSend = {},
                    onLike = {},
                    onDislike = {},
                    onReplyTarget = {},
                    onLogin = { loginClicks++ },
                    listState = rememberLazyListState(),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        composeRule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        composeRule.onNodeWithContentDescription("评论输入框")
            .assertHasClickAction()
            .performClick()
        composeRule.runOnIdle { assertEquals(1, loginClicks) }
        composeRule.onNodeWithText("登录后评论").performClick()
        composeRule.runOnIdle {
            assertEquals(2, loginClicks)
            assertEquals(0, draftChanges)
        }
    }

    @Test
    fun `comment viewer filters invalid urls and pages through valid images`() {
        val images = listOf(
            "https://example.com/one.jpg",
            "file:///tmp/invalid.jpg",
            "https://example.com/two.jpg",
        )
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                var visible by remember { mutableStateOf(true) }
                if (visible) {
                    CommentImageViewer(
                        images = images,
                        initialIndex = 0,
                        onDismiss = { visible = false },
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("第 1 张，共 2 张").assertExists()
        composeRule.onNodeWithContentDescription("图片查看器").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("第 2 张，共 2 张").assertExists()

        composeRule.onNodeWithContentDescription("关闭图片").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("关闭图片").assertCountEquals(0)
    }

    @Test
    fun `clicking third raw comment image opens matching viewer page after invalid url filtering`() {
        val comment = testComment(rpid = 700L, content = "带图评论")
            .copy(
                images = listOf(
                    "",
                    "https://example.com/one.jpg",
                    "https://example.com/two.jpg",
                ),
            )
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                Column(modifier = Modifier.fillMaxSize()) {
                    VideoCommentRow(comment = comment, onLike = {})
                }
            }
        }

        composeRule.onNodeWithContentDescription("评论图片 2")
            .assertExists()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("第 2 张，共 2 张").assertExists()
        composeRule.onNodeWithContentDescription("关闭图片")
            .assertExists()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("关闭图片").assertCountEquals(0)
    }

    @Test
    fun `clicking third raw reply image opens matching viewer page after invalid url filtering`() {
        val reply = testReply(802L, "回复带图", replyToName = "测试UP")
            .copy(
                images = listOf(
                    "",
                    "https://example.com/one.jpg",
                    "https://example.com/two.jpg",
                ),
            )
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                ReplyRow(
                    reply = reply,
                    nowSec = reply.createdAtSec,
                    onReply = {},
                    rootAuthorName = "测试UP",
                    tonalContainer = true,
                )
            }
        }

        composeRule.onNodeWithContentDescription("评论图片 2")
            .assertExists()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("第 2 张，共 2 张").assertExists()
    }

    @Test
    fun `invalid comment image urls are filtered consistently`() {
        assertEquals(
            listOf("https://example.com/a.jpg", "https://example.com/b.jpg"),
            validCommentImageUrls(
                listOf(
                    "",
                    "   ",
                    "file:///tmp/local.jpg",
                    "http://example.com/a.jpg",
                    "not a url",
                    "https://example.com/b.jpg",
                ),
            ),
        )
        val comment = testComment(rpid = 702L, content = "混合图片")
            .copy(
                images = listOf(
                    "",
                    "file:///tmp/local.jpg",
                    "https://example.com/bilume-comment-image.jpg",
                ),
            )
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                Column(modifier = Modifier.fillMaxSize()) {
                    VideoCommentRow(comment = comment, onLike = {})
                }
            }
        }

        composeRule.onNodeWithContentDescription("评论图片 1")
            .assertExists()
            .assertHasClickAction()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("关闭图片")
            .assertExists()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("关闭图片").assertCountEquals(0)
    }

    private fun SemanticsNodeInteraction.textLayoutResult(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
            check(action(results))
        }
        return results.first()
    }

    @Test
    fun `comment input and send button share one row and send draft`() {
        var sent = false
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                var draft by remember { mutableStateOf("") }
                VideoCommentsPage(
                    state = CommentSheetUiState(
                        initialized = true,
                        end = true,
                        draft = draft,
                    ),
                    isLoggedIn = true,
                    upAuthorMid = null,
                    onSortChange = {},
                    onRefresh = {},
                    onLoadMore = {},
                    onDraftChange = { draft = it },
                    onSend = { sent = true },
                    onLike = {},
                    onDislike = {},
                    onReplyTarget = {},
                    onLogin = {},
                    listState = rememberLazyListState(),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        val input = composeRule.onNode(hasSetTextAction())
        input.assertExists()
        val send = composeRule.onNodeWithContentDescription("发送")
        send.assertExists().assertIsNotEnabled()

        val inputBounds = input.getUnclippedBoundsInRoot()
        val sendBounds = send.getUnclippedBoundsInRoot()
        assertTrue(
            "发送按钮应固定在输入框右侧",
            sendBounds.left + 1.dp >= inputBounds.right,
        )
        val centerDelta = abs(
            (inputBounds.top.value + inputBounds.bottom.value) / 2f -
                (sendBounds.top.value + sendBounds.bottom.value) / 2f,
        )
        assertTrue("发送按钮与输入框应在同一行，中心偏差 $centerDelta dp", centerDelta <= 16f)

        input.performTextInput("测试评论")
        composeRule.waitForIdle()
        send.assertIsEnabled().performClick()
        composeRule.runOnIdle { assertTrue(sent) }
    }

    @Test
    fun `comment image opens fullscreen viewer and closes`() {
        val comment = testComment(rpid = 701L, content = "带图评论")
            .copy(images = listOf("https://example.com/bilume-comment-image.jpg"))
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                Column(modifier = Modifier.fillMaxSize()) {
                    VideoCommentRow(comment = comment, onLike = {})
                }
            }
        }

        composeRule.onNodeWithContentDescription("评论图片 1")
            .assertExists()
            .assertHasClickAction()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("关闭图片")
            .assertExists()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("关闭图片").assertCountEquals(0)
    }

    @Test
    fun `reply image opens fullscreen viewer and closes`() {
        val reply = testReply(801L, "回复带图", replyToName = "测试UP")
            .copy(images = listOf("https://example.com/bilume-reply-image.jpg"))
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                ReplyRow(
                    reply = reply,
                    nowSec = reply.createdAtSec,
                    onReply = {},
                    rootAuthorName = "测试UP",
                    tonalContainer = true,
                )
            }
        }

        composeRule.onNodeWithContentDescription("评论图片 1")
            .assertExists()
            .assertHasClickAction()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("关闭图片")
            .assertExists()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("关闭图片").assertCountEquals(0)
    }

    @Test
    fun `reply preview uses nested layout and keeps open thread action`() {
        val rootAuthor = TEST_UP.copy(mid = 10L, name = "楼主张三")
        val nestedAuthor = UserSummary(
            mid = 88L,
            name = "回复者",
            avatarUrl = "",
            level = 3,
            isVip = false,
            vipLabel = "",
            sign = "",
        )
        val threadAuthorReply = testReply(601L, "楼主补充说明", replyToName = "回复者")
            .copy(author = rootAuthor)
        val nestedReply = testReply(602L, "楼中楼回复", replyToName = "楼主张三")
            .copy(author = nestedAuthor)
        val comment = testComment(rpid = 711L, content = "主评论", replyCount = 5)
            .copy(author = rootAuthor, replies = listOf(threadAuthorReply, nestedReply))
        var opened: Comment? = null
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    VideoCommentRow(
                        comment = comment,
                        onLike = {},
                        onOpenReplies = { opened = it },
                        showReplies = true,
                    )
                }
            }
        }

        composeRule.onNodeWithText("共 5 条回复").assertExists()
        composeRule.onAllNodesWithText("楼主").assertCountEquals(1)
        composeRule.onNodeWithText("回复 @楼主张三").assertExists()
        composeRule.onNodeWithText("回复 @回复者").assertExists()

        val mainAuthorBounds = composeRule.onAllNodesWithText("楼主张三").onFirst()
            .fetchSemanticsNode().boundsInRoot
        val replyAuthorBounds = composeRule.onNodeWithText("回复者")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "楼中楼回复应缩进到主评论之后",
            replyAuthorBounds.left > mainAuthorBounds.left,
        )

        composeRule.onNodeWithContentDescription("收起回复").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("楼中楼回复").assertDoesNotExist()
        composeRule.onNodeWithText("共 5 条回复").assertExists()
        composeRule.onNodeWithContentDescription("展开回复").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("楼中楼回复").assertExists()

        composeRule.onNodeWithContentDescription("查看全部 5 条回复").performClick()
        composeRule.runOnIdle { assertEquals(comment, opened) }
    }

    @Test
    fun `reply row keeps thread author label and interaction callbacks`() {
        var liked = false
        var replied = false
        val reply = testReply(901L, "回复内容", likeCount = 3, replyToName = "某人")
            .copy(author = TEST_UP)
        composeRule.setContent {
            BilumeTheme(dynamicColor = false) {
                ReplyRow(
                    reply = reply,
                    nowSec = reply.createdAtSec,
                    onLike = { liked = true },
                    onReply = { replied = true },
                    rootAuthorName = "楼主",
                    isThreadAuthor = true,
                    tonalContainer = true,
                )
            }
        }

        composeRule.onNodeWithText("楼主").assertExists()
        composeRule.onNodeWithText("回复 @某人").assertExists()
        composeRule.onNodeWithContentDescription("点赞回复，当前 3 赞").performClick()
        composeRule.onNodeWithContentDescription("回复 测试UP").performClick()
        composeRule.runOnIdle {
            assertTrue(liked)
            assertTrue(replied)
        }
    }
}
