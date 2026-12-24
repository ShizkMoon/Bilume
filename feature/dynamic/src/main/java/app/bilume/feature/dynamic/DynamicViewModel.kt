package app.bilume.feature.dynamic

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.runtime.Immutable
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.PagingState
import app.bilume.core.data.action.ActionRepository
import app.bilume.core.data.action.ActionState
import app.bilume.core.data.dynamic.DynamicRepository
import app.bilume.core.model.DynamicItem
import app.bilume.core.model.DynamicStats
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A dynamic feed entry with the action state merged from [ActionRepository]. */
@Immutable
data class DynamicCardUi(
    val item: DynamicItem,
    val stats: DynamicStats = DynamicStats(),
    val authorFollowed: Boolean = false,
    val likePending: Boolean = false,
    val forwardPending: Boolean = false,
    val followPending: Boolean = false,
)

/** Immutable state rendered by [DynamicScreen]. */
@Immutable
data class DynamicUiState(
    val items: List<DynamicCardUi> = emptyList(),
    val initialized: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    val refreshError: AppError? = null,
    val loadMoreError: AppError? = null,
    val loginRequired: Boolean = false,
)

/** One-off effects shown by [DynamicScreen]. */
sealed interface DynamicEffect {
    /** Transient failure message; shown as a snackbar. */
    data class ShowMessage(val message: String) : DynamicEffect

    /** The action needs a logged-in session; the screen invokes the login callback. */
    data object RequireLogin : DynamicEffect
}

internal fun likeActionKey(bvid: String): String = "like:$bvid"

internal fun forwardActionKey(bvid: String): String = "forward:$bvid"

internal fun followActionKey(mid: Long): String = "follow:$mid"

/**
 * View model for the followed dynamics feed.
 *
 * Pagination is delegated to the [CursorPager] created by [feedSource]; likes, forwards and
 * follows go through [actionSource] and its optimistic state. A tap is ignored while the same
 * action is in flight, and failures emit a snackbar message (or [DynamicEffect.RequireLogin]).
 */
class DynamicViewModel(
    private val feedSource: DynamicFeedSource,
    private val actionSource: DynamicActionSource,
    private val isLoggedIn: () -> Boolean = { true },
) : ViewModel() {

    private val pagingState = MutableStateFlow(PagingState<DynamicItem>())
    private val pendingActions = MutableStateFlow<Set<String>>(emptySet())
    private val loginRequired = MutableStateFlow(!isLoggedIn())

    private var pagerScope: CoroutineScope? = null
    private var pager: CursorPager<String, DynamicItem>? = null
    private var actionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _effects = MutableSharedFlow<DynamicEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<DynamicEffect> = _effects.asSharedFlow()

    val uiState: StateFlow<DynamicUiState> = combine(
        pagingState,
        actionSource.videoStates,
        actionSource.userStates,
        pendingActions,
        loginRequired,
    ) { paging, videoStates, userStates, pending, login ->
        DynamicFeedSnapshot(
            paging = paging,
            videoStates = videoStates,
            userStates = userStates,
            pending = pending,
            loginRequired = login,
        )
    }.scan(DynamicUiState(loginRequired = loginRequired.value)) { previous, snapshot ->
        previous.merge(snapshot)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DynamicUiState(loginRequired = loginRequired.value),
    )

    init {
        if (!loginRequired.value) startPager()
    }

    /** Refreshes the first page; starts a new pager when there is none. */
    fun refresh() {
        if (loginRequired.value) return
        val active = pager
        if (active == null) {
            startPager()
        } else {
            active.refresh()
        }
    }

    /** Retries a failed first page (equivalent to [refresh]). */
    fun retry() = refresh()

    /** Triggers the next page explicitly; normally the list prefetch does this. */
    fun loadMore() {
        if (!loginRequired.value) pager?.loadMore()
    }

    /** Retries the failed next page after a pagination failure. */
    fun retryLoadMore() {
        if (!loginRequired.value) pager?.retryLoadMore()
    }

    /** Called by the list when its last visible index changes. */
    fun onVisibleIndexChanged(lastVisibleIndex: Int) {
        if (loginRequired.value) return
        pager?.onVisibleIndexChanged(lastVisibleIndex)
    }

    /** Clears all feed and action state; the host calls this on logout. */
    fun clear() {
        stopPager()
        actionScope.cancel()
        actionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        pagingState.value = PagingState()
        pendingActions.value = emptySet()
        actionSource.clearLocalState()
        loginRequired.value = !isLoggedIn()
    }

    /** Updates the login gate; a transition to logged-in refreshes the feed automatically. */
    fun onLoginStateChanged(loggedIn: Boolean) {
        if (!loggedIn) {
            clear()
            return
        }
        if (loginRequired.value || pager == null) {
            loginRequired.value = false
            pagingState.value = PagingState()
            startPager()
        }
    }

    /** Toggles the like of a video-backed dynamic. Unsupported item types are ignored. */
    fun onLikeClick(item: DynamicItem) {
        val video = item.supportedVideo() ?: return
        val bvid = video.video.bvid
        val key = likeActionKey(bvid)
        if (key in pendingActions.value) return
        val override = actionSource.videoStates.value[bvid]
        val currentLiked = override?.liked ?: item.stats.liked
        val currentLikeCount = override?.likeCount ?: item.stats.likeCount
        launchAction(key) {
            actionSource.toggleLike(
                bvid = bvid,
                aid = video.video.aid,
                currentLiked = currentLiked,
                currentLikeCount = currentLikeCount,
            )
        }
    }

    /** Forwards a video-backed dynamic. Unsupported item types are ignored. */
    fun onForwardClick(item: DynamicItem) {
        val video = item.supportedVideo() ?: return
        val bvid = video.video.bvid
        val key = forwardActionKey(bvid)
        if (key in pendingActions.value) return
        val override = actionSource.videoStates.value[bvid]
        val currentForwardCount = override?.forwardCount ?: item.stats.forwardCount
        launchAction(key) {
            actionSource.forward(
                bvid = bvid,
                aid = video.video.aid,
                content = null,
                currentForwardCount = currentForwardCount,
            )
        }
    }

    /** Toggles the follow state of the item author. */
    fun onFollowClick(item: DynamicItem) {
        val mid = item.author.mid
        if (mid <= 0L) return
        val key = followActionKey(mid)
        if (key in pendingActions.value) return
        val override = actionSource.userStates.value[mid]
        launchAction(key) {
            actionSource.toggleFollow(
                mid = mid,
                currentFollowing = override?.followed ?: false,
                currentFollowerCount = override?.followerCount ?: 0,
            )
        }
    }

    private fun startPager() {
        stopPager()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        pagerScope = scope
        val created = feedSource.createPager(scope)
        pager = created
        scope.launch {
            created.state.collect { pagingState.value = it }
        }
        created.refresh()
    }

    private fun stopPager() {
        pagerScope?.cancel()
        pagerScope = null
        pager = null
    }

    override fun onCleared() {
        stopPager()
        actionScope.cancel()
    }

    private fun launchAction(key: String, call: suspend () -> AppResult<ActionState>) {
        pendingActions.value = pendingActions.value + key
        actionScope.launch {
            try {
                val result = try {
                    call()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    AppResult.Failure(AppError.Unknown(throwable))
                }
                if (result is AppResult.Failure) handleActionFailure(result.error)
            } finally {
                pendingActions.value = pendingActions.value - key
            }
        }
    }

    private fun handleActionFailure(error: AppError) {
        val message = error.toUiMessage()
        if (message.nextAction == UiNextAction.Login) {
            _effects.tryEmit(DynamicEffect.RequireLogin)
        } else {
            _effects.tryEmit(DynamicEffect.ShowMessage("${message.title}，${message.description}"))
        }
    }

    private fun DynamicItem.supportedVideo(): DynamicItem.Video? =
        (this as? DynamicItem.Video)?.takeIf { it.video.bvid.isNotBlank() }

    private fun DynamicUiState.merge(snapshot: DynamicFeedSnapshot): DynamicUiState = DynamicUiState(
        items = mergeCards(items, snapshot),
        initialized = snapshot.paging.initialized,
        refreshing = snapshot.paging.refreshing,
        loadingMore = snapshot.paging.loadingMore,
        endReached = snapshot.paging.end,
        refreshError = snapshot.paging.refreshError,
        loadMoreError = snapshot.paging.loadMoreError,
        loginRequired = snapshot.loginRequired,
    )

    private fun mergeCards(
        previous: List<DynamicCardUi>,
        snapshot: DynamicFeedSnapshot,
    ): List<DynamicCardUi> {
        val items = snapshot.paging.items
        if (items.isEmpty()) return emptyList()
        return items.mapIndexed { index, item ->
            val existing = previous.getOrNull(index)?.takeIf { it.item == item }
            if (existing != null && existing.matches(item, snapshot)) {
                existing
            } else {
                item.toCardUi(snapshot.videoStates, snapshot.userStates, snapshot.pending)
            }
        }
    }

    private fun DynamicCardUi.matches(
        item: DynamicItem,
        snapshot: DynamicFeedSnapshot,
    ): Boolean {
        val bvid = (item as? DynamicItem.Video)?.video?.bvid.orEmpty()
        val hasVideo = bvid.isNotBlank()
        val videoState = if (hasVideo) snapshot.videoStates[bvid] else null
        if (videoState == null) {
            if (stats != item.stats) return false
        } else {
            if (stats.liked != videoState.liked ||
                stats.likeCount != videoState.likeCount ||
                stats.forwarded != videoState.forwarded ||
                stats.forwardCount != videoState.forwardCount ||
                stats.commentCount != item.stats.commentCount
            ) {
                return false
            }
        }
        val mid = item.author.mid
        val followed = snapshot.userStates[mid]?.followed ?: false
        if (authorFollowed != followed) return false
        val likePending = hasVideo && likeActionKey(bvid) in snapshot.pending
        val forwardPending = hasVideo && forwardActionKey(bvid) in snapshot.pending
        val followPending = mid > 0L && followActionKey(mid) in snapshot.pending
        return this.likePending == likePending &&
            this.forwardPending == forwardPending &&
            this.followPending == followPending
    }

    private fun DynamicItem.toCardUi(
        videoStates: Map<String, ActionState>,
        userStates: Map<Long, ActionState>,
        pending: Set<String>,
    ): DynamicCardUi {
        val video = this as? DynamicItem.Video
        val bvid = video?.video?.bvid.orEmpty()
        val videoState = videoStates[bvid]?.takeIf { bvid.isNotBlank() }
        val mergedStats = if (videoState == null) {
            stats
        } else {
            stats.copy(
                liked = videoState.liked,
                likeCount = videoState.likeCount,
                forwarded = videoState.forwarded,
                forwardCount = videoState.forwardCount,
            )
        }
        val mid = author.mid
        val followed = userStates[mid]?.followed ?: false
        return DynamicCardUi(
            item = this,
            stats = mergedStats,
            authorFollowed = followed,
            likePending = bvid.isNotBlank() && likeActionKey(bvid) in pending,
            forwardPending = bvid.isNotBlank() && forwardActionKey(bvid) in pending,
            followPending = mid > 0L && followActionKey(mid) in pending,
        )
    }

    private data class DynamicFeedSnapshot(
        val paging: PagingState<DynamicItem>,
        val videoStates: Map<String, ActionState>,
        val userStates: Map<Long, ActionState>,
        val pending: Set<String>,
        val loginRequired: Boolean,
    )

    companion object {
        /** Creates the production factory wiring [DynamicRepository] and [ActionRepository]. */
        fun factory(
            dynamicRepository: DynamicRepository,
            actionRepository: ActionRepository,
            isLoggedIn: () -> Boolean = { true },
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DynamicViewModel(
                    feedSource = RepositoryDynamicFeedSource(dynamicRepository),
                    actionSource = RepositoryDynamicActionSource(actionRepository),
                    isLoggedIn = isLoggedIn,
                )
            }
        }
    }
}
