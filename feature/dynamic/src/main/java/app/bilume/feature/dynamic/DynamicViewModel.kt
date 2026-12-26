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
import app.bilume.core.data.comment.CommentSent
import app.bilume.core.data.dynamic.DynamicRepository
import app.bilume.core.model.CommentTarget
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
import kotlinx.coroutines.flow.map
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

internal fun dynamicLikeActionKey(dynamicId: String): String = "dyn-like:$dynamicId"

internal fun commentTargetKey(target: CommentTarget): String = "${target.type}:${target.oid}"

internal fun forwardActionKey(bvid: String): String = "forward:$bvid"

internal fun followActionKey(mid: Long): String = "follow:$mid"

internal data class DynamicFeedSnapshot(
    val paging: PagingState<DynamicItem>,
    val dynamicStates: Map<String, ActionState>,
    val commentBoosts: Map<String, Int>,
    val videoStates: Map<String, ActionState>,
    val userStates: Map<Long, ActionState>,
    val pending: Set<String>,
    val loginRequired: Boolean,
)

private data class MergeState(
    val ui: DynamicUiState,
    val snapshot: DynamicFeedSnapshot?,
)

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
    private val commentSent: SharedFlow<CommentSent>? = null,
) : ViewModel() {

    private val pagingState = MutableStateFlow(PagingState<DynamicItem>())
    private val pendingActions = MutableStateFlow<Set<String>>(emptySet())
    private val loginRequired = MutableStateFlow(!isLoggedIn())
    private val commentBoosts = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val feedExtras = combine(pagingState, actionSource.dynamicStates, commentBoosts) { paging, dynamic, boosts ->
        Triple(paging, dynamic, boosts)
    }

    private var pagerScope: CoroutineScope? = null
    private var pager: CursorPager<String, DynamicItem>? = null
    private var actionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _effects = MutableSharedFlow<DynamicEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<DynamicEffect> = _effects.asSharedFlow()

    val uiState: StateFlow<DynamicUiState> = combine(
        feedExtras,
        actionSource.videoStates,
        actionSource.userStates,
        pendingActions,
        loginRequired,
    ) { extras, videoStates, userStates, pending, login ->
        DynamicFeedSnapshot(
            paging = extras.first,
            dynamicStates = extras.second,
            commentBoosts = extras.third,
            videoStates = videoStates,
            userStates = userStates,
            pending = pending,
            loginRequired = login,
        )
    }.scan(MergeState(DynamicUiState(loginRequired = loginRequired.value), null)) { previous, snapshot ->
        MergeState(previous.ui.merge(snapshot, previous.snapshot), snapshot)
    }.map { it.ui }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DynamicUiState(loginRequired = loginRequired.value),
    )

    init {
        if (!loginRequired.value) startPager()
        commentSent?.let { sent ->
            viewModelScope.launch {
                sent.collect { event ->
                    val key = "${event.type}:${event.oid}"
                    commentBoosts.value = commentBoosts.value + (key to ((commentBoosts.value[key] ?: 0) + 1))
                }
            }
        }
    }

    /** Refreshes the first page; starts a new pager when there is none. */
    fun refresh() {
        if (loginRequired.value) return
        commentBoosts.value = emptyMap()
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
        if (lastVisibleIndex < 0 || loginRequired.value) return
        pager?.onVisibleIndexChanged(lastVisibleIndex)
    }

    /** Clears all feed and action state; the host calls this on logout. */
    fun clear() {
        stopPager()
        actionScope.cancel()
        actionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        pagingState.value = PagingState()
        pendingActions.value = emptySet()
        commentBoosts.value = emptyMap()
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

    /**
     * 切换动态点赞：视频动态走稿件点赞，图文/文章等走动态 `dyn/thumb` 点赞端点。
     * 无可用 ID 的条目不发送请求。
     */
    fun onLikeClick(item: DynamicItem) {
        val video = item.supportedVideo()
        if (video != null) {
            val bvid = video.video.bvid
            val key = likeActionKey(bvid)
            if (key in pendingActions.value) return
            val override = actionSource.videoStates.value[bvid]
            val currentLiked = override?.liked ?: item.stats.liked
            val currentLikeCount = override?.likeCount ?: item.stats.likeCount
            val currentState = (override ?: ActionState(
                liked = item.stats.liked,
                likeCount = item.stats.likeCount,
                forwarded = item.stats.forwarded,
                forwardCount = item.stats.forwardCount,
            )).copy(liked = currentLiked, likeCount = currentLikeCount)
            launchAction(key) {
                actionSource.toggleLike(
                    bvid = bvid,
                    aid = video.video.aid,
                    currentLiked = currentLiked,
                    currentLikeCount = currentLikeCount,
                    currentState = currentState,
                )
            }
            return
        }
        val dynamicId = item.id.takeIf { it.isNotBlank() } ?: return
        val key = dynamicLikeActionKey(dynamicId)
        if (key in pendingActions.value) return
        val override = actionSource.dynamicStates.value[dynamicId]
        val currentLiked = override?.liked ?: item.stats.liked
        val currentLikeCount = override?.likeCount ?: item.stats.likeCount
        val currentState = (override ?: ActionState(
            liked = currentLiked,
            likeCount = currentLikeCount,
        )).copy(liked = currentLiked, likeCount = currentLikeCount)
        launchAction(key) {
            actionSource.toggleDynamicLike(
                dynamicId = dynamicId,
                currentLiked = currentLiked,
                currentLikeCount = currentLikeCount,
                currentState = currentState,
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
        val currentState = (override ?: ActionState(
            liked = item.stats.liked,
            likeCount = item.stats.likeCount,
            forwarded = item.stats.forwarded,
            forwardCount = item.stats.forwardCount,
        )).copy(forwardCount = currentForwardCount)
        launchAction(key) {
            actionSource.forward(
                bvid = bvid,
                aid = video.video.aid,
                content = null,
                currentForwardCount = currentForwardCount,
                currentState = currentState,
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
        val currentFollowing = override?.followed ?: false
        val currentFollowerCount = override?.followerCount ?: 0
        val currentState = (override ?: ActionState()).copy(
            followed = currentFollowing,
            followerCount = currentFollowerCount,
        )
        launchAction(key) {
            actionSource.toggleFollow(
                mid = mid,
                currentFollowing = currentFollowing,
                currentFollowerCount = currentFollowerCount,
                currentState = currentState,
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

    private fun DynamicUiState.merge(
        snapshot: DynamicFeedSnapshot,
        previousSnapshot: DynamicFeedSnapshot?,
    ): DynamicUiState = DynamicUiState(
        items = mergeDynamicCards(items, previousSnapshot, snapshot),
        initialized = snapshot.paging.initialized,
        refreshing = snapshot.paging.refreshing,
        loadingMore = snapshot.paging.loadingMore,
        endReached = snapshot.paging.end,
        refreshError = snapshot.paging.refreshError,
        loadMoreError = snapshot.paging.loadMoreError,
        loginRequired = snapshot.loginRequired,
    )

    companion object {
        /** Creates the production factory wiring [DynamicRepository] and [ActionRepository]. */
        fun factory(
            dynamicRepository: DynamicRepository,
            actionRepository: ActionRepository,
            isLoggedIn: () -> Boolean = { true },
            commentSent: SharedFlow<CommentSent>? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DynamicViewModel(
                    feedSource = RepositoryDynamicFeedSource(dynamicRepository),
                    actionSource = RepositoryDynamicActionSource(actionRepository),
                    isLoggedIn = isLoggedIn,
                    commentSent = commentSent,
                )
            }
        }
    }
}


private fun dynamicCardIndexKey(item: DynamicItem): String? {
    val video = item as? DynamicItem.Video
    val bvid = video?.video?.bvid.orEmpty()
    return when {
        bvid.isNotBlank() -> "video:$bvid"
        item.id.isNotBlank() -> "dynamic:${item.id}"
        else -> null
    }
}

private fun cardNeedsRebuild(
    item: DynamicItem,
    previous: DynamicFeedSnapshot,
    snapshot: DynamicFeedSnapshot,
): Boolean {
    val video = item as? DynamicItem.Video
    val bvid = video?.video?.bvid.orEmpty()
    val hasVideo = bvid.isNotBlank()
    if (hasVideo) {
        if (previous.videoStates[bvid] != snapshot.videoStates[bvid]) return true
    } else if (item.id.isNotBlank()) {
        if (previous.dynamicStates[item.id] != snapshot.dynamicStates[item.id]) return true
    }
    item.commentTarget?.let { target ->
        val key = commentTargetKey(target)
        if (previous.commentBoosts[key] != snapshot.commentBoosts[key]) return true
    }
    val mid = item.author.mid
    if (previous.userStates[mid] != snapshot.userStates[mid]) return true
    val likeKey = when {
        hasVideo -> likeActionKey(bvid)
        item.id.isNotBlank() -> dynamicLikeActionKey(item.id)
        else -> null
    }
    if (likeKey != null && ((likeKey in previous.pending) != (likeKey in snapshot.pending))) return true
    if (hasVideo && ((forwardActionKey(bvid) in previous.pending) != (forwardActionKey(bvid) in snapshot.pending))) {
        return true
    }
    if (mid > 0L && ((followActionKey(mid) in previous.pending) != (followActionKey(mid) in snapshot.pending))) {
        return true
    }
    return false
}

internal fun mergeDynamicCards(
    previous: List<DynamicCardUi>,
    previousSnapshot: DynamicFeedSnapshot?,
    snapshot: DynamicFeedSnapshot,
    build: (DynamicItem, DynamicFeedSnapshot) -> DynamicCardUi = { item, feed -> item.toCardUi(feed) },
): List<DynamicCardUi> {
    val items = snapshot.paging.items
    if (items.isEmpty()) return if (previous.isEmpty()) previous else emptyList()
    val previousByKey = HashMap<String, ArrayDeque<DynamicCardUi>>()
    previous.forEach { card ->
        dynamicCardIndexKey(card.item)?.let { key ->
            previousByKey.getOrPut(key) { ArrayDeque() }.addLast(card)
        }
    }
    var changed = previous.size != items.size
    val merged = ArrayList<DynamicCardUi>(items.size)
    items.forEach { item ->
        val existing = dynamicCardIndexKey(item)
            ?.let { key -> previousByKey[key]?.removeFirstOrNull() }
            ?.takeIf { it.item == item }
        val mustBuild = existing == null ||
            previousSnapshot == null ||
            cardNeedsRebuild(item, previousSnapshot, snapshot)
        val candidate: DynamicCardUi = if (mustBuild) build(item, snapshot) else checkNotNull(existing)
        val card = if (existing != null && candidate == existing) existing else candidate
        if (card !== existing) changed = true
        merged += card
    }
    if (!changed) {
        for (index in merged.indices) {
            if (merged[index] !== previous[index]) {
                changed = true
                break
            }
        }
    }
    return if (changed) merged else previous
}

internal fun DynamicItem.toCardUi(snapshot: DynamicFeedSnapshot): DynamicCardUi {
    val video = this as? DynamicItem.Video
    val bvid = video?.video?.bvid.orEmpty()
    val hasVideo = bvid.isNotBlank()
    val videoState = if (hasVideo) snapshot.videoStates[bvid] else null
    val dynamicState = if (!hasVideo && id.isNotBlank()) snapshot.dynamicStates[id] else null
    val boost = commentTarget?.let { snapshot.commentBoosts[commentTargetKey(it)] } ?: 0
    val withBoost = stats.copy(commentCount = (stats.commentCount + boost).coerceAtLeast(0))
    val mergedStats = when {
        videoState != null -> withBoost.copy(
            liked = videoState.liked,
            likeCount = videoState.likeCount,
            forwarded = videoState.forwarded,
            forwardCount = videoState.forwardCount,
        )
        dynamicState != null -> withBoost.copy(
            liked = dynamicState.liked,
            likeCount = dynamicState.likeCount,
        )
        else -> withBoost
    }
    val mid = author.mid
    val followed = snapshot.userStates[mid]?.followed ?: false
    val likeKey = when {
        hasVideo -> likeActionKey(bvid)
        id.isNotBlank() -> dynamicLikeActionKey(id)
        else -> null
    }
    return DynamicCardUi(
        item = this,
        stats = mergedStats,
        authorFollowed = followed,
        likePending = likeKey != null && likeKey in snapshot.pending,
        forwardPending = hasVideo && forwardActionKey(bvid) in snapshot.pending,
        followPending = mid > 0L && followActionKey(mid) in snapshot.pending,
    )
}
