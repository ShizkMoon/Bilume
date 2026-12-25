package app.bilume.feature.video

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.designsystem.BilumePaneSheet
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.model.Comment
import app.bilume.core.model.Reply
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

/** 独立评论区的一次性事件。 */
sealed interface CommentThreadEvent {
    data class Message(val text: String) : CommentThreadEvent
    data object RequireLogin : CommentThreadEvent
}

/**
 * 独立评论区 ViewModel：动态/文章等非视频目标复用 [CommentController]，
 * 支持主评论分页、回复线程、点赞/点踩与发送失败回滚。
 */
class CommentThreadViewModel(
    comments: VideoCommentPort,
    private val oid: Long,
    private val type: Int,
    val isLoggedIn: StateFlow<Boolean>,
) : ViewModel() {
    private val _events = MutableSharedFlow<CommentThreadEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<CommentThreadEvent> = _events.asSharedFlow()

    private val controller = CommentController(
        comments = comments,
        scope = viewModelScope,
        oidProvider = { oid },
        type = type,
        isLoggedIn = { isLoggedIn.value },
        onMessage = { _events.tryEmit(CommentThreadEvent.Message(it)) },
        onRequireLogin = { _events.tryEmit(CommentThreadEvent.RequireLogin) },
    )
    val state: StateFlow<CommentSheetUiState> = controller.state

    init {
        controller.open()
    }

    fun close() = controller.close()

    fun setSort(sort: VideoCommentSort) = controller.setSort(sort)

    fun refresh() = controller.refresh()

    fun loadMore() = controller.loadMore()

    fun setDraft(text: String) = controller.setDraft(text)

    fun setReplyTarget(comment: Comment?) = controller.setReplyTarget(comment)

    fun sendComment() = controller.sendComment()

    fun toggleLike(comment: Comment) = controller.toggleCommentLike(comment)

    fun toggleDislike(comment: Comment) = controller.toggleCommentDislike(comment)

    fun openReplies(comment: Comment) = controller.openReplies(comment)

    fun closeReplies() = controller.closeReplies()

    fun refreshReplies() = controller.refreshReplies()

    fun loadMoreReplies() = controller.loadMoreReplies()

    fun retryReplies() = controller.retryReplies()

    fun setReplyDraft(text: String) = controller.setReplyDraft(text)

    fun setReplyTargetReply(reply: Reply?) = controller.setReplyTargetReply(reply)

    fun sendReply() = controller.sendReply()

    fun toggleReplyLike(reply: Reply) = controller.toggleReplyLike(reply)

    fun toggleReplyDislike(reply: Reply) = controller.toggleReplyDislike(reply)

    override fun onCleared() {
        controller.release()
        super.onCleared()
    }

    companion object {
        fun factory(
            comments: VideoCommentPort,
            oid: Long,
            type: Int,
            isLoggedIn: StateFlow<Boolean>,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                CommentThreadViewModel(comments, oid, type, isLoggedIn)
            }
        }
    }
}

/**
 * 独立评论区全屏面板：主评论与回复线程均使用原生 [BilumePaneSheet]；
 * 宽屏时使用右侧固定宽度侧栏，紧凑和中等宽度使用底部面板。
 */
@Composable
fun CommentThreadScreen(
    viewModel: CommentThreadViewModel,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isLoggedIn by viewModel.isLoggedIn.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    val isWide = commentThreadUsesWidePane(
        contentWidthDp = currentBilumeContentWidth.value,
        heightDp = configuration.screenHeightDp.toFloat(),
    )
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is CommentThreadEvent.Message -> snackbarHostState.showSnackbar(event.text)
                CommentThreadEvent.RequireLogin -> onLogin()
            }
        }
    }
    Box(modifier = modifier.fillMaxSize()) {
        BilumePaneSheet(
            isWide = isWide,
            onDismissRequest = onBack,
            requiresFullExpansion = true,
            modifier = if (isWide) Modifier else Modifier.fillMaxSize(),
        ) {
            VideoCommentsPage(
                state = state,
                isLoggedIn = isLoggedIn,
                upAuthorMid = null,
                onSortChange = viewModel::setSort,
                onRefresh = viewModel::refresh,
                onLoadMore = viewModel::loadMore,
                onDraftChange = viewModel::setDraft,
                onSend = viewModel::sendComment,
                onLike = viewModel::toggleLike,
                onDislike = viewModel::toggleDislike,
                onReplyTarget = viewModel::setReplyTarget,
                onLogin = onLogin,
                listState = rememberLazyListState(),
                modifier = Modifier.fillMaxSize(),
                onOpenReplies = viewModel::openReplies,
                onDismiss = onBack,
            )
        }
        state.replyThread?.let { thread ->
            VideoReplyThreadSheet(
                state = thread,
                isLoggedIn = isLoggedIn,
                onDismiss = viewModel::closeReplies,
                onRefresh = viewModel::refreshReplies,
                onLoadMore = viewModel::loadMoreReplies,
                onDraftChange = viewModel::setReplyDraft,
                onSend = viewModel::sendReply,
                onLike = viewModel::toggleReplyLike,
                onDislike = viewModel::toggleReplyDislike,
                onReplyTarget = viewModel::setReplyTargetReply,
                onRootLike = viewModel::toggleLike,
                onRootDislike = viewModel::toggleDislike,
                onLogin = onLogin,
                isWide = isWide,
            )
        }
        BilumeSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding(),
        )
    }
}
