package app.bilume.feature.video

import app.bilume.core.common.AppResult
import app.bilume.core.data.comment.CommentInteraction
import app.bilume.core.model.Comment
import app.bilume.core.model.Reply
import app.bilume.core.model.UserSummary
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 评论区状态机：主评论分页、回复线程（楼中楼）分页、乐观点赞/点踩/发送与失败回滚。
 *
 * 视频详情页与独立的动态/文章评论区共用本控制器；所有网络请求经 [VideoCommentPort]，
 * 同一目标的赞/踩/发送在途时忽略重复点击，失败时恢复点击前状态并回调 Snackbar/登录提示。
 */
class CommentController(
    private val comments: VideoCommentPort,
    private val scope: CoroutineScope,
    private val oidProvider: () -> Long,
    private val type: Int = 1,
    private val isLoggedIn: () -> Boolean,
    private val onMessage: (String) -> Unit,
    private val onRequireLogin: () -> Unit,
) {
    private val _state = MutableStateFlow(CommentSheetUiState())
    val state: StateFlow<CommentSheetUiState> = _state.asStateFlow()

    private var sheetJob: Job? = null
    private var sheetPager: VideoCommentPager? = null
    private var sheetOid: Long = 0L
    private var sheetBase: List<Comment> = emptyList()
    private var sentComments: List<Comment> = emptyList()
    private var sentCommentsAid: Long? = null

    private var replyJob: Job? = null
    private var replyPager: VideoReplyPager? = null
    private var replyBase: List<Reply> = emptyList()
    private var replyTotal: Int = 0
    private var baseRootReplyCount: Int = 0
    private var replyRootId: Long = 0L
    private val sentRepliesByRoot = HashMap<Long, List<Reply>>()
    private val serverReplyCounts = HashMap<Long, Int>()
    private val sentReplyBaselineHistory = HashMap<Long, MutableList<SentReplyBaseline>>()

    private data class SentReplyBaseline(
        val rpid: Long,
        val baseline: Int,
    )

    private val localInteractions = HashMap<Long, CommentInteraction>()
    private val inFlight = HashSet<String>()
    private var sendJob: Job? = null
    private var replySendJob: Job? = null

    init {
        scope.launch {
            combine(comments.interactions, comments.pendingComments) { _, _ -> Unit }
                .collect {
                    rebuildMain()
                    rebuildThread()
                }
        }
    }

    /** 打开评论面板；若当前目标的评论区分页尚未创建则创建，避免重复请求。 */
    fun open() {
        val oid = oidProvider()
        if (oid <= 0L) return
        _state.update { it.copy(visible = true) }
        if (sheetPager == null || sheetOid != oid) {
            createSheetPager(oid, _state.value.sort)
        }
    }

    /** 预加载评论页签，不改变面板可见性；同目标已创建分页时直接复用。 */
    fun ensureLoaded() {
        val oid = oidProvider()
        if (oid <= 0L) return
        if (sheetPager != null && sheetOid == oid) return
        createSheetPager(oid, _state.value.sort)
    }

    fun close() {
        closeReplies()
        _state.update { it.copy(visible = false, replyTarget = null) }
    }

    fun setSort(sort: VideoCommentSort) {
        if (_state.value.sort == sort) return
        _state.update { it.copy(sort = sort) }
        val oid = oidProvider()
        if (oid <= 0L) return
        if (_state.value.visible || sheetPager != null) createSheetPager(oid, sort)
    }

    fun refresh() {
        sheetPager?.refresh()
    }

    fun loadMore() {
        sheetPager?.loadMore()
    }

    fun setDraft(text: String) {
        _state.update { it.copy(draft = text, sendError = null) }
    }

    fun setReplyTarget(comment: Comment?) {
        _state.update { it.copy(replyTarget = comment) }
    }

    /** 打开某条根评论的完整回复线程面板。 */
    fun openReplies(comment: Comment) {
        val oid = oidProvider()
        if (oid <= 0L || comment.rpid <= 0L) return
        val root = _state.value.items.firstOrNull { it.rpid == comment.rpid } ?: comment
        val effectiveRoot = effectiveComment(root)
        replyJob?.cancel()
        replyPager = null
        replyBase = emptyList()
        replyTotal = 0
        replyRootId = effectiveRoot.rpid
        val localAtOpen = localRepliesFor(effectiveRoot.rpid)
        val initialReplies = localAtOpen.map(::effectiveReply)
        val serverRootCount = serverReplyCounts[effectiveRoot.rpid] ?: effectiveRoot.replyCount.coerceAtLeast(0)
        recordServerReplyCount(effectiveRoot.rpid, serverRootCount)
        baseRootReplyCount = serverRootCount
        val unaccountedAtOpen = countUnaccountedReplies(
            rootId = effectiveRoot.rpid,
            localReplies = initialReplies,
            serverCount = serverRootCount,
            serverReplies = effectiveRoot.replies,
        )
        val pager = comments.createRepliesPager(scope, effectiveRoot.rpid, oid, type)
        replyPager = pager
        _state.update { state ->
            state.copy(
                replyThread = ReplyThreadUiState(
                    root = effectiveRoot,
                    replies = initialReplies,
                    total = (serverRootCount + unaccountedAtOpen).coerceAtLeast(initialReplies.size),
                    initialized = false,
                    refreshing = true,
                ),
            )
        }
        replyJob = scope.launch {
            launch {
                pager.total.collect { total ->
                    replyTotal = total
                    if (total > 0) recordServerReplyCount(replyRootId, total)
                    rebuildThread()
                }
            }
            pager.state.collect { paging ->
                replyBase = paging.items
                val serverIds = paging.items.mapTo(HashSet()) { it.rpid }
                val sent = sentRepliesByRoot[replyRootId]
                if (sent != null && sent.isNotEmpty()) {
                    sentRepliesByRoot[replyRootId] = sent.filterNot { it.rpid in serverIds }
                }
                rebuildThread()
                _state.update { state ->
                    val thread = state.replyThread ?: return@update state
                    state.copy(
                        replyThread = thread.copy(
                            initialized = paging.initialized,
                            refreshing = paging.refreshing,
                            loadingMore = paging.loadingMore,
                            end = paging.end,
                            refreshError = paging.refreshError?.toUiMessage(),
                            loadMoreError = paging.loadMoreError?.toUiMessage(),
                        ),
                    )
                }
            }
        }
        pager.refresh()
    }

    fun closeReplies() {
        replyJob?.cancel()
        replyJob = null
        replyPager = null
        replyBase = emptyList()
        replyTotal = 0
        baseRootReplyCount = 0
        replyRootId = 0L
        _state.update { state -> if (state.replyThread == null) state else state.copy(replyThread = null) }
    }

    fun refreshReplies() {
        replyPager?.refresh()
    }

    fun loadMoreReplies() {
        replyPager?.loadMore()
    }

    fun retryReplies() {
        replyPager?.retry()
    }

    fun retryLoadMoreReplies() {
        replyPager?.retryLoadMore()
    }

    fun onRepliesVisibleIndexChanged(lastVisibleIndex: Int) {
        replyPager?.onVisibleIndexChanged(lastVisibleIndex)
    }

    fun setReplyDraft(text: String) {
        _state.update { state ->
            val thread = state.replyThread ?: return@update state
            state.copy(replyThread = thread.copy(draft = text, sendError = null))
        }
    }

    fun setReplyTargetReply(reply: Reply?) {
        _state.update { state ->
            val thread = state.replyThread ?: return@update state
            state.copy(replyThread = thread.copy(replyTarget = reply))
        }
    }

    /** 发送主评论或对根评论的回复；草稿失败时保留。 */
    fun sendComment() {
        val snapshot = _state.value
        val oid = oidProvider()
        val text = snapshot.draft.trim()
        if (oid <= 0L || text.isEmpty() || snapshot.sending || sendJob?.isActive == true) return
        if (!isLoggedIn()) {
            _state.update {
                it.copy(sendError = loginSendError())
            }
            onRequireLogin()
            return
        }
        val target = snapshot.replyTarget
        _state.update { it.copy(sending = true, sendError = null) }
        sendJob = scope.launch {
            val rootId = target?.let { if (it.rootId > 0L) it.rootId else it.rpid } ?: 0L
            val parentId = target?.rpid ?: 0L
            try {
                when (val result = comments.sendComment(oid, text, rootId, parentId, type, null)) {
                    is AppResult.Success -> {
                        val sent = result.value
                        if (target != null) {
                            val reply = sent.toReply(rootId = rootId, parentId = parentId)
                            if (reply.rpid > 0L) {
                                sentRepliesByRoot[rootId] = listOf(reply) + sentRepliesByRoot[rootId].orEmpty().filterNot { it.rpid == reply.rpid }
                                recordLocalReplyBaseline(rootId, reply)
                            } else {
                                replyPager?.refresh()
                            }
                        } else if (sent.rpid > 0L) {
                            sentCommentsAid = oid
                            sentComments = listOf(sent) + sentComments.filterNot { it.rpid == sent.rpid }
                        } else {
                            sheetPager?.refresh()
                        }
                        rebuildMain()
                        rebuildThread()
                        _state.update {
                            it.copy(sending = false, draft = "", replyTarget = null, sendError = null)
                        }
                        onMessage(if (target != null) "回复已发送" else "评论已发送")
                    }
                    is AppResult.Failure -> {
                        val error = result.error
                        val isLogin = error.toUiMessage().nextAction == UiNextAction.Login
                        val message = if (isLogin) loginSendError() else error.toUiMessage()
                        _state.update { it.copy(sending = false, sendError = message) }
                        if (isLogin) onRequireLogin() else onMessage("评论发送失败，草稿已保留")
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                val message = UiMessage("操作失败", "请稍后重试", canRetry = false)
                _state.update { it.copy(sending = false, sendError = message) }
                onMessage("评论发送失败，草稿已保留")
            }
        }
    }

    /** 在回复线程面板发送回复（回复根评论或楼中楼中的某条回复）。 */
    fun sendReply() {
        val thread = _state.value.replyThread ?: return
        val oid = oidProvider()
        val text = thread.draft.trim()
        if (oid <= 0L || text.isEmpty() || thread.sending || replySendJob?.isActive == true) return
        if (!isLoggedIn()) {
            _state.update { state ->
                val current = state.replyThread ?: return@update state
                state.copy(replyThread = current.copy(sendError = loginSendError()))
            }
            onRequireLogin()
            return
        }
        val rootId = thread.root.rpid
        val targetReply = thread.replyTarget
        val parentId = targetReply?.rpid ?: rootId
        val replyToName = targetReply?.takeIf { it.rpid != rootId }?.author?.name
        val message = if (replyToName != null) "回复 @$replyToName : $text" else text
        _state.update { state ->
            val current = state.replyThread ?: return@update state
            state.copy(replyThread = current.copy(sending = true, sendError = null))
        }
        replySendJob = scope.launch {
            try {
                when (val result = comments.sendComment(oid, message, rootId, parentId, type, replyToName)) {
                    is AppResult.Success -> {
                        val sent = result.value
                        if (sent.rpid > 0L) {
                            val reply = sent.toReply(rootId = rootId, parentId = parentId, replyToName = replyToName)
                            sentRepliesByRoot[rootId] = listOf(reply) + sentRepliesByRoot[rootId].orEmpty().filterNot { it.rpid == reply.rpid }
                            recordLocalReplyBaseline(rootId, reply)
                        } else {
                            replyPager?.refresh()
                        }
                        rebuildMain()
                        rebuildThread()
                        _state.update { state ->
                            val current = state.replyThread ?: return@update state
                            state.copy(
                                replyThread = current.copy(
                                    sending = false,
                                    draft = "",
                                    replyTarget = null,
                                    sendError = null,
                                ),
                            )
                        }
                        onMessage("回复已发送")
                    }
                    is AppResult.Failure -> {
                        val error = result.error
                        val isLogin = error.toUiMessage().nextAction == UiNextAction.Login
                        val message = if (isLogin) loginSendError() else error.toUiMessage()
                        _state.update { state ->
                            val current = state.replyThread ?: return@update state
                            state.copy(replyThread = current.copy(sending = false, sendError = message))
                        }
                        if (isLogin) onRequireLogin() else onMessage("回复发送失败，草稿已保留")
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                val message = UiMessage("操作失败", "请稍后重试", canRetry = false)
                _state.update { state ->
                    val current = state.replyThread ?: return@update state
                    state.copy(replyThread = current.copy(sending = false, sendError = message))
                }
                onMessage("回复发送失败，草稿已保留")
            }
        }
    }

    fun toggleCommentLike(comment: Comment) {
        val current = _state.value.items.firstOrNull { it.rpid == comment.rpid } ?: comment
        toggleReaction(current.rpid, current.liked, current.likeCount, current.disliked, like = true)
    }

    fun toggleReplyLike(reply: Reply) {
        val current = findReply(reply.rpid) ?: reply
        toggleReaction(current.rpid, current.liked, current.likeCount, current.disliked, like = true)
    }

    fun toggleCommentDislike(comment: Comment) {
        val current = _state.value.items.firstOrNull { it.rpid == comment.rpid } ?: comment
        toggleReaction(current.rpid, current.liked, current.likeCount, current.disliked, like = false)
    }

    fun toggleReplyDislike(reply: Reply) {
        val current = findReply(reply.rpid) ?: reply
        toggleReaction(current.rpid, current.liked, current.likeCount, current.disliked, like = false)
    }

    private fun toggleReaction(
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        like: Boolean,
    ) {
        val oid = oidProvider()
        if (oid <= 0L || rpid <= 0L) return
        if (!isLoggedIn()) {
            onRequireLogin()
            return
        }
        val key = "comment-reaction:$rpid"
        if (!inFlight.add(key)) return
        val previousLocal = localInteractions[rpid]
        val target = if (like) {
            val liked = !currentLiked
            CommentInteraction(
                liked = liked,
                likeCount = (currentLikeCount + if (liked) 1 else -1).coerceAtLeast(0),
                disliked = if (liked) false else currentDisliked,
            )
        } else {
            val disliked = !currentDisliked
            CommentInteraction(
                liked = if (disliked) false else currentLiked,
                likeCount = if (disliked && currentLiked) (currentLikeCount - 1).coerceAtLeast(0) else currentLikeCount,
                disliked = disliked,
            )
        }
        localInteractions[rpid] = target
        rebuildMain()
        rebuildThread()
        scope.launch {
            try {
                val result = if (like) {
                    comments.toggleLike(oid, rpid, currentLiked, currentLikeCount, currentDisliked, type)
                } else {
                    comments.toggleDislike(oid, rpid, currentLiked, currentLikeCount, currentDisliked, type)
                }
                when (result) {
                    is AppResult.Success -> {
                        localInteractions[rpid] = result.value
                        rebuildMain()
                        rebuildThread()
                    }
                    is AppResult.Failure -> {
                        reconcileFailedInteraction(rpid, previousLocal)
                        if (result.error.toUiMessage().nextAction == UiNextAction.Login) {
                            onRequireLogin()
                        } else {
                            onMessage("操作失败，请稍后重试")
                        }
                    }
                }
            } catch (cancellation: CancellationException) {
                reconcileFailedInteraction(rpid, previousLocal)
                throw cancellation
            } catch (throwable: Throwable) {
                reconcileFailedInteraction(rpid, previousLocal)
                onMessage("操作失败，请稍后重试")
            } finally {
                inFlight.remove(key)
            }
        }
    }

    /**
     * 失败后的本地状态以仓库缓存为准：两步赞踩切换只完成取消时仓库已落入中间状态，
     * 直接按仓库快照显示，避免恢复成取消前的旧状态。
     */
    private fun reconcileFailedInteraction(rpid: Long, previousLocal: CommentInteraction?) {
        val resolved = comments.interactions.value[rpid]
        if (resolved != null) {
            localInteractions[rpid] = resolved
        } else {
            restoreLocal(rpid, previousLocal)
        }
        rebuildMain()
        rebuildThread()
    }

    private fun restoreLocal(rpid: Long, previous: CommentInteraction?) {
        if (previous == null) localInteractions.remove(rpid) else localInteractions[rpid] = previous
    }

    private fun findReply(rpid: Long): Reply? {
        val state = _state.value
        state.replyThread?.replies?.firstOrNull { it.rpid == rpid }?.let { return it }
        state.items.forEach { comment ->
            comment.replies.firstOrNull { it.rpid == rpid }?.let { return it }
        }
        return null
    }

    private fun createSheetPager(oid: Long, sort: VideoCommentSort) {
        sheetJob?.cancel()
        sheetPager = null
        sheetBase = emptyList()
        if (sentCommentsAid != null && sentCommentsAid != oid) {
            sentComments = emptyList()
            sentCommentsAid = null
        }
        val pager = comments.createPager(scope, oid, sort)
        sheetOid = oid
        sheetPager = pager
        _state.update {
            it.copy(
                items = emptyList(),
                initialized = false,
                refreshing = true,
                loadingMore = false,
                end = false,
                refreshError = null,
                loadMoreError = null,
            )
        }
        sheetJob = scope.launch {
            pager.state.collect { paging ->
                sheetBase = paging.items
                paging.items.forEach { comment ->
                    if (comment.rpid > 0L) recordServerReplyCount(comment.rpid, comment.replyCount)
                }
                if (sentComments.isNotEmpty()) {
                    val serverIds = paging.items.mapTo(HashSet()) { it.rpid }
                    sentComments = sentComments.filterNot { it.rpid in serverIds }
                    if (sentComments.isEmpty()) sentCommentsAid = null
                }
                rebuildMain()
                _state.update { state ->
                    state.copy(
                        initialized = paging.initialized,
                        refreshing = paging.refreshing,
                        loadingMore = paging.loadingMore,
                        end = paging.end,
                        refreshError = paging.refreshError?.toUiMessage(),
                        loadMoreError = paging.loadMoreError?.toUiMessage(),
                    )
                }
            }
        }
        pager.refresh()
    }

    private fun rebuildMain() {
        val rootPending = comments.pendingComments.value
            .filter { it.rootId == 0L && it.parentId == 0L }
            .map { pending ->
                if (pending.author.name.isBlank()) pending.copy(author = UserSummary(name = "我")) else pending
            }
        val combined = (rootPending + sentComments + sheetBase).distinctBy { it.rpid }
        val items = combined.map { raw ->
            val effective = effectiveComment(raw)
            val serverReplies = effective.replies.map(::effectiveReply)
            val localReplies = localRepliesFor(effective.rpid).map(::effectiveReply)
            val replies = (localReplies + serverReplies).distinctBy { it.rpid }
            val serverCount = effective.replyCount.coerceAtLeast(0)
            if (raw.rpid > 0L) recordServerReplyCount(raw.rpid, serverCount)
            val added = countUnaccountedReplies(effective.rpid, localReplies, serverCount, serverReplies)
            effective.copy(
                replies = replies,
                replyCount = (serverCount + added).coerceAtLeast(0),
            )
        }
        _state.update { it.copy(items = items) }
    }

    private fun rebuildThread() {
        val thread = _state.value.replyThread ?: return
        val rootId = thread.root.rpid
        if (rootId <= 0L) return
        val mainRoot = _state.value.items.firstOrNull { it.rpid == rootId }
        val root = effectiveComment(mainRoot ?: thread.root)
        val serverReplies = replyBase.map(::effectiveReply)
        val localReplies = if (replyRootId == rootId) {
            localRepliesFor(rootId).map(::effectiveReply)
        } else {
            emptyList()
        }
        val replies = (localReplies + serverReplies).distinctBy { it.rpid }
        val serverCount = maxOf(replyTotal, baseRootReplyCount)
        val added = countUnaccountedReplies(rootId, localReplies, serverCount, serverReplies)
        val total = (serverCount + added).coerceAtLeast(replies.size)
        _state.update { state ->
            val current = state.replyThread ?: return@update state
            state.copy(
                replyThread = current.copy(
                    root = root,
                    replies = replies,
                    total = total,
                ),
            )
        }
    }

    private fun localRepliesFor(rootId: Long): List<Reply> {
        val pending = comments.pendingComments.value
            .filter { it.rootId == rootId && it.parentId != 0L }
            .map { pending ->
                Reply(
                    rpid = pending.rpid,
                    rootId = rootId,
                    parentId = pending.parentId,
                    author = if (pending.author.name.isBlank()) UserSummary(name = "我") else pending.author,
                    content = pending.content,
                    createdAtSec = pending.createdAtSec,
                )
            }
        val sent = sentRepliesByRoot[rootId].orEmpty()
        return (pending + sent).distinctBy { it.rpid }
    }

    private fun recordServerReplyCount(rootId: Long, count: Int) {
        val normalized = count.coerceAtLeast(0)
        val previous = serverReplyCounts[rootId] ?: 0
        serverReplyCounts[rootId] = maxOf(previous, normalized)
    }

    private fun recordLocalReplyBaseline(rootId: Long, reply: Reply) {
        val baseline = serverReplyCounts[rootId] ?: currentServerReplyCount(rootId)
        val history = sentReplyBaselineHistory.getOrPut(rootId) { ArrayList() }
        history.removeAll { it.rpid == reply.rpid }
        history.add(SentReplyBaseline(reply.rpid, baseline))
    }

    private fun currentServerReplyCount(rootId: Long): Int {
        if (replyRootId == rootId) {
            return maxOf(replyTotal, baseRootReplyCount)
        }
        return 0
    }

    /**
     * 统计尚未被服务端总数计入的本地回复数。
     *
     * 待发送的负 ID 回复总是增量。已发送回复按发送时的服务端总数为基线分组；同一基线的
     * 多条回复按发送顺序消费服务端总数的增量，只有排在前面的若干条视为已计入，其余继续
     * 作为本地增量，避免刷新或分页结果到达后重复加一或漏加。
     */
    private fun countUnaccountedReplies(
        rootId: Long,
        localReplies: List<Reply>,
        serverCount: Int,
        serverReplies: List<Reply>,
    ): Int {
        if (localReplies.isEmpty()) return 0
        val serverIds = serverReplies.mapTo(HashSet()) { it.rpid }
        val visibleSent = localReplies
            .filter { it.rpid > 0L && it.rpid !in serverIds }
            .mapTo(HashSet()) { it.rpid }
        val historyIds = HashSet<Long>()
        val grouped = LinkedHashMap<Int, MutableList<Long>>()
        for (record in sentReplyBaselineHistory[rootId].orEmpty()) {
            if (!historyIds.add(record.rpid)) continue
            grouped.getOrPut(record.baseline) { ArrayList() }.add(record.rpid)
        }
        var added = localReplies.count { it.rpid <= 0L }
        for ((baseline, rpids) in grouped) {
            val accounted = (serverCount - baseline).coerceIn(0, rpids.size)
            for (index in rpids.indices) {
                if (index >= accounted && rpids[index] in visibleSent) added++
            }
        }
        added += visibleSent.count { it !in historyIds }
        return added
    }

    private fun effectiveComment(comment: Comment): Comment {
        val merged = comments.effectiveComment(comment)
        val local = localInteractions[comment.rpid] ?: return merged
        return merged.copy(
            liked = local.liked,
            likeCount = local.likeCount,
            disliked = local.disliked,
        )
    }

    private fun effectiveReply(reply: Reply): Reply {
        val merged = comments.effectiveReply(reply)
        val local = localInteractions[reply.rpid] ?: return merged
        return merged.copy(
            liked = local.liked,
            likeCount = local.likeCount,
            disliked = local.disliked,
        )
    }

    private fun Comment.toReply(rootId: Long, parentId: Long, replyToName: String? = null): Reply = Reply(
        rpid = rpid,
        rootId = if (this.rootId > 0L) this.rootId else rootId,
        parentId = if (this.parentId > 0L) this.parentId else parentId,
        author = if (author.name.isBlank()) UserSummary(name = "我") else author,
        content = content,
        likeCount = likeCount,
        liked = liked,
        createdAtSec = createdAtSec,
        replyToName = replyToName,
        disliked = disliked,
        images = images,
        emotes = emotes,
    )

    private fun loginSendError(): UiMessage = UiMessage(
        title = "需要登录",
        description = "登录后发表评论",
        canRetry = false,
        nextAction = UiNextAction.Login,
    )

    /** 页面销毁时取消分页与发送协程。 */
    fun release() {
        sheetJob?.cancel()
        replyJob?.cancel()
        sendJob?.cancel()
        replySendJob?.cancel()
    }
}
