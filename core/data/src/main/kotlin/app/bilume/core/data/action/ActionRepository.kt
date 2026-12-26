package app.bilume.core.data.action

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.support.unsupportedEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ActionKind {
    Like,
    Coin,
    Favorite,
    Follow,
    Forward,
}

sealed interface ActionInvalidation {
    val kind: ActionKind

    data class Video(val bvid: String, override val kind: ActionKind) : ActionInvalidation

    data class User(val mid: Long, override val kind: ActionKind) : ActionInvalidation

    data class Dynamic(val dynamicId: String, override val kind: ActionKind) : ActionInvalidation
}

/** 视频/用户的互动状态（乐观更新后覆盖原始模型字段）。 */
data class ActionState(
    val liked: Boolean = false,
    val likeCount: Int = 0,
    val coinCount: Int = 0,
    val coined: Boolean = false,
    val favorited: Boolean = false,
    val favoriteCount: Int = 0,
    val followed: Boolean = false,
    val followerCount: Int = 0,
    val forwarded: Boolean = false,
    val forwardCount: Int = 0,
    /** 仓库写入的动作所有权；merge 时只覆盖已标记 kind 的字段。 */
    val applied: Set<ActionKind> = emptySet(),
)

/**
 * 互动写操作端口。当前 [app.bilume.core.network.BiliApi] 不暴露写接口，默认实现返回类型化失败；
 * 后续冻结真实端点后仅替换本端口实现。
 */
interface ActionApi {
    suspend fun like(bvid: String, aid: Long, liked: Boolean): AppResult<Unit>

    suspend fun coin(bvid: String, aid: Long, count: Int): AppResult<Unit>

    suspend fun favorite(bvid: String, aid: Long, favorite: Boolean, folderId: Long?): AppResult<Unit>

    suspend fun follow(mid: Long, follow: Boolean): AppResult<Unit>

    suspend fun forward(bvid: String, aid: Long, content: String?): AppResult<Unit>

    /** 动态点赞/取消（含图文、文章等非视频动态）。 */
    suspend fun likeDynamic(dynamicId: String, liked: Boolean): AppResult<Unit> =
        AppResult.Failure(unsupportedEndpoint("动态点赞端点未启用"))
}

class UnsupportedActionApi : ActionApi {
    override suspend fun like(bvid: String, aid: Long, liked: Boolean): AppResult<Unit> =
        AppResult.Failure(unsupportedEndpoint("点赞端点未启用"))

    override suspend fun coin(bvid: String, aid: Long, count: Int): AppResult<Unit> =
        AppResult.Failure(unsupportedEndpoint("投币端点未启用"))

    override suspend fun favorite(
        bvid: String,
        aid: Long,
        favorite: Boolean,
        folderId: Long?,
    ): AppResult<Unit> = AppResult.Failure(unsupportedEndpoint("收藏端点未启用"))

    override suspend fun follow(mid: Long, follow: Boolean): AppResult<Unit> =
        AppResult.Failure(unsupportedEndpoint("关注端点未启用"))

    override suspend fun forward(bvid: String, aid: Long, content: String?): AppResult<Unit> =
        AppResult.Failure(unsupportedEndpoint("转发端点未启用"))
}

/**
 * 互动动作仓库：点赞/投币/收藏/关注/转发的乐观更新、防重复、失败回滚与失效事件。
 *
 * - 单一状态源：[videoStates]/[userStates] 保存本地乐观覆盖；Library/Video 可读取覆盖值或订阅
 *   [invalidations] 在动作成功后刷新对应数据；
 * - 同一目标同一动作同一时刻只允许一个在途请求，重复调用返回当前状态且不重复请求；
 * - 失败或取消恢复动作前状态；成功发出 [ActionInvalidation]。
 */
class ActionRepository(
    private val api: ActionApi = UnsupportedActionApi(),
) {
    private val lock = Any()
    private val inFlight = HashSet<String>()

    private val _videoStates = MutableStateFlow<Map<String, ActionState>>(emptyMap())
    val videoStates: StateFlow<Map<String, ActionState>> = _videoStates.asStateFlow()

    private val _userStates = MutableStateFlow<Map<Long, ActionState>>(emptyMap())
    val userStates: StateFlow<Map<Long, ActionState>> = _userStates.asStateFlow()

    private val _dynamicStates = MutableStateFlow<Map<String, ActionState>>(emptyMap())
    val dynamicStates: StateFlow<Map<String, ActionState>> = _dynamicStates.asStateFlow()

    private val _invalidations = MutableSharedFlow<ActionInvalidation>(extraBufferCapacity = 32)
    val invalidations: SharedFlow<ActionInvalidation> = _invalidations.asSharedFlow()

    fun videoState(bvid: String, defaults: ActionState = ActionState()): ActionState =
        _videoStates.value[bvid]?.let { mergeVideo(defaults, it) } ?: defaults

    fun userState(mid: Long, defaults: ActionState = ActionState()): ActionState =
        _userStates.value[mid]?.let { mergeUser(defaults, it) } ?: defaults

    suspend fun toggleLike(
        bvid: String,
        aid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: ActionState? = null,
    ): AppResult<ActionState> {
        val defaults = (currentState ?: ActionState()).copy(
            liked = currentLiked,
            likeCount = currentLikeCount,
            applied = emptySet(),
        )
        val key = "like:$bvid"
        val previous: ActionState?
        val target: ActionState
        synchronized(lock) {
            if (!inFlight.add(key)) {
                return AppResult.Success(videoState(bvid, defaults))
            }
            previous = _videoStates.value[bvid]
            val base = (previous?.let { mergeVideo(defaults, it) } ?: defaults).copy(
                liked = currentLiked,
                likeCount = currentLikeCount,
            )
            val liked = !base.liked
            target = base.copy(
                liked = liked,
                likeCount = (base.likeCount + if (liked) 1 else -1).coerceAtLeast(0),
                applied = base.applied + ActionKind.Like,
            )
            _videoStates.value = _videoStates.value + (bvid to target)
        }
        return runVideoAction(
            key = key,
            bvid = bvid,
            previous = previous,
            target = target,
            kind = ActionKind.Like,
            call = { api.like(bvid, aid, target.liked) },
        )
    }

    suspend fun addCoin(
        bvid: String,
        aid: Long,
        count: Int = 1,
        currentCoinCount: Int = 0,
        currentState: ActionState? = null,
    ): AppResult<ActionState> {
        if (count <= 0) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("投币数量必须大于 0")))
        }
        val defaults = (currentState ?: ActionState()).copy(
            coinCount = currentCoinCount,
            applied = emptySet(),
        )
        val key = "coin:$bvid"
        val previous: ActionState?
        val target: ActionState
        synchronized(lock) {
            if (!inFlight.add(key)) {
                return AppResult.Success(videoState(bvid, defaults))
            }
            previous = _videoStates.value[bvid]
            val base = (previous?.let { mergeVideo(defaults, it) } ?: defaults).copy(
                coinCount = currentCoinCount,
            )
            target = base.copy(
                coinCount = base.coinCount + count,
                coined = true,
                applied = base.applied + ActionKind.Coin,
            )
            _videoStates.value = _videoStates.value + (bvid to target)
        }
        return runVideoAction(
            key = key,
            bvid = bvid,
            previous = previous,
            target = target,
            kind = ActionKind.Coin,
            call = { api.coin(bvid, aid, count) },
        )
    }

    suspend fun toggleFavorite(
        bvid: String,
        aid: Long,
        currentFavorited: Boolean,
        currentFavoriteCount: Int = 0,
        folderId: Long? = null,
        currentState: ActionState? = null,
    ): AppResult<ActionState> {
        val defaults = (currentState ?: ActionState()).copy(
            favorited = currentFavorited,
            favoriteCount = currentFavoriteCount,
            applied = emptySet(),
        )
        val key = "favorite:$bvid"
        val previous: ActionState?
        val target: ActionState
        synchronized(lock) {
            if (!inFlight.add(key)) {
                return AppResult.Success(videoState(bvid, defaults))
            }
            previous = _videoStates.value[bvid]
            val base = (previous?.let { mergeVideo(defaults, it) } ?: defaults).copy(
                favorited = currentFavorited,
                favoriteCount = currentFavoriteCount,
            )
            val favorited = !base.favorited
            target = base.copy(
                favorited = favorited,
                favoriteCount = (base.favoriteCount + if (favorited) 1 else -1).coerceAtLeast(0),
                applied = base.applied + ActionKind.Favorite,
            )
            _videoStates.value = _videoStates.value + (bvid to target)
        }
        return runVideoAction(
            key = key,
            bvid = bvid,
            previous = previous,
            target = target,
            kind = ActionKind.Favorite,
            call = { api.favorite(bvid, aid, target.favorited, folderId) },
        )
    }

    suspend fun toggleFollow(
        mid: Long,
        currentFollowing: Boolean,
        currentFollowerCount: Int = 0,
        currentState: ActionState? = null,
    ): AppResult<ActionState> {
        val defaults = (currentState ?: ActionState()).copy(
            followed = currentFollowing,
            followerCount = currentFollowerCount,
            applied = emptySet(),
        )
        val key = "follow:$mid"
        val previous: ActionState?
        val target: ActionState
        synchronized(lock) {
            if (!inFlight.add(key)) {
                return AppResult.Success(userState(mid, defaults))
            }
            previous = _userStates.value[mid]
            val base = (previous?.let { mergeUser(defaults, it) } ?: defaults).copy(
                followed = currentFollowing,
                followerCount = currentFollowerCount,
            )
            val followed = !base.followed
            target = base.copy(
                followed = followed,
                followerCount = (base.followerCount + if (followed) 1 else -1).coerceAtLeast(0),
                applied = base.applied + ActionKind.Follow,
            )
            _userStates.value = _userStates.value + (mid to target)
        }
        return try {
            when (val result = api.follow(mid, target.followed)) {
                is AppResult.Success -> {
                    _invalidations.tryEmit(ActionInvalidation.User(mid, ActionKind.Follow))
                    AppResult.Success(target)
                }
                is AppResult.Failure -> {
                    rollbackUser(mid, previous, ActionKind.Follow)
                    AppResult.Failure(result.error)
                }
            }
        } catch (cancellation: CancellationException) {
            rollbackUser(mid, previous, ActionKind.Follow)
            throw cancellation
        } catch (throwable: Throwable) {
            rollbackUser(mid, previous, ActionKind.Follow)
            AppResult.Failure(AppError.Unknown(throwable))
        } finally {
            synchronized(lock) { inFlight.remove(key) }
        }
    }

    suspend fun forward(
        bvid: String,
        aid: Long,
        content: String? = null,
        currentForwardCount: Int = 0,
        currentState: ActionState? = null,
    ): AppResult<ActionState> {
        val defaults = (currentState ?: ActionState()).copy(
            forwardCount = currentForwardCount,
            applied = emptySet(),
        )
        val key = "forward:$bvid"
        val previous: ActionState?
        val target: ActionState
        synchronized(lock) {
            if (!inFlight.add(key)) {
                return AppResult.Success(videoState(bvid, defaults))
            }
            previous = _videoStates.value[bvid]
            val base = (previous?.let { mergeVideo(defaults, it) } ?: defaults).copy(
                forwardCount = currentForwardCount,
            )
            target = base.copy(
                forwarded = true,
                forwardCount = base.forwardCount + 1,
                applied = base.applied + ActionKind.Forward,
            )
            _videoStates.value = _videoStates.value + (bvid to target)
        }
        return runVideoAction(
            key = key,
            bvid = bvid,
            previous = previous,
            target = target,
            kind = ActionKind.Forward,
            call = { api.forward(bvid, aid, content) },
        )
    }

    /**
     * 乐观切换动态点赞；与视频点赞共用同一套在途保护、失败回滚与状态快照。
     */
    suspend fun toggleDynamicLike(
        dynamicId: String,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: ActionState? = null,
    ): AppResult<ActionState> {
        if (dynamicId.isBlank()) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("动态 ID 不能为空")))
        }
        val defaults = (currentState ?: ActionState()).copy(
            liked = currentLiked,
            likeCount = currentLikeCount,
            applied = emptySet(),
        )
        val key = "dyn-like:$dynamicId"
        val previous: ActionState?
        val target: ActionState
        synchronized(lock) {
            if (!inFlight.add(key)) {
                return AppResult.Success(
                    _dynamicStates.value[dynamicId]?.let { mergeVideo(defaults, it) } ?: defaults,
                )
            }
            previous = _dynamicStates.value[dynamicId]
            val base = (previous?.let { mergeVideo(defaults, it) } ?: defaults).copy(
                liked = currentLiked,
                likeCount = currentLikeCount,
            )
            val liked = !base.liked
            target = base.copy(
                liked = liked,
                likeCount = (base.likeCount + if (liked) 1 else -1).coerceAtLeast(0),
                applied = base.applied + ActionKind.Like,
            )
            _dynamicStates.value = _dynamicStates.value + (dynamicId to target)
        }
        return try {
            when (val result = api.likeDynamic(dynamicId, target.liked)) {
                is AppResult.Success -> {
                    _invalidations.tryEmit(ActionInvalidation.Dynamic(dynamicId, ActionKind.Like))
                    AppResult.Success(target)
                }
                is AppResult.Failure -> {
                    rollbackDynamic(dynamicId, previous, ActionKind.Like)
                    AppResult.Failure(result.error)
                }
            }
        } catch (cancellation: CancellationException) {
            rollbackDynamic(dynamicId, previous, ActionKind.Like)
            throw cancellation
        } catch (throwable: Throwable) {
            rollbackDynamic(dynamicId, previous, ActionKind.Like)
            AppResult.Failure(AppError.Unknown(throwable))
        } finally {
            synchronized(lock) { inFlight.remove(key) }
        }
    }

    fun clearLocalState() {
        synchronized(lock) {
            _videoStates.value = emptyMap()
            _userStates.value = emptyMap()
            _dynamicStates.value = emptyMap()
        }
    }

    private suspend fun runVideoAction(
        key: String,
        bvid: String,
        previous: ActionState?,
        target: ActionState,
        kind: ActionKind,
        call: suspend () -> AppResult<Unit>,
    ): AppResult<ActionState> = try {
        when (val result = call()) {
            is AppResult.Success -> {
                _invalidations.tryEmit(ActionInvalidation.Video(bvid, kind))
                AppResult.Success(target)
            }
            is AppResult.Failure -> {
                rollbackVideo(bvid, previous, kind)
                AppResult.Failure(result.error)
            }
        }
    } catch (cancellation: CancellationException) {
        rollbackVideo(bvid, previous, kind)
        throw cancellation
    } catch (throwable: Throwable) {
        rollbackVideo(bvid, previous, kind)
        AppResult.Failure(AppError.Unknown(throwable))
    } finally {
        synchronized(lock) { inFlight.remove(key) }
    }

    private fun rollbackVideo(bvid: String, previous: ActionState?, kind: ActionKind) {
        synchronized(lock) {
            _videoStates.value = rollbackEntry(_videoStates.value, bvid, previous, kind)
        }
    }

    private fun rollbackDynamic(dynamicId: String, previous: ActionState?, kind: ActionKind) {
        synchronized(lock) {
            _dynamicStates.value = rollbackEntry(_dynamicStates.value, dynamicId, previous, kind)
        }
    }

    private fun rollbackUser(mid: Long, previous: ActionState?, kind: ActionKind) {
        synchronized(lock) {
            _userStates.value = rollbackEntry(_userStates.value, mid, previous, kind)
        }
    }

    private fun <K : Any> rollbackEntry(
        states: Map<K, ActionState>,
        key: K,
        previous: ActionState?,
        kind: ActionKind,
    ): Map<K, ActionState> {
        val current = states[key] ?: return states
        val restorePrevious = previous?.applied?.contains(kind) == true
        val restored = if (restorePrevious) {
            current.copyOwnedFrom(previous!!, kind).copy(applied = current.applied + kind)
        } else {
            current.clearOwned(kind).copy(applied = current.applied - kind)
        }
        return if (restored.applied.isEmpty()) states - key else states + (key to restored)
    }

    private fun ActionState.copyOwnedFrom(source: ActionState, kind: ActionKind): ActionState = when (kind) {
        ActionKind.Like -> copy(liked = source.liked, likeCount = source.likeCount)
        ActionKind.Coin -> copy(coinCount = source.coinCount, coined = source.coined)
        ActionKind.Favorite -> copy(favorited = source.favorited, favoriteCount = source.favoriteCount)
        ActionKind.Forward -> copy(forwarded = source.forwarded, forwardCount = source.forwardCount)
        ActionKind.Follow -> copy(followed = source.followed, followerCount = source.followerCount)
    }

    private fun ActionState.clearOwned(kind: ActionKind): ActionState = when (kind) {
        ActionKind.Like -> copy(liked = false, likeCount = 0)
        ActionKind.Coin -> copy(coinCount = 0, coined = false)
        ActionKind.Favorite -> copy(favorited = false, favoriteCount = 0)
        ActionKind.Forward -> copy(forwarded = false, forwardCount = 0)
        ActionKind.Follow -> copy(followed = false, followerCount = 0)
    }

    private fun mergeVideo(defaults: ActionState, override: ActionState): ActionState {
        if (override.applied.isEmpty()) {
            return defaults.copy(
                liked = override.liked,
                likeCount = override.likeCount,
                coinCount = if (override.coinCount > 0) override.coinCount else defaults.coinCount,
                coined = override.coined,
                favorited = override.favorited,
                favoriteCount = override.favoriteCount,
                forwarded = override.forwarded,
                forwardCount = override.forwardCount,
            )
        }
        var merged = defaults.copy(applied = defaults.applied + override.applied)
        if (ActionKind.Like in override.applied) {
            merged = merged.copy(liked = override.liked, likeCount = override.likeCount)
        }
        if (ActionKind.Coin in override.applied) {
            merged = merged.copy(coinCount = override.coinCount, coined = override.coined)
        }
        if (ActionKind.Favorite in override.applied) {
            merged = merged.copy(favorited = override.favorited, favoriteCount = override.favoriteCount)
        }
        if (ActionKind.Forward in override.applied) {
            merged = merged.copy(forwarded = override.forwarded, forwardCount = override.forwardCount)
        }
        return merged
    }

    private fun mergeUser(defaults: ActionState, override: ActionState): ActionState {
        if (override.applied.isNotEmpty() && ActionKind.Follow !in override.applied) return defaults
        return defaults.copy(
            followed = override.followed,
            followerCount = override.followerCount,
            applied = defaults.applied + override.applied,
        )
    }
}
