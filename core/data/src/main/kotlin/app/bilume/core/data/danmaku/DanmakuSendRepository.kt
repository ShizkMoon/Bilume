package app.bilume.core.data.danmaku

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.network.T26Pending
import app.bilume.core.network.T26PendingApi
import app.bilume.core.network.UnfrozenT26PendingApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

data class DanmakuSendAck(
    val dmid: Long? = null,
    val visible: Boolean? = null,
)

/**
 * 弹幕发送端点端口（T26 未冻结）。默认实现委托 [UnfrozenT26PendingApi]，
 * 仅返回类型化失败，不发起任何未核实网络请求；冻结后只替换适配器。
 */
fun interface DanmakuSendEndpoint {
    suspend fun send(cid: Long, message: String, progressMs: Long, mode: Int): AppResult<DanmakuSendAck>
}

@OptIn(T26Pending::class)
class T26PendingDanmakuSendEndpoint(
    private val pending: T26PendingApi = UnfrozenT26PendingApi(),
) : DanmakuSendEndpoint {
    override suspend fun send(
        cid: Long,
        message: String,
        progressMs: Long,
        mode: Int,
    ): AppResult<DanmakuSendAck> = when (val result = pending.danmakuSend(cid, message, progressMs, mode)) {
        is AppResult.Success -> AppResult.Success(
            DanmakuSendAck(dmid = result.value.dmid, visible = result.value.visible),
        )
        is AppResult.Failure -> AppResult.Failure(result.error)
    }
}

enum class DanmakuSendPhase {
    Editing,
    Submitting,
    Confirmed,
    Cooldown,
    Failed,
}

data class PendingDanmaku(
    val localId: Long,
    val cid: Long,
    val content: String,
    val progressMs: Int,
    val mode: DanmakuMode,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val phase: DanmakuSendPhase = DanmakuSendPhase.Submitting,
    val dmid: Long? = null,
    val error: AppError? = null,
)

data class DanmakuDraft(
    val cid: Long,
    val content: String = "",
    val progressMs: Int = 0,
    val mode: DanmakuMode = DanmakuMode.Scroll,
    val updatedAtMs: Long = 0L,
)

data class DanmakuSendState(
    val cid: Long,
    val phase: DanmakuSendPhase = DanmakuSendPhase.Editing,
    val draft: DanmakuDraft? = null,
    val pending: List<PendingDanmaku> = emptyList(),
    val cooldownUntilMs: Long? = null,
    val error: AppError? = null,
    val charLimit: Int? = null,
)

/**
 * 弹幕发送仓库（docs/danmaku-engine.md §10）。
 *
 * - 状态机：Editing → Submitting → Confirmed / Failed，服务端冷却时进入 Cooldown；
 * - 同一 cid 同时只允许一个在途发送；pending 使用负数本地 ID，TTL [PENDING_TTL_MS]；
 * - 分段刷新时 [reconcileSegment] 按内容相同、模式相同、进度差 ≤ [DEDUPE_WINDOW_MS] 收敛到服务端条目；
 * - 失败/取消立即移除 pending；失败保留草稿；未登录本地拦截并保留草稿，不调用端点；
 * - 草稿与 pending 只保存在内存，不落盘；冷却与字数上限以服务端为准，不写死。
 */
@OptIn(T26Pending::class)
class DanmakuSendRepository(
    private val endpoint: DanmakuSendEndpoint = T26PendingDanmakuSendEndpoint(),
    private val isLoggedIn: () -> Boolean = { false },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val pendingTtlMs: Long = PENDING_TTL_MS,
    private val dedupeWindowMs: Int = DEDUPE_WINDOW_MS,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
) {
    private val lock = Any()
    private val pendingIdGenerator = AtomicLong(0L)
    private val inFlightJobs = HashMap<Long, Job>()

    private val _states = MutableStateFlow<Map<Long, DanmakuSendState>>(emptyMap())
    val states: StateFlow<Map<Long, DanmakuSendState>> = _states.asStateFlow()

    fun state(cid: Long): DanmakuSendState = _states.value[cid] ?: DanmakuSendState(cid)

    fun observeState(cid: Long): Flow<DanmakuSendState> =
        _states.map { it[cid] ?: DanmakuSendState(cid) }.distinctUntilChanged()

    fun pending(cid: Long): List<PendingDanmaku> = state(cid).pending

    /** 更新输入草稿；不落盘。 */
    fun updateDraft(
        cid: Long,
        content: String,
        progressMs: Int = 0,
        mode: DanmakuMode = DanmakuMode.Scroll,
    ) {
        val now = clockMs()
        updateState(cid) { current ->
            val cooldownActive = current.cooldownUntilMs?.let { it > now } == true
            current.copy(
                phase = when {
                    current.phase == DanmakuSendPhase.Submitting -> current.phase
                    cooldownActive -> DanmakuSendPhase.Cooldown
                    else -> DanmakuSendPhase.Editing
                },
                draft = DanmakuDraft(
                    cid = cid,
                    content = content,
                    progressMs = progressMs.coerceAtLeast(0),
                    mode = mode,
                    updatedAtMs = now,
                ),
                error = if (cooldownActive) current.error else null,
            )
        }
    }

    fun clearDraft(cid: Long) {
        updateState(cid) { current ->
            current.copy(
                draft = null,
                error = null,
                phase = if (current.phase == DanmakuSendPhase.Submitting) {
                    current.phase
                } else {
                    DanmakuSendPhase.Editing
                },
            )
        }
    }

    /** 设置服务端下发的冷却截止时间。 */
    fun setCooldown(cid: Long, untilMs: Long) {
        val now = clockMs()
        updateState(cid) { current ->
            if (untilMs > now) {
                current.copy(phase = DanmakuSendPhase.Cooldown, cooldownUntilMs = untilMs)
            } else {
                current.copy(
                    phase = if (current.phase == DanmakuSendPhase.Cooldown) DanmakuSendPhase.Editing else current.phase,
                    cooldownUntilMs = null,
                )
            }
        }
    }

    /** 服务端返回字数上限时记录；不写死默认值。 */
    fun setCharLimit(cid: Long, limit: Int?) {
        updateState(cid) { it.copy(charLimit = limit?.takeIf { value -> value > 0 }) }
    }

    suspend fun submit(
        cid: Long,
        content: String,
        progressMs: Int,
        mode: DanmakuMode = DanmakuMode.Scroll,
    ): AppResult<PendingDanmaku> {
        if (cid <= 0L) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("cid 必须大于 0")))
        }
        val text = content.trim()
        if (text.isEmpty()) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("弹幕内容不能为空")))
        }
        val safeProgress = progressMs.coerceAtLeast(0)
        val now = clockMs()

        if (!isLoggedIn()) {
            val draft = DanmakuDraft(cid, text, safeProgress, mode, now)
            updateState(cid) {
                it.copy(
                    phase = DanmakuSendPhase.Failed,
                    draft = draft,
                    error = AppError.LoginRequired,
                )
            }
            return AppResult.Failure(AppError.LoginRequired)
        }

        val pending: PendingDanmaku
        synchronized(lock) {
            val current = _states.value[cid] ?: DanmakuSendState(cid)
            if (current.phase == DanmakuSendPhase.Submitting || inFlightJobs[cid]?.isActive == true) {
                return AppResult.Failure(
                    AppError.Api(code = -1, message = "弹幕正在发送中", kind = ApiErrorKind.Unknown),
                )
            }
            val cooldownUntil = current.cooldownUntilMs
            if (cooldownUntil != null && now < cooldownUntil) {
                _states.value = _states.value + (cid to current.copy(
                    phase = DanmakuSendPhase.Cooldown,
                    draft = DanmakuDraft(cid, text, safeProgress, mode, now),
                    error = AppError.Api(code = -1, message = "弹幕发送冷却中", kind = ApiErrorKind.Unknown),
                ))
                return AppResult.Failure(
                    AppError.Api(code = -1, message = "弹幕发送冷却中", kind = ApiErrorKind.Unknown),
                )
            }
            val localId = pendingIdGenerator.decrementAndGet()
            pending = PendingDanmaku(
                localId = localId,
                cid = cid,
                content = text,
                progressMs = safeProgress,
                mode = mode,
                createdAtMs = now,
                expiresAtMs = now + pendingTtlMs,
                phase = DanmakuSendPhase.Submitting,
            )
            _states.value = _states.value + (cid to current.copy(
                phase = DanmakuSendPhase.Submitting,
                draft = DanmakuDraft(cid, text, safeProgress, mode, now),
                pending = current.pending + pending,
                cooldownUntilMs = cooldownUntil?.takeIf { it > now },
                error = null,
            ))
        }

        val selfJob = currentCoroutineContext()[Job]
        synchronized(lock) {
            if (selfJob != null) inFlightJobs[cid] = selfJob
        }
        return try {
            val result = withContext(dispatcherProvider.io) {
                endpoint.send(cid, text, safeProgress.toLong(), mode.protoValue)
            }
            when (result) {
                is AppResult.Success -> {
                    val confirmed = markConfirmed(cid, pending, result.value.dmid)
                    AppResult.Success(confirmed)
                }
                is AppResult.Failure -> {
                    failPending(cid, pending, result.error)
                    AppResult.Failure(result.error)
                }
            }
        } catch (cancellation: CancellationException) {
            cancelPendingInternal(cid, pending.localId)
            throw cancellation
        } catch (throwable: Throwable) {
            val error = AppError.Unknown(throwable)
            failPending(cid, pending, error)
            AppResult.Failure(error)
        } finally {
            synchronized(lock) {
                if (selfJob != null && inFlightJobs[cid] === selfJob) {
                    inFlightJobs.remove(cid)
                }
            }
        }
    }

    /** 取消指定视频的在途/待收敛弹幕，立即移除 pending 并保留草稿。 */
    fun cancel(cid: Long) {
        val job: Job?
        synchronized(lock) {
            job = inFlightJobs.remove(cid)
            val current = _states.value[cid] ?: DanmakuSendState(cid)
            _states.value = _states.value + (cid to current.copy(
                phase = DanmakuSendPhase.Editing,
                pending = emptyList(),
                error = null,
            ))
        }
        job?.cancel()
    }

    /**
     * 分段刷新时收敛 pending：
     * - 过期 pending（超过 TTL）直接移除；
     * - 服务端条目满足内容相同、模式相同、进度差 ≤ [dedupeWindowMs] 时替换并移除对应 pending；
     * - 返回服务端条目 + 尚未收敛的 pending（负 ID），按进度与 ID 排序。
     */
    fun reconcileSegment(cid: Long, serverItems: List<Danmaku>): List<Danmaku> {
        val now = clockMs()
        val unmatchedPending: List<PendingDanmaku>
        synchronized(lock) {
            val current = _states.value[cid] ?: DanmakuSendState(cid)
            val active = current.pending.filter { now < it.expiresAtMs }
            val matchedIds = HashSet<Long>()
            for (server in serverItems) {
                val match = active.firstOrNull { pending ->
                    pending.localId !in matchedIds &&
                        pending.content == server.content &&
                        pending.mode == server.mode &&
                        abs(server.progressMs - pending.progressMs) <= dedupeWindowMs
                }
                if (match != null) matchedIds.add(match.localId)
            }
            unmatchedPending = active.filterNot { it.localId in matchedIds }
            if (unmatchedPending != current.pending) {
                _states.value = _states.value + (cid to current.copy(pending = unmatchedPending))
            }
        }
        val pendingItems = unmatchedPending.map { pending ->
            Danmaku(
                id = pending.localId,
                progressMs = pending.progressMs,
                mode = pending.mode,
                content = pending.content,
                ctimeSec = pending.createdAtMs / 1000L,
            )
        }
        return (serverItems + pendingItems).sortedWith(compareBy({ it.progressMs }, { it.id }))
    }

    /** 清理指定视频的过期 pending；返回剩余 pending 数量。 */
    fun purgeExpired(cid: Long, nowMs: Long = clockMs()): Int {
        val remaining: Int
        synchronized(lock) {
            val current = _states.value[cid] ?: DanmakuSendState(cid)
            val active = current.pending.filter { nowMs < it.expiresAtMs }
            if (active.size != current.pending.size) {
                _states.value = _states.value + (cid to current.copy(pending = active))
            }
            remaining = active.size
        }
        return remaining
    }

    /** 退出登录/切换账号时清空内存状态并取消在途任务。 */
    fun clearAll() {
        val jobs: List<Job>
        synchronized(lock) {
            jobs = inFlightJobs.values.toList()
            inFlightJobs.clear()
            _states.value = emptyMap()
        }
        jobs.forEach { it.cancel() }
    }

    private fun markConfirmed(cid: Long, pending: PendingDanmaku, dmid: Long?): PendingDanmaku {
        val confirmed = pending.copy(phase = DanmakuSendPhase.Confirmed, dmid = dmid, error = null)
        synchronized(lock) {
            val current = _states.value[cid] ?: DanmakuSendState(cid)
            val exists = current.pending.any { it.localId == pending.localId }
            _states.value = _states.value + (cid to current.copy(
                phase = DanmakuSendPhase.Confirmed,
                draft = null,
                pending = if (exists) {
                    current.pending.map { if (it.localId == pending.localId) confirmed else it }
                } else {
                    current.pending
                },
                error = null,
            ))
        }
        return confirmed
    }

    private fun failPending(cid: Long, pending: PendingDanmaku, error: AppError) {
        synchronized(lock) {
            val current = _states.value[cid] ?: DanmakuSendState(cid)
            _states.value = _states.value + (cid to current.copy(
                phase = DanmakuSendPhase.Failed,
                pending = current.pending.filterNot { it.localId == pending.localId },
                draft = current.draft ?: DanmakuDraft(
                    cid = cid,
                    content = pending.content,
                    progressMs = pending.progressMs,
                    mode = pending.mode,
                    updatedAtMs = clockMs(),
                ),
                error = error,
            ))
        }
    }

    private fun cancelPendingInternal(cid: Long, localId: Long) {
        synchronized(lock) {
            val current = _states.value[cid] ?: DanmakuSendState(cid)
            _states.value = _states.value + (cid to current.copy(
                phase = DanmakuSendPhase.Editing,
                pending = current.pending.filterNot { it.localId == localId },
                draft = current.draft ?: DanmakuDraft(
                    cid = cid,
                    content = current.pending.firstOrNull { it.localId == localId }?.content.orEmpty(),
                    progressMs = current.pending.firstOrNull { it.localId == localId }?.progressMs ?: 0,
                    mode = current.pending.firstOrNull { it.localId == localId }?.mode ?: DanmakuMode.Scroll,
                    updatedAtMs = clockMs(),
                ),
                error = null,
            ))
        }
    }

    private fun updateState(cid: Long, transform: (DanmakuSendState) -> DanmakuSendState) {
        synchronized(lock) {
            val current = _states.value[cid] ?: DanmakuSendState(cid)
            _states.value = _states.value + (cid to transform(current))
        }
    }

    companion object {
        /** 本地 pending 展示 TTL：30 秒。 */
        const val PENDING_TTL_MS: Long = 30_000L

        /** 与服务端分段条目收敛的进度容差：1000ms。 */
        const val DEDUPE_WINDOW_MS: Int = 1_000
    }
}
