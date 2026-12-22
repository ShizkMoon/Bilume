package app.bilume.core.data.timeline

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.data.support.currentOrDefault
import app.bilume.core.database.DatabaseCacheTtl
import app.bilume.core.database.dao.TimelineMarkDao
import app.bilume.core.database.entity.TimelineMarkEntity
import app.bilume.core.datastore.SkipCategory
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.player.AutoSkipDecision
import app.bilume.core.player.AutoSkipPolicy
import app.bilume.core.player.AutoSkipState
import app.bilume.core.player.SponsorBlockParser
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkAssembler
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.player.TimelineMarkSource
import app.bilume.core.player.ViewPointsParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/** 官方 `view_points` 章节输入（已由秒转毫秒）。 */
data class TimelineChapter(
    val fromMs: Long,
    val toMs: Long,
    val content: String,
)

data class TimelineMarkRequest(
    val bvid: String,
    val durationMs: Long,
    val viewPoints: List<TimelineChapter> = emptyList(),
    val danmakuProgressMs: List<Long> = emptyList(),
    val customMarks: List<TimelineMark> = emptyList(),
    val forceRefresh: Boolean = false,
)

data class TimelineMarkResult(
    val marks: List<TimelineMark>,
    val fromCache: Boolean,
    val stale: Boolean,
    val remoteError: AppError? = null,
)

data class SponsorBlockResponse(
    val code: Int,
    val body: String,
)

/**
 * SponsorBlock 兼容节点的 HTTP 传输抽象；默认实现使用独立无 Cookie 的 OkHttp 客户端。
 * 只发送调用方传入的 Header（UA 与 Accept）。
 */
fun interface SponsorBlockTransport {
    suspend fun get(url: String, headers: Map<String, String>, timeoutMs: Long): SponsorBlockResponse
}

class OkHttpSponsorBlockTransport(
    private val client: OkHttpClient = defaultClient(),
) : SponsorBlockTransport {
    override suspend fun get(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long,
    ): SponsorBlockResponse = suspendCancellableCoroutine { continuation ->
        val builder = Request.Builder().url(url)
        headers.forEach { (name, value) -> builder.header(name, value) }
        val call = client.newCall(builder.build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val body = try {
                            resp.body?.string().orEmpty()
                        } catch (_: IOException) {
                            ""
                        }
                        if (continuation.isActive) {
                            continuation.resume(SponsorBlockResponse(resp.code, body)) { _, _, _ -> }
                        }
                    }
                }
            },
        )
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .cache(null)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .callTimeout(2, TimeUnit.SECONDS)
            .build()
    }
}

/**
 * 时间轴标记仓库（docs/player-engine.md §12）。
 *
 * - 默认节点为空；节点为空或开关关闭时不发起任何请求，只组合 view_points、本地弹幕密度与自定义标记；
 * - 隐私：请求路径只含 `sha256(bvid)` 前 4 位 hex，Header 只有 `User-Agent: Bilume/<version>` 与 `Accept`；
 * - Room 缓存 TTL 24h；网络失败/离线回退旧缓存；成功刷新原子替换该 bvid 的缓存；
 * - 合并、本地密度与自动跳过决策复用 core:player 的 `TimelineMarkAssembler` / `AutoSkipPolicy`。
 */
class TimelineMarkRepository(
    private val timelineMarkDao: TimelineMarkDao? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val transport: SponsorBlockTransport = OkHttpSponsorBlockTransport(),
    private val scope: CoroutineScope? = null,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
    private val appVersion: String = DEFAULT_APP_VERSION,
    private val ttlSec: Long = DatabaseCacheTtl.TIMELINE_MARKS_SEC,
    private val requestTimeoutMs: Long = REQUEST_TIMEOUT_MS,
) {
    private val refreshLock = Any()
    private val refreshInFlight = HashSet<String>()

    fun observeMarks(bvid: String): Flow<List<TimelineMark>> {
        val dao = timelineMarkDao ?: return flowOf(emptyList())
        return dao.observeAll(bvid).map(::entitiesToMarks)
    }

    suspend fun cachedMarks(bvid: String): List<TimelineMark> {
        val dao = timelineMarkDao ?: return emptyList()
        return try {
            entitiesToMarks(dao.getAll(bvid))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 同步（不访问网络）组装当前可用的标记：缓存 + view_points + 本地密度 + 自定义。 */
    suspend fun immediateMarks(request: TimelineMarkRequest): List<TimelineMark> {
        val timelinePrefs = settingsRepository.currentOrDefault().timeline
        val remoteAllowed = timelinePrefs.marksEnabled && timelinePrefs.sponsorBlockNodeUrl.isNotBlank()
        val cached = if (remoteAllowed) cachedMarks(request.bvid) else emptyList()
        val viewPoints = viewPointMarks(request)
        val fresh = assemble(
            sponsorMarks = emptyList(),
            viewPoints = viewPoints,
            danmakuProgressMs = request.danmakuProgressMs,
            durationMs = request.durationMs,
            customMarks = request.customMarks,
        )
        if (cached.isEmpty()) return fresh
        return app.bilume.core.player.TimelineMarkMerger.merge(cached, fresh)
    }

    /**
     * 加载完整时间轴：缓存未过期时直接返回；否则请求节点并合并各来源。
     * 节点失败时保留旧缓存（离线回退），不抛出网络错误。
     */
    suspend fun loadMarks(request: TimelineMarkRequest): TimelineMarkResult {
        val timelinePrefs = settingsRepository.currentOrDefault().timeline
        val remoteAllowed = timelinePrefs.marksEnabled && timelinePrefs.sponsorBlockNodeUrl.isNotBlank()
        val viewPoints = viewPointMarks(request)
        if (!remoteAllowed) {
            val marks = assemble(
                sponsorMarks = emptyList(),
                viewPoints = viewPoints,
                danmakuProgressMs = request.danmakuProgressMs,
                durationMs = request.durationMs,
                customMarks = request.customMarks,
            )
            return TimelineMarkResult(marks = marks, fromCache = false, stale = false)
        }

        val nowSec = clockSec()
        val cached = cachedMarks(request.bvid)
        val latestFetched = try {
            timelineMarkDao?.latestFetchedAtSec(request.bvid)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
        val cacheFresh = cached.isNotEmpty() && latestFetched != null &&
            nowSec - latestFetched < ttlSec && latestFetched <= nowSec
        if (cacheFresh && !request.forceRefresh) {
            return TimelineMarkResult(marks = cached, fromCache = true, stale = false)
        }

        val sponsorResult = fetchSponsorMarks(
            bvid = request.bvid,
            durationMs = request.durationMs,
            nodeUrl = timelinePrefs.sponsorBlockNodeUrl,
        )
        val remoteError = (sponsorResult as? AppResult.Failure)?.error
        if (sponsorResult is AppResult.Failure) {
            val fallback = if (cached.isNotEmpty()) cached else {
                assemble(
                    sponsorMarks = emptyList(),
                    viewPoints = viewPoints,
                    danmakuProgressMs = request.danmakuProgressMs,
                    durationMs = request.durationMs,
                    customMarks = request.customMarks,
                )
            }
            return TimelineMarkResult(
                marks = fallback,
                fromCache = cached.isNotEmpty(),
                stale = true,
                remoteError = remoteError,
            )
        }

        val sponsorMarks = (sponsorResult as AppResult.Success).value
        val fresh = assemble(
            sponsorMarks = sponsorMarks,
            viewPoints = viewPoints,
            danmakuProgressMs = request.danmakuProgressMs,
            durationMs = request.durationMs,
            customMarks = request.customMarks,
        )
        if (fresh.isEmpty() && cached.isNotEmpty()) {
            return TimelineMarkResult(
                marks = cached,
                fromCache = true,
                stale = true,
                remoteError = null,
            )
        }
        if (fresh.isNotEmpty()) {
            persistBestEffort(request.bvid, fresh, nowSec)
        }
        return TimelineMarkResult(marks = fresh, fromCache = false, stale = false)
    }

    /** 后台刷新；同一 bvid 同时只保留一个刷新任务。 */
    fun refreshInBackground(request: TimelineMarkRequest): Job? {
        val coroutineScope = scope ?: return null
        synchronized(refreshLock) {
            if (!refreshInFlight.add(request.bvid)) return null
        }
        return coroutineScope.launch(dispatcherProvider.io) {
            try {
                loadMarks(request)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // 时间轴刷新失败静默降级，不影响播放。
            } finally {
                synchronized(refreshLock) { refreshInFlight.remove(request.bvid) }
            }
        }
    }

    suspend fun clear(bvid: String) {
        try {
            timelineMarkDao?.clear(bvid)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 清理失败不抛出。
        }
    }

    suspend fun clearAll() {
        try {
            timelineMarkDao?.clearAll()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 清理失败不抛出。
        }
    }

    private suspend fun fetchSponsorMarks(
        bvid: String,
        durationMs: Long,
        nodeUrl: String,
    ): AppResult<List<TimelineMark>> {
        val url = buildSkipSegmentsUrl(nodeUrl, bvid) ?: return AppResult.Success(emptyList())
        val headers = linkedMapOf(
            "User-Agent" to "$USER_AGENT_PREFIX$appVersion",
            "Accept" to "application/json",
        )
        var lastError: AppError? = null
        for (attempt in 0..MAX_RETRIES) {
            try {
                val response = transport.get(url, headers, requestTimeoutMs)
                if (response.code in 200..299) {
                    return AppResult.Success(SponsorBlockParser.parse(response.body, bvid, durationMs))
                }
                lastError = AppError.Http(response.code)
                if (response.code < 500 && response.code != 429) {
                    return AppResult.Failure(lastError)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                lastError = AppError.Unknown(throwable)
            }
        }
        return AppResult.Failure(lastError ?: AppError.Unknown(null))
    }

    private fun viewPointMarks(request: TimelineMarkRequest): List<TimelineMark> {
        if (request.viewPoints.isEmpty()) return emptyList()
        val points = request.viewPoints.map {
            ViewPointsParser.ViewPoint(fromMs = it.fromMs, toMs = it.toMs, content = it.content)
        }
        return ViewPointsParser.parse(points, request.durationMs)
    }

    private fun assemble(
        sponsorMarks: List<TimelineMark>,
        viewPoints: List<TimelineMark>,
        danmakuProgressMs: List<Long>,
        durationMs: Long,
        customMarks: List<TimelineMark>,
    ): List<TimelineMark> = TimelineMarkAssembler.assemble(
        sponsorMarks = sponsorMarks,
        viewPoints = viewPoints,
        danmakuProgressMs = danmakuProgressMs,
        durationMs = durationMs,
        customMarks = customMarks,
    )

    private suspend fun persistBestEffort(bvid: String, marks: List<TimelineMark>, nowSec: Long) {
        val dao = timelineMarkDao ?: return
        try {
            dao.replaceForBvid(bvid, marksToEntities(bvid, marks, nowSec))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 缓存写入失败不影响返回的标记。
        }
    }

    companion object {
        const val DEFAULT_APP_VERSION: String = "1.0.0"
        const val USER_AGENT_PREFIX: String = "Bilume/"
        const val REQUEST_TIMEOUT_MS: Long = 2_000L
        const val MAX_RETRIES: Int = 1

        /** `sha256(bvid)` 小写 hex 前 4 位。 */
        fun hashPrefix(bvid: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(bvid.toByteArray(Charsets.UTF_8))
            val hex = buildString(digest.size * 2) {
                for (byte in digest) {
                    append(HEX_CHARS[(byte.toInt() ushr 4) and 0x0F])
                    append(HEX_CHARS[byte.toInt() and 0x0F])
                }
            }
            return hex.take(4)
        }

        fun buildSkipSegmentsUrl(nodeUrl: String, bvid: String): String? {
            val trimmed = nodeUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            if (!trimmed.startsWith("https://", ignoreCase = true) &&
                !trimmed.startsWith("http://", ignoreCase = true)
            ) {
                return null
            }
            if (bvid.isBlank()) return null
            return "$trimmed/api/skipSegments/${hashPrefix(bvid)}"
        }

        fun marksToEntities(bvid: String, marks: List<TimelineMark>, fetchedAtSec: Long): List<TimelineMarkEntity> =
            marks.map { mark ->
                TimelineMarkEntity(
                    bvid = bvid,
                    startMs = mark.startMs,
                    endMs = mark.endMs,
                    kind = mark.kind.name,
                    label = mark.label,
                    source = mark.source.name,
                    fetchedAtSec = fetchedAtSec,
                )
            }

        fun entitiesToMarks(entities: List<TimelineMarkEntity>): List<TimelineMark> {
            val result = ArrayList<TimelineMark>(entities.size)
            for (entity in entities) {
                val kind = enumValueOrNull<TimelineMarkKind>(entity.kind) ?: continue
                val source = enumValueOrNull<TimelineMarkSource>(entity.source) ?: continue
                if (entity.startMs < 0L || entity.endMs < entity.startMs) continue
                result.add(
                    TimelineMark(
                        startMs = entity.startMs,
                        endMs = entity.endMs,
                        kind = kind,
                        label = entity.label,
                        source = source,
                    ),
                )
            }
            return result.sortedWith(compareBy({ it.startMs }, { it.endMs }))
        }

        private inline fun <reified T : Enum<T>> enumValueOrNull(name: String): T? = try {
            enumValueOf<T>(name)
        } catch (_: IllegalArgumentException) {
            null
        }

        private const val HEX_CHARS = "0123456789abcdef"
    }
}

/** 设置分类到 core:player 自动跳过决策的映射。 */
object TimelineSkipPolicy {
    fun enabledKinds(categories: Set<SkipCategory>): Set<TimelineMarkKind> =
        categories.mapTo(HashSet()) { category ->
            when (category) {
                SkipCategory.Sponsor -> TimelineMarkKind.Sponsor
                SkipCategory.SelfPromo -> TimelineMarkKind.SelfPromo
                SkipCategory.Intro -> TimelineMarkKind.Intro
                SkipCategory.Outro -> TimelineMarkKind.Outro
                SkipCategory.Filler -> TimelineMarkKind.Filler
                SkipCategory.Interaction -> TimelineMarkKind.Interaction
                SkipCategory.Preview -> TimelineMarkKind.Preview
            }
        }

    fun decide(
        positionMs: Long,
        marks: List<TimelineMark>,
        enabledCategories: Set<SkipCategory>,
        state: AutoSkipState,
        nowMs: Long,
    ): AutoSkipDecision? = AutoSkipPolicy.decide(
        positionMs = positionMs,
        marks = marks,
        enabledKinds = enabledKinds(enabledCategories),
        state = state,
        nowMs = nowMs,
    )
}
