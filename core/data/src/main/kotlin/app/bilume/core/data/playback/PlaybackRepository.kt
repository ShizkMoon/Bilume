package app.bilume.core.data.playback

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.common.runCatchingApp
import app.bilume.core.data.danmaku.DanmakuRepository
import app.bilume.core.data.support.currentOrDefault
import app.bilume.core.data.timeline.TimelineChapter
import app.bilume.core.data.timeline.TimelineMarkRepository
import app.bilume.core.data.timeline.TimelineMarkRequest
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.network.BiliApi
import app.bilume.core.network.CookieStore
import app.bilume.core.network.PlayUrl
import app.bilume.core.network.PlayerV2Info
import app.bilume.core.player.CdnCandidate
import app.bilume.core.player.CdnProbeCache
import app.bilume.core.player.CdnProbePolicy
import app.bilume.core.player.CdnProbeRecord
import app.bilume.core.player.CdnSelectionContext
import app.bilume.core.player.DefaultCdnCandidateSelector
import app.bilume.core.player.NetworkClass
import app.bilume.core.player.OfflinePlaybackSource
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackMediaResolver
import app.bilume.core.player.PlaybackRequest
import app.bilume.core.player.PlaybackSupplement
import app.bilume.core.player.ResolvedPlayback
import app.bilume.core.player.SubtitleParser
import app.bilume.core.player.SubtitleTrack
import app.bilume.core.player.awaitCdnSelection
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * 播放源解析仓库（docs/player-engine.md §2、§4、§5、§7、§11、§12）。
 *
 * - 通过 [BiliApi.playUrl] 取流（已由网络层带 fnval=4048），按设置中的默认画质/编码策略处理；
 * - 未登录时把 1080P+ 请求降到 1080P；playurl 返回 -101/-111 时降档重试一次，不触发全局登出；
 * - 签名 URL 在内存缓存 [SIGNED_URL_CACHE_TTL_MS]（2 分钟），过期后重新请求；
 * - 用 [PlaybackMediaFactory] 生成 DASH（多 BaseURL、SegmentBase，失败回退 Progressive）并可注入清单目录；
 * - 字幕与 view_points 来自 `playerV2`，失败不影响播放；时间轴先返回可用标记，后台刷新不阻塞首帧。
 */
class PlaybackRepository(
    private val api: BiliApi,
    private val settingsRepository: SettingsRepository? = null,
    private val cookieStore: CookieStore? = null,
    private val timelineMarkRepository: TimelineMarkRepository? = null,
    private val danmakuRepository: DanmakuRepository? = null,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val capabilitiesProvider: () -> DecoderCapabilities = { DecoderCapabilities() },
    private val manifestDirectory: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val playUrlCacheTtlMs: Long = SIGNED_URL_CACHE_TTL_MS,
    private val offlineLookup: suspend (bvid: String, cid: Long, qn: Int) -> OfflinePlaybackSource? =
        { _, _, _ -> null },
    private val networkClassProvider: () -> NetworkClass = { NetworkClass.Unknown },
    private val cdnProbeRunner: (suspend (List<CdnCandidate>, CdnSelectionContext) -> List<CdnProbeRecord>)? = null,
    private val cdnProbeCache: CdnProbeCache? = null,
    private val probeScope: CoroutineScope? = null,
    private val playerInfoTimeoutMs: Long = PLAYER_V2_TIMEOUT_MS,
) : PlaybackMediaResolver {

    private data class CacheKey(val bvid: String, val cid: Long, val qn: Int)

    private data class CachedPlayUrl(val playUrl: PlayUrl, val fetchedAtMs: Long)

    private data class CachePlayerKey(val bvid: String, val cid: Long)

    private data class CachedPlayerInfo(val info: PlayerV2Info, val fetchedAtMs: Long)

    private data class ProbeKey(val host: String, val network: NetworkClass)

    private val playUrlCache = object : LinkedHashMap<CacheKey, CachedPlayUrl>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, CachedPlayUrl>?): Boolean =
            size > PLAY_URL_CACHE_CAPACITY
    }

    private val playerInfoCache = object : LinkedHashMap<CachePlayerKey, CachedPlayerInfo>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CachePlayerKey, CachedPlayerInfo>?): Boolean =
            size > PLAY_URL_CACHE_CAPACITY
    }

    private val playUrlFlight = SingleFlight<CacheKey, AppResult<PlayUrl>>()
    private val playerInfoFlight = SingleFlight<CachePlayerKey, Box<PlayerV2Info?>>()
    private val cdnSelector = DefaultCdnCandidateSelector()
    private val inFlightProbes = HashMap<ProbeKey, CompletableDeferred<List<CdnProbeRecord>>>()

    override suspend fun resolve(request: PlaybackRequest): AppResult<ResolvedPlayback> {
        if (request.bvid.isBlank()) {
            return AppResult.Failure(
                AppError.Media(code = 0, kind = MediaErrorKind.UnsupportedFormat),
            )
        }
        val offline = offlineLookup(request.bvid, request.cid, request.qn)
        if (offline != null) {
            return AppResult.Success(
                ResolvedPlayback(
                    media = PlayableMedia.Offline(
                        downloadId = offline.downloadId,
                        uri = offline.uri,
                        mimeType = offline.mimeType,
                    ),
                    durationMs = offline.durationMs,
                ),
            )
        }
        return withContext(dispatcherProvider.io) {
            runCatchingApp {
                val prefs = settingsRepository.currentOrDefault()
                val isLoggedIn = currentLoginState()
                val capabilities = capabilitiesProvider()
                val qn = PlaybackQualityPolicy.requestedQn(
                    requestQn = request.qn,
                    defaultQuality = prefs.playback.defaultQuality,
                    isLoggedIn = isLoggedIn,
                    capabilities = capabilities,
                )
                val playUrl = when (val fetched = fetchPlayUrl(request.bvid, request.cid, qn)) {
                    is AppResult.Success -> applyCdnPolicy(fetched.value, prefs)
                    is AppResult.Failure -> throw app.bilume.core.common.AppException(fetched.error)
                }
                val build = PlaybackMediaFactory.build(
                    playUrl = playUrl,
                    codecPreference = prefs.playback.codecPreference,
                    capabilities = capabilities,
                    manifestDirectory = manifestDirectory,
                )
                val ready = when (build) {
                    is PlaybackMediaBuild.Ready -> build
                    is PlaybackMediaBuild.Failed -> throw app.bilume.core.common.AppException(build.error)
                }
                val cachedInfo = cachedPlayerInfo(CachePlayerKey(request.bvid, request.cid))
                val chapters = chaptersOf(cachedInfo)
                val subtitles = subtitlesOf(cachedInfo)
                val durationMs = ready.durationMs.takeIf { it > 0L }
                    ?: playUrl.timelengthMs.takeIf { it > 0L }
                    ?: playUrl.dash?.durationMs
                    ?: 0L
                val marks = immediateTimelineMarks(
                    bvid = request.bvid,
                    cid = request.cid,
                    durationMs = durationMs,
                    chapters = chapters,
                    refresh = true,
                )
                ResolvedPlayback(
                    media = ready.media,
                    durationMs = durationMs,
                    subtitles = subtitles,
                    timelineMarks = marks,
                )
            }
        }
    }

    /**
     * 后台补齐 playerV2 派生的字幕轨与时间轴标记。
     *
     * 与 playurl/清单解析分离：独立超时，超时或失败只返回空补充，不阻塞首帧、不影响播放。
     */
    override fun supplements(request: PlaybackRequest): Flow<PlaybackSupplement>? {
        if (request.bvid.isBlank()) return null
        return flow {
            val info = withTimeoutOrNull(playerInfoTimeoutMs) {
                fetchPlayerInfoBestEffort(request.bvid, request.cid)
            } ?: return@flow
            val marks = immediateTimelineMarks(
                bvid = request.bvid,
                cid = request.cid,
                durationMs = cachedDurationMs(request.bvid, request.cid),
                chapters = chaptersOf(info),
                refresh = false,
            )
            emit(
                PlaybackSupplement(
                    subtitles = subtitlesOf(info),
                    timelineMarks = marks,
                ),
            )
        }.flowOn(dispatcherProvider.io)
    }

    /**
     * 返回当前/最近一次解析的 CDN 候选输入（按 API 顺序、https 去重、保留完整签名 URL）。
     */
    suspend fun cdnCandidates(request: PlaybackRequest): AppResult<List<app.bilume.core.player.CdnCandidate>> =
        when (val fetched = resolvePlayUrl(request)) {
            is AppResult.Success -> AppResult.Success(CdnCandidates.fromPlayUrl(fetched.value))
            is AppResult.Failure -> AppResult.Failure(fetched.error)
        }

    /** 清除签名 URL 内存缓存（退出登录或切换账号时调用）。 */
    fun clearSignedUrlCache() {
        synchronized(playUrlCache) { playUrlCache.clear() }
        synchronized(playerInfoCache) { playerInfoCache.clear() }
    }

    /** 最近一次解析使用的 CDN 候选（若未缓存返回空）。 */
    fun cachedCdnCandidates(bvid: String, cid: Long): List<app.bilume.core.player.CdnCandidate> {
        val now = clockMs()
        val entry = synchronized(playUrlCache) {
            playUrlCache.entries.firstOrNull { it.key.bvid == bvid && it.key.cid == cid }?.value
        } ?: return emptyList()
        if (now - entry.fetchedAtMs >= playUrlCacheTtlMs) return emptyList()
        return CdnCandidates.fromPlayUrl(entry.playUrl)
    }

    private suspend fun resolvePlayUrl(request: PlaybackRequest): AppResult<PlayUrl> {
        if (request.bvid.isBlank()) {
            return AppResult.Failure(AppError.Media(code = 0, kind = MediaErrorKind.UnsupportedFormat))
        }
        val prefs = settingsRepository.currentOrDefault()
        val qn = PlaybackQualityPolicy.requestedQn(
            requestQn = request.qn,
            defaultQuality = prefs.playback.defaultQuality,
            isLoggedIn = currentLoginState(),
            capabilities = capabilitiesProvider(),
        )
        return fetchPlayUrl(request.bvid, request.cid, qn).let { fetched ->
            when (fetched) {
                is AppResult.Success -> AppResult.Success(applyCdnPolicy(fetched.value, prefs))
                is AppResult.Failure -> fetched
            }
        }
    }

    /** 供离线下载解析目标清晰度 playurl，同样服从 CDN 优选开关。 */
    suspend fun downloadPlayUrl(bvid: String, cid: Long, qn: Int): AppResult<PlayUrl> =
        resolvePlayUrl(PlaybackRequest(bvid = bvid, cid = cid, qn = qn))

    private suspend fun applyCdnPolicy(playUrl: PlayUrl, prefs: AppPreferences): PlayUrl =
        withContext(dispatcherProvider.io) {
            val context = CdnSelectionContext(
                enabled = prefs.privacy.cdnOptimizationEnabled,
                network = networkClassProvider(),
                nowMs = clockMs(),
            )
            if (!context.enabled) return@withContext playUrl
            val candidates = CdnCandidates.fromPlayUrl(playUrl)
            if (candidates.isEmpty()) return@withContext playUrl
            val cached = cdnProbeCache?.snapshot(context.nowMs).orEmpty()
            val pendingProbes = startCdnProbe(candidates, cached, context)
            val probeProvider: (suspend () -> List<CdnProbeRecord>)? = pendingProbes?.let { pending ->
                {
                    try {
                        pending.awaitAll().flatten()
                    } catch (cancellation: CancellationException) {
                        currentCoroutineContext().ensureActive()
                        emptyList()
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }
            val ordered = awaitCdnSelection(
                candidates = candidates,
                cached = cached,
                context = context,
                probeProvider = probeProvider,
                clockMs = clockMs,
                selector = cdnSelector,
            )
            reorderPlayUrl(playUrl, ordered)
        }

    /**
     * 启动缺少缓存的线路探测，并返回当前调用需要等待的探测句柄。
     *
     * 探测在 [probeScope] 中独立运行，等待超时不会取消探测；完成后仍写入 [cdnProbeCache]。
     */
    private fun startCdnProbe(
        candidates: List<CdnCandidate>,
        cached: List<CdnProbeRecord>,
        context: CdnSelectionContext,
    ): List<Deferred<List<CdnProbeRecord>>>? {
        val runner = cdnProbeRunner ?: return null
        val scope = probeScope ?: return null
        val cache = cdnProbeCache ?: return null
        if (!CdnProbePolicy.shouldProbe(context)) return null
        val plan = CdnProbePolicy.planProbes(candidates, cached, context)
        if (plan.isEmpty()) return null
        val awaiting = ArrayList<Deferred<List<CdnProbeRecord>>>()
        val newCandidates = ArrayList<CdnCandidate>()
        val created = HashMap<ProbeKey, CompletableDeferred<List<CdnProbeRecord>>>()
        synchronized(inFlightProbes) {
            for (candidate in plan) {
                val key = ProbeKey(candidate.host, context.network)
                val existing = inFlightProbes[key]
                if (existing != null && !existing.isCompleted && !existing.isCancelled) {
                    if (awaiting.none { it === existing }) awaiting += existing
                } else {
                    val deferred = CompletableDeferred<List<CdnProbeRecord>>()
                    inFlightProbes[key] = deferred
                    newCandidates += candidate
                    created[key] = deferred
                    awaiting += deferred
                }
            }
        }
        if (newCandidates.isNotEmpty()) {
            val job = scope.launch {
                try {
                    val records = try {
                        runner(newCandidates, context)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val matching = records.filter { it.network == context.network }
                    matching.forEach(cache::put)
                    created.values.forEach { it.complete(matching) }
                } catch (cancellation: CancellationException) {
                    created.values.forEach { it.cancel(cancellation) }
                    throw cancellation
                } catch (throwable: Throwable) {
                    created.values.forEach { it.completeExceptionally(throwable) }
                    throw throwable
                } finally {
                    synchronized(inFlightProbes) {
                        created.forEach { (key, deferred) ->
                            if (inFlightProbes[key] === deferred) inFlightProbes.remove(key)
                        }
                    }
                }
            }
            job.invokeOnCompletion { cause ->
                if (created.values.all { it.isCompleted }) return@invokeOnCompletion
                val cancellation = cause ?: CancellationException("CDN 探测未启动")
                created.forEach { (key, deferred) ->
                    deferred.completeExceptionally(cancellation)
                    synchronized(inFlightProbes) {
                        if (inFlightProbes[key] === deferred) inFlightProbes.remove(key)
                    }
                }
            }
        }
        return awaiting
    }

    private fun reorderPlayUrl(playUrl: PlayUrl, ordered: List<CdnCandidate>): PlayUrl {
        val hostRank = HashMap<String, Int>()
        ordered.forEachIndexed { index, candidate ->
            hostRank.putIfAbsent(candidate.host, index)
        }
        fun sortUrls(urls: List<String>): List<String> = urls.withIndex()
            .sortedWith(
                compareBy(
                    { (_, url) -> hostRank[hostOf(url)] ?: Int.MAX_VALUE },
                    { (index, _) -> index },
                ),
            )
            .map { it.value }

        val dash = playUrl.dash?.let { info ->
            info.copy(
                video = info.video.map { track ->
                    val urls = sortUrls(listOf(track.baseUrl) + track.backupUrls)
                    track.copy(baseUrl = urls.firstOrNull().orEmpty(), backupUrls = urls.drop(1))
                },
                audio = info.audio.map { track ->
                    val urls = sortUrls(listOf(track.baseUrl) + track.backupUrls)
                    track.copy(baseUrl = urls.firstOrNull().orEmpty(), backupUrls = urls.drop(1))
                },
            )
        }
        val durl = playUrl.durl.map { item ->
            val urls = sortUrls(listOf(item.url) + item.backupUrls)
            item.copy(url = urls.firstOrNull().orEmpty(), backupUrls = urls.drop(1))
        }
        return playUrl.copy(dash = dash, durl = durl)
    }

    private fun hostOf(url: String): String? = try {
        URI(url).host?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    private suspend fun fetchPlayUrl(bvid: String, cid: Long, qn: Int): AppResult<PlayUrl> {
        val key = CacheKey(bvid, cid, qn)
        cachedPlayUrl(key)?.let { return AppResult.Success(it) }
        return playUrlFlight.run(key) {
            cachedPlayUrl(key)?.let { AppResult.Success(it) } ?: fetchPlayUrlFromApi(bvid, cid, qn)
        }
    }

    private fun cachedPlayUrl(key: CacheKey): PlayUrl? {
        val now = clockMs()
        return synchronized(playUrlCache) {
            val entry = playUrlCache[key]
            if (entry != null && now - entry.fetchedAtMs < playUrlCacheTtlMs && entry.fetchedAtMs <= now) {
                entry.playUrl
            } else {
                if (entry != null) playUrlCache.remove(key)
                null
            }
        }
    }

    private suspend fun fetchPlayUrlFromApi(bvid: String, cid: Long, qn: Int): AppResult<PlayUrl> {
        val key = CacheKey(bvid, cid, qn)
        val first = api.playUrl(bvid, cid, qn)
        if (first is AppResult.Success) {
            synchronized(playUrlCache) {
                playUrlCache[key] = CachedPlayUrl(first.value, clockMs())
            }
            return first
        }
        val error = normalizePlayUrlError((first as AppResult.Failure).error)
        if (error.isLoginRequiredMedia() && qn > PlaybackQualityPolicy.DEFAULT_QN) {
            val fallbackQn = PlaybackQualityPolicy.DEFAULT_QN
            val fallbackKey = CacheKey(bvid, cid, fallbackQn)
            val fallback = api.playUrl(bvid, cid, fallbackQn)
            if (fallback is AppResult.Success) {
                synchronized(playUrlCache) {
                    playUrlCache[fallbackKey] = CachedPlayUrl(fallback.value, clockMs())
                }
                return fallback
            }
            return AppResult.Failure(normalizePlayUrlError((fallback as AppResult.Failure).error))
        }
        return AppResult.Failure(error)
    }

    private fun subtitlesOf(info: PlayerV2Info?): List<SubtitleTrack> =
        info?.subtitles.orEmpty().mapNotNull { track ->
            val url = SubtitleParser.normalizeUrl(track.subtitleUrl)
            if (url.isBlank()) return@mapNotNull null
            SubtitleTrack(
                id = track.id,
                lan = track.lan,
                lanDoc = track.lanDoc,
                url = url,
            )
        }

    private fun chaptersOf(info: PlayerV2Info?): List<TimelineChapter> =
        info?.viewPoints.orEmpty().mapNotNull { point ->
            val fromMs = point.fromSec * 1000L
            val toMs = point.toSec * 1000L
            if (toMs <= fromMs || toMs <= 0L) return@mapNotNull null
            TimelineChapter(fromMs = fromMs, toMs = toMs, content = point.content)
        }

    private suspend fun immediateTimelineMarks(
        bvid: String,
        cid: Long,
        durationMs: Long,
        chapters: List<TimelineChapter>,
        refresh: Boolean,
    ): List<app.bilume.core.player.TimelineMark> {
        val repository = timelineMarkRepository ?: return emptyList()
        val timelineRequest = TimelineMarkRequest(
            bvid = bvid,
            durationMs = durationMs,
            viewPoints = chapters,
            danmakuProgressMs = danmakuRepository?.loadedProgressMs(cid).orEmpty(),
        )
        return try {
            val immediate = repository.immediateMarks(timelineRequest)
            if (refresh) repository.refreshInBackground(timelineRequest)
            immediate
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun cachedDurationMs(bvid: String, cid: Long): Long {
        val entry = synchronized(playUrlCache) {
            playUrlCache.entries.firstOrNull { it.key.bvid == bvid && it.key.cid == cid }?.value
        } ?: return 0L
        return entry.playUrl.timelengthMs.takeIf { it > 0L }
            ?: entry.playUrl.dash?.durationMs
            ?: 0L
    }

    private suspend fun fetchPlayerInfoBestEffort(bvid: String, cid: Long): PlayerV2Info? {
        val key = CachePlayerKey(bvid, cid)
        cachedPlayerInfo(key)?.let { return it }
        return playerInfoFlight.run(key) {
            val cached = cachedPlayerInfo(key)
            if (cached != null) {
                Box(cached)
            } else {
                val info = fetchPlayerInfoFromApi(bvid, cid)
                if (info != null) {
                    synchronized(playerInfoCache) {
                        playerInfoCache[key] = CachedPlayerInfo(info, clockMs())
                    }
                }
                Box(info)
            }
        }.value
    }

    private fun cachedPlayerInfo(key: CachePlayerKey): PlayerV2Info? {
        val now = clockMs()
        return synchronized(playerInfoCache) {
            val entry = playerInfoCache[key]
            if (entry != null && now - entry.fetchedAtMs < playUrlCacheTtlMs && entry.fetchedAtMs <= now) {
                entry.info
            } else {
                if (entry != null) playerInfoCache.remove(key)
                null
            }
        }
    }

    private suspend fun fetchPlayerInfoFromApi(bvid: String, cid: Long): PlayerV2Info? {
        return try {
            when (val result = api.playerV2(bvid, cid)) {
                is AppResult.Success -> result.value
                is AppResult.Failure -> null
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
    }

    private fun currentLoginState(): Boolean? {
        val store = cookieStore ?: return null
        val now = clockMs()
        return store.readAll().any { cookie ->
            cookie.name == "SESSDATA" &&
                cookie.value.isNotBlank() &&
                !cookie.isExpired(now)
        }
    }

    private fun normalizePlayUrlError(error: AppError): AppError {
        if (error is AppError.Api && error.code in LOGIN_REQUIRED_CODES) {
            return AppError.Media(code = error.code, kind = MediaErrorKind.LoginRequired)
        }
        return error
    }

    private fun AppError.isLoginRequiredMedia(): Boolean =
        this is AppError.Media && kind == MediaErrorKind.LoginRequired

    companion object {
        /** playurl 签名 URL 内存缓存 TTL：2 分钟（docs/player-engine.md §4）。 */
        const val SIGNED_URL_CACHE_TTL_MS: Long = 2 * 60_000L

        const val PLAY_URL_CACHE_CAPACITY: Int = 16

        /** playerV2 独立超时：超时后只放弃字幕/时间轴补充，不阻塞首帧。 */
        const val PLAYER_V2_TIMEOUT_MS: Long = 5_000L

        private val LOGIN_REQUIRED_CODES = setOf(-101, -111)
    }
}

private data class Box<T>(val value: T)

/**
 * 同 key 并发调用共享一次执行：首个调用执行 [block]，其余调用等待同一结果。
 * leader 被取消时等待者会重新竞争执行，避免把取消扩散给无关调用方。
 */
private class SingleFlight<K, V> {
    private val lock = Any()
    private val inFlight = HashMap<K, CompletableDeferred<V>>()

    suspend fun run(key: K, block: suspend () -> V): V {
        while (true) {
            val deferred: CompletableDeferred<V>
            val isLeader: Boolean
            synchronized(lock) {
                val existing = inFlight[key]
                if (existing != null && !existing.isCancelled) {
                    deferred = existing
                    isLeader = false
                } else {
                    deferred = CompletableDeferred()
                    inFlight[key] = deferred
                    isLeader = true
                }
            }
            if (!isLeader) {
                try {
                    return deferred.await()
                } catch (cancellation: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            return try {
                val value = block()
                deferred.complete(value)
                value
            } catch (cancellation: CancellationException) {
                deferred.cancel()
                throw cancellation
            } catch (throwable: Throwable) {
                deferred.completeExceptionally(throwable)
                throw throwable
            } finally {
                synchronized(lock) {
                    if (inFlight[key] === deferred) inFlight.remove(key)
                }
            }
        }
    }
}
