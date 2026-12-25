package app.bilume.feature.video

import app.bilume.core.common.AppResult
import app.bilume.core.common.PagingState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class CommentControllerReplyCountTest {

    private fun controller(port: FakeCommentPort, scope: kotlinx.coroutines.CoroutineScope): CommentController =
        CommentController(
            comments = port,
            scope = scope,
            oidProvider = { 1L },
            isLoggedIn = { true },
            onMessage = {},
            onRequireLogin = {},
        )

    private fun rootPage(replyCount: Int): PagingState<app.bilume.core.model.Comment> = PagingState(
        items = listOf(testComment(rpid = 100L, replyCount = replyCount)),
        initialized = true,
        end = true,
    )

    @Test
    fun `reply count is not incremented again when server count already includes reply`() =
        runTest(UnconfinedTestDispatcher()) {
            val port = FakeCommentPort().apply {
                pageState = { _, _ -> rootPage(5) }
                replyTotal = 5
                replyPageState = { _, _, _ -> PagingState(initialized = true, end = true) }
            }
            val controller = controller(port, backgroundScope)
            controller.open()
            runCurrent()
            controller.openReplies(controller.state.value.items.single())
            controller.setReplyDraft("回复内容")
            controller.sendReply()
            runCurrent()

            val replyPager = port.replyPagers.single().third
            replyPager.emit(PagingState(initialized = true, end = true), total = 6)
            val sheetPager = port.pagers.single().third
            sheetPager.emit(rootPage(6))
            runCurrent()

            assertEquals(6, controller.state.value.replyThread?.total)
            assertEquals(6, controller.state.value.items.single().replyCount)
        }

    @Test
    fun `multiple replies sharing baseline only count server increment once in send order`() =
        runTest(UnconfinedTestDispatcher()) {
            var nextRpid = 601L
            val port = FakeCommentPort().apply {
                pageState = { _, _ -> rootPage(5) }
                replyTotal = 5
                replyPageState = { _, _, _ -> PagingState(initialized = true, end = true) }
                typedSendHandler = { call ->
                    AppResult.Success(testComment(rpid = nextRpid++, content = call.content))
                }
            }
            val controller = controller(port, backgroundScope)
            controller.open()
            runCurrent()
            controller.openReplies(controller.state.value.items.single())
            controller.setReplyDraft("第一条")
            controller.sendReply()
            runCurrent()
            controller.setReplyDraft("第二条")
            controller.sendReply()
            runCurrent()

            assertEquals(7, controller.state.value.replyThread?.total)
            assertEquals(7, controller.state.value.items.single().replyCount)

            val replyPager = port.replyPagers.single().third
            val sheetPager = port.pagers.single().third
            replyPager.emit(PagingState(initialized = true, end = true), total = 6)
            sheetPager.emit(rootPage(6))
            runCurrent()

            assertEquals(7, controller.state.value.replyThread?.total)
            assertEquals(7, controller.state.value.items.single().replyCount)

            replyPager.emit(PagingState(initialized = true, end = true), total = 7)
            sheetPager.emit(rootPage(7))
            runCurrent()

            assertEquals(7, controller.state.value.replyThread?.total)
            assertEquals(7, controller.state.value.items.single().replyCount)
        }

    @Test
    fun `reply count adds one before server total reflects the new reply`() =
        runTest(UnconfinedTestDispatcher()) {
            val port = FakeCommentPort().apply {
                pageState = { _, _ -> rootPage(5) }
                replyTotal = 5
                replyPageState = { _, _, _ -> PagingState(initialized = true, end = true) }
            }
            val controller = controller(port, backgroundScope)
            controller.open()
            runCurrent()
            controller.openReplies(controller.state.value.items.single())
            controller.setReplyDraft("回复内容")
            controller.sendReply()
            runCurrent()

            assertEquals(6, controller.state.value.replyThread?.total)
            assertEquals(6, controller.state.value.items.single().replyCount)
        }
}
