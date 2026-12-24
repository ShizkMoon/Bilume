package app.bilume.core.data.anime

import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.runCatchingApp
import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.database.BilumeDatabase
import app.bilume.core.database.entity.AnimeFollowEntity
import app.bilume.core.database.entity.AnimeRuleEntity
import app.bilume.core.datastore.AnimeSourceConfigRules
import app.bilume.core.datastore.DandanplayConfig
import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.AnimeSubjectPage
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import app.bilume.core.model.SearchItem
import app.bilume.core.model.SearchResult
import app.bilume.core.model.VideoSummary
import app.bilume.core.network.anime.AnimeRuleFetcher
import app.bilume.core.network.anime.BangumiEndpoint
import app.bilume.core.network.anime.BiliAnimeEndpoint
import app.bilume.core.network.anime.DandanplayEndpoint
import app.bilume.core.network.anime.EmbyEndpoint
import app.bilume.core.network.anime.EmbyUrls
import app.bilume.core.network.anime.KazumiRuleParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.floor
import kotlin.math.ln

/**
 * 番剧外源补缺仓库。
 *
 * - Bangumi 搜索/日历/详情直连 [BangumiEndpoint]；
 * - 追番与 Kazumi 规则持久化在 Room（[BilumeDatabase] 缺失时追番只读为空、写操作返回失败）；
 * - 规则播放线路按标题相似度与集数匹配排序，结果最多 [MAX_PLAY_OPTIONS] 条并按 URL 去重；
 * - 弹幕匹配先搜「番剧名 剧集」再回退「番剧名」，按标题匹配度与播放量打分取前
 *   [MAX_DANMAKU_CANDIDATES] 条。
 */
class AnimeRepository(
    private val bangumiEndpoint: BangumiEndpoint,
    private val ruleEngine: AnimeRuleEngine,
    private val ruleFetcher: AnimeRuleFetcher,
    private val danmaku: AnimeDanmakuPort,
    private val database: BilumeDatabase?,
    private val dispatchers: DispatcherProvider,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val biliAnimeEndpoint: BiliAnimeEndpoint? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val embyEndpoint: EmbyEndpoint? = null,
    private val dandanplayEndpoint: DandanplayEndpoint? = null,
    private val danmakuScope: CoroutineScope? = null,
) {
    private val dandanplayCacheDelegate = lazy {
        DandanplayDanmakuCache(
            scope = danmakuScope ?: CoroutineScope(SupervisorJob() + dispatchers.io),
            dispatcherProvider = dispatchers,
            clockMs = clockMs,
        )
    }
    private val dandanplayDanmakuCache: DandanplayDanmakuCache by dandanplayCacheDelegate

    suspend fun searchSubjects(keyword: String, limit: Int = 20): AppResult<List<AnimeSubject>> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return AppResult.Success(emptyList())
        return bangumiEndpoint.searchSubjects(trimmed, limit)
    }

    suspend fun calendar(): AppResult<List<AnimeCalendarDay>> = bangumiEndpoint.calendar()

    suspend fun subjectDetail(subjectId: Long): AppResult<AnimeSubjectDetail> {
        if (subjectId <= 0L) {
            return AppResult.Failure(
                AppError.Unknown(IllegalArgumentException("无效的番剧条目 ID: $subjectId")),
            )
        }
        return bangumiEndpoint.subjectDetail(subjectId)
    }

    /** B 站热门番剧列表，[page] 从 1 开始；结果包含下一页标记。 */
    suspend fun biliPopular(page: Int = 1): AppResult<AnimeSubjectPage> {
        val endpoint = biliAnimeEndpoint ?: return missingBiliEndpoint()
        return endpoint.popular(page.coerceAtLeast(1))
    }

    /** B 站放送时间表，按日期分组。 */
    suspend fun biliTimeline(): AppResult<List<AnimeCalendarDay>> {
        val endpoint = biliAnimeEndpoint ?: return missingBiliEndpoint()
        return endpoint.timeline()
    }

    /** B 站番剧搜索；空白关键词直接返回空结果，不发起请求。 */
    suspend fun biliSearch(keyword: String, page: Int = 1): AppResult<List<AnimeSubject>> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return AppResult.Success(emptyList())
        val endpoint = biliAnimeEndpoint ?: return missingBiliEndpoint()
        return endpoint.search(trimmed, page.coerceAtLeast(1))
    }

    /** B 站番剧详情与正片剧集。 */
    suspend fun biliSubjectDetail(seasonId: Long): AppResult<AnimeSubjectDetail> {
        if (seasonId <= 0L) {
            return AppResult.Failure(
                AppError.Unknown(IllegalArgumentException("无效的番剧条目 ID: $seasonId")),
            )
        }
        val endpoint = biliAnimeEndpoint ?: return missingBiliEndpoint()
        return endpoint.detail(seasonId)
    }

    private fun missingBiliEndpoint(): AppResult.Failure = AppResult.Failure(
        AppError.Unknown(IllegalStateException("B站番剧接口未配置")),
    )

    fun observeFollowed(): Flow<List<FollowedAnime>> {
        val dao = database?.animeFollowDao() ?: return flowOf(emptyList())
        return dao.observeAll()
            .map { rows -> rows.mapNotNull(::toFollowedAnime) }
            .flowOn(dispatchers.io)
    }

    fun observeFollowedIds(): Flow<Set<Long>> = observeFollowed().map { items ->
        items.mapTo(LinkedHashSet(items.size)) { it.subject.id }
    }

    /** 已追则取消追番并返回 false；未追则写入快照并返回 true。 */
    suspend fun toggleFollow(subject: AnimeSubject): AppResult<Boolean> = runCatchingApp {
        val dao = requireDatabase().animeFollowDao()
        withContext(dispatchers.io) {
            if (dao.find(subject.id) != null) {
                dao.delete(subject.id)
                false
            } else {
                val now = nowSec()
                dao.upsert(
                    AnimeFollowEntity(
                        bgmId = subject.id,
                        payload = AnimeSubjectCodec.encode(subject),
                        followedAtSec = now,
                        lastEpisodeLabel = "",
                        updatedAtSec = now,
                    ),
                )
                true
            }
        }
    }

    /** 仅当该条目已追时更新最近观看剧集标签与更新时间；未追时静默成功。 */
    suspend fun recordWatched(subject: AnimeSubject, episodeLabel: String): AppResult<Unit> = runCatchingApp {
        val dao = database?.animeFollowDao() ?: return@runCatchingApp
        withContext(dispatchers.io) {
            dao.updateProgress(subject.id, episodeLabel, nowSec())
            Unit
        }
    }

    fun observeRules(): Flow<List<AnimeRule>> {
        val dao = database?.animeRuleDao() ?: return flowOf(emptyList())
        return dao.observeAll()
            .map { rows -> rows.map(::toAnimeRule) }
            .flowOn(dispatchers.io)
    }

    /**
     * 导入 Kazumi 规则：http(s) 地址先拉取原文，其余按 JSON 文本处理。
     * 规则 id 为 `SHA-256("name|baseUrl")` 前 16 位小写 hex；同 id 重复导入保留原 enabled。
     */
    suspend fun importRule(input: String): AppResult<AnimeRule> = runCatchingApp {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("规则内容为空")
        }
        val json = if (isHttpUrl(trimmed)) {
            when (val fetched = ruleFetcher.fetch(trimmed)) {
                is AppResult.Success -> fetched.value
                is AppResult.Failure -> throw AppException(fetched.error)
            }
        } else {
            trimmed
        }
        val summary = KazumiRuleParser.parse(json).getOrElse { throwable ->
            throw IllegalArgumentException(
                "规则格式无效：${throwable.message ?: "无法解析规则"}",
                throwable,
            )
        }
        val dao = requireDatabase().animeRuleDao()
        withContext(dispatchers.io) {
            val id = ruleId(summary.name, summary.baseUrl)
            val existing = dao.find(id)
            val rule = AnimeRule(
                id = id,
                name = summary.name,
                version = summary.version,
                author = summary.author,
                baseUrl = summary.baseUrl,
                enabled = existing?.enabled ?: true,
                updatedAtSec = nowSec(),
                rawJson = json,
            )
            dao.upsert(rule.toEntity())
            rule
        }
    }

    suspend fun setRuleEnabled(ruleId: String, enabled: Boolean): AppResult<Unit> = runCatchingApp {
        val dao = requireDatabase().animeRuleDao()
        withContext(dispatchers.io) {
            dao.updateEnabled(ruleId, enabled)
            Unit
        }
    }

    suspend fun deleteRule(ruleId: String): AppResult<Unit> = runCatchingApp {
        val dao = requireDatabase().animeRuleDao()
        withContext(dispatchers.io) {
            dao.delete(ruleId)
            Unit
        }
    }

    /**
     * 用单条规则查找指定剧集的可播放线路。
     *
     * 依次用 [titles] 搜索并取首个非空结果，按标题相似度取前 2 个站点条目抓取章节；
     * 集数为 1..999 的整数时优先匹配章节标题中的集数数字，否则按 [episodeTitle] 的标题相似度
     * 或字符串包含筛选。结果按匹配度降序、按 URL 去重，最多 [MAX_PLAY_OPTIONS] 条。
     */
    suspend fun findPlayOptions(
        rule: AnimeRule,
        titles: List<String>,
        episodeSort: Double,
        episodeTitle: String,
    ): AppResult<List<RulePlayOption>> {
        val queries = titles.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (queries.isEmpty()) return AppResult.Success(emptyList())

        var searchFailure: AppError? = null
        var searchSucceeded = false
        var matchedQuery: String? = null
        var searchResults: List<RuleSearchItem> = emptyList()
        for (query in queries) {
            when (val result = ruleEngine.search(rule.rawJson, query)) {
                is AppResult.Success -> {
                    searchSucceeded = true
                    if (result.value.isNotEmpty()) {
                        matchedQuery = query
                        searchResults = result.value
                        break
                    }
                }
                is AppResult.Failure -> searchFailure = result.error
            }
        }
        if (searchResults.isEmpty()) {
            val failure = searchFailure
            return if (!searchSucceeded && failure != null) {
                AppResult.Failure(failure)
            } else {
                AppResult.Success(emptyList())
            }
        }

        val query = matchedQuery ?: queries.first()
        val topItems = searchResults
            .map { item -> item to titleSimilarity(query, item.title) }
            .sortedByDescending { it.second }
            .take(MAX_SEARCH_ITEMS)
            .map { it.first }

        val chapterResults = coroutineScope {
            topItems.map { item ->
                item to async { ruleEngine.chapters(rule.rawJson, item.url) }
            }.map { (_, task) -> task.await() }
        }
        val flattened = ArrayList<ChapterCandidate>()
        var chapterFailure: AppError? = null
        var chapterSucceeded = false
        topItems.forEachIndexed { index, item ->
            when (val result = chapterResults[index]) {
                is AppResult.Success -> {
                    chapterSucceeded = true
                    flattenChapters(rule, item, result.value, episodeTitle, flattened)
                }
                is AppResult.Failure -> chapterFailure = result.error
            }
        }
        if (!chapterSucceeded) {
            val failure = chapterFailure
            if (failure != null) return AppResult.Failure(failure)
        }
        if (flattened.isEmpty()) return AppResult.Success(emptyList())

        val numericSort = episodeSort.takeIf {
            it >= 1.0 && it <= 999.0 && it == floor(it)
        }
        val ranked = if (numericSort != null) {
            val numericMatches = flattened.filter { candidate ->
                val number = candidate.episodeNumber
                number != null && number == numericSort
            }
            if (numericMatches.isNotEmpty()) {
                numericMatches.map { it to (NUMERIC_MATCH_BASE_SCORE + it.titleScore) }
            } else {
                rankByTitle(flattened, episodeTitle)
            }
        } else {
            rankByTitle(flattened, episodeTitle)
        }

        val seenUrls = HashSet<String>()
        val options = ArrayList<RulePlayOption>(MAX_PLAY_OPTIONS)
        for ((candidate, _) in ranked.sortedByDescending { it.second }) {
            if (options.size >= MAX_PLAY_OPTIONS) break
            if (seenUrls.add(candidate.option.pageUrl)) {
                options += candidate.option
            }
        }
        return AppResult.Success(options)
    }

    // region 外源配置（Emby / 弹弹play）

    fun observeEmbyConfig(): Flow<EmbySourceConfigSummary?> =
        settingsRepository?.embyConfig?.map { it?.toSummary() } ?: flowOf(null)

    fun observeDandanplayConfig(): Flow<DandanplaySourceConfigSummary?> =
        settingsRepository?.dandanplayConfig?.map { it?.toSummary() } ?: flowOf(null)

    /**
     * 校验并测试 Emby 连接后保存配置；连接或写入失败时不覆盖既有配置。
     */
    suspend fun saveEmbyConfig(baseUrl: String, apiKey: String): AppResult<EmbySourceConfigSummary> {
        AnimeSourceConfigRules.validateEmby(baseUrl, apiKey)?.let { return configFailure(it) }
        val settings = settingsRepository ?: return configFailure("设置存储不可用")
        val endpoint = embyEndpoint ?: return configFailure("Emby 接口未配置")
        val normalized = AnimeSourceConfigRules.normalizeBaseUrl(baseUrl)
            ?: return configFailure("Emby 服务器地址无效，仅支持 http 或 https 地址")
        val key = apiKey.trim()
        val connection = when (val result = endpoint.testConnection(normalized, key)) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> return result
        }
        if (connection.userId.isBlank()) return configFailure("Emby 服务器未找到可用用户")
        val config = EmbyConfig(
            baseUrl = normalized,
            apiKey = key,
            userId = connection.userId.trim(),
            userName = connection.userName.trim(),
            serverName = connection.serverName.trim(),
        )
        if (!settings.saveEmbyConfig(config)) return configFailure("Emby 配置保存失败")
        return AppResult.Success(config.toSummary())
    }

    suspend fun clearEmbyConfig(): AppResult<Unit> {
        val settings = settingsRepository ?: return configFailure("设置存储不可用")
        return if (settings.saveEmbyConfig(null)) {
            AppResult.Success(Unit)
        } else {
            configFailure("Emby 配置清除失败")
        }
    }

    suspend fun saveDandanplayConfig(
        appId: String,
        appSecret: String,
        enabled: Boolean = true,
    ): AppResult<DandanplaySourceConfigSummary> {
        AnimeSourceConfigRules.validateDandanplay(appId, appSecret)?.let { return configFailure(it) }
        val settings = settingsRepository ?: return configFailure("设置存储不可用")
        val config = DandanplayConfig(
            appId = appId.trim(),
            appSecret = appSecret.trim(),
            enabled = enabled,
        )
        if (!settings.saveDandanplayConfig(config)) return configFailure("弹弹play 配置保存失败")
        invalidateDandanplayCache()
        return AppResult.Success(config.toSummary())
    }

    suspend fun setDandanplayEnabled(enabled: Boolean): AppResult<DandanplaySourceConfigSummary> {
        val settings = settingsRepository ?: return configFailure("设置存储不可用")
        val current = settings.dandanplayConfig.first() ?: return configFailure("尚未配置弹弹play")
        if (!current.configured) return configFailure("弹弹play 凭证不完整")
        val updated = current.copy(enabled = enabled)
        if (!settings.saveDandanplayConfig(updated)) return configFailure("弹弹play 配置保存失败")
        invalidateDandanplayCache()
        return AppResult.Success(updated.toSummary())
    }

    suspend fun clearDandanplayConfig(): AppResult<Unit> {
        val settings = settingsRepository ?: return configFailure("设置存储不可用")
        if (!settings.saveDandanplayConfig(null)) return configFailure("弹弹play 配置清除失败")
        invalidateDandanplayCache()
        return AppResult.Success(Unit)
    }

    // endregion

    // region Emby 浏览与播放

    suspend fun embyPopular(
        page: Int = 1,
        pageSize: Int = DEFAULT_EMBY_PAGE_SIZE,
    ): AppResult<AnimeSubjectPage> {
        val config = embyConfigOrFailure() ?: return embyConfigFailure()
        val endpoint = embyEndpoint ?: return configFailure("Emby 接口未配置")
        val safePage = page.coerceAtLeast(1)
        val safePageSize = pageSize.coerceIn(1, MAX_EMBY_PAGE_SIZE)
        val startIndex = embyStartIndex(safePage, safePageSize)
        val result = endpoint.listSeries(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            userId = config.userId,
            startIndex = startIndex,
            limit = safePageSize,
        )
        return when (result) {
            is AppResult.Success -> AppResult.Success(
                EmbyAnimeMapper.toSubjectPage(result.value, safePage, config),
            )
            is AppResult.Failure -> result
        }
    }

    suspend fun embySearch(
        query: String,
        page: Int = 1,
        pageSize: Int = DEFAULT_EMBY_PAGE_SIZE,
    ): AppResult<List<AnimeSubject>> {
        val config = embyConfigOrFailure() ?: return embyConfigFailure()
        val keyword = query.trim()
        if (keyword.isEmpty()) return AppResult.Success(emptyList())
        val endpoint = embyEndpoint ?: return configFailure("Emby 接口未配置")
        val safePage = page.coerceAtLeast(1)
        val safePageSize = pageSize.coerceIn(1, MAX_EMBY_PAGE_SIZE)
        val startIndex = embyStartIndex(safePage, safePageSize)
        val result = endpoint.searchSeries(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            userId = config.userId,
            query = keyword,
            startIndex = startIndex,
            limit = safePageSize,
        )
        return when (result) {
            is AppResult.Success -> AppResult.Success(
                EmbyAnimeMapper.toSubjectPage(result.value, safePage, config).items,
            )
            is AppResult.Failure -> result
        }
    }

    suspend fun embyDetail(seriesId: String): AppResult<AnimeSubjectDetail> {
        val config = embyConfigOrFailure() ?: return embyConfigFailure()
        val endpoint = embyEndpoint ?: return configFailure("Emby 接口未配置")
        val id = seriesId.trim()
        if (id.isEmpty()) return configFailure("Emby 剧集 ID 不能为空")
        val series = when (val result = endpoint.seriesDetail(config.baseUrl, config.apiKey, config.userId, id)) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> return result
        }
        val episodes = when (val result = endpoint.episodes(config.baseUrl, config.apiKey, config.userId, id)) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> return result
        }
        return AppResult.Success(EmbyAnimeMapper.toDetail(series, episodes, config))
    }

    /**
     * 构建 Emby 播放请求：流地址不含 API Key，认证头随请求返回；按容器或扩展名判断 HLS。
     */
    suspend fun embyPlayRequest(
        episodeExternalId: String,
        container: String = "",
    ): AppResult<EmbyPlayRequest> {
        val config = embyConfigOrFailure() ?: return embyConfigFailure()
        val id = episodeExternalId.trim()
        if (id.isEmpty()) return configFailure("Emby 剧集 ID 不能为空")
        val mediaType = if (isEmbyHls(container, id)) EmbyPlayMediaType.Hls else EmbyPlayMediaType.Progressive
        return AppResult.Success(
            EmbyPlayRequest(
                url = EmbyUrls.streamUrl(config.baseUrl, id),
                headers = EmbyUrls.streamHeaders(config.apiKey),
                mediaType = mediaType,
            ),
        )
    }

    private suspend fun embyConfigOrFailure(): EmbyConfig? =
        settingsRepository?.embyConfig?.first()?.takeIf { it.configured }

    private fun embyConfigFailure(): AppResult.Failure =
        configFailure("尚未配置 Emby 源")

    private fun embyStartIndex(page: Int, pageSize: Int): Int =
        ((page - 1).toLong() * pageSize).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    // endregion

    /**
     * 为番剧与剧集标签匹配 B 站视频弹幕池。
     *
     * 先搜「番剧名 剧集」，为空再回退仅搜番剧名；仅保留标题匹配得分为正的候选，
     * 按得分降序取前 [MAX_DANMAKU_CANDIDATES] 条；视频缺少 cid 时通过 [AnimeDanmakuPort.videoCid] 查询。
     */
    suspend fun matchDanmaku(
        subjectTitle: String,
        episodeLabel: String,
    ): AppResult<List<DanmakuCandidate>> {
        val subject = subjectTitle.trim()
        if (subject.isEmpty()) return AppResult.Success(emptyList())
        val episode = episodeLabel.trim()
        matchDandanplay(subject, episode)?.let { return AppResult.Success(it) }
        val primaryQuery = if (episode.isEmpty()) subject else "$subject $episode"

        var videos = when (val result = danmaku.searchVideos(primaryQuery)) {
            is AppResult.Success -> result.value.videoItems()
            is AppResult.Failure -> return result
        }
        if (videos.isEmpty() && primaryQuery != subject) {
            videos = when (val result = danmaku.searchVideos(subject)) {
                is AppResult.Success -> result.value.videoItems()
                is AppResult.Failure -> return result
            }
        }
        if (videos.isEmpty()) return AppResult.Success(emptyList())

        val ranked = videos
            .mapIndexed { index, video ->
                ScoredVideo(
                    video = video,
                    score = scoreVideo(subject, episode, video),
                    index = index,
                )
            }
            .filter { it.score > 0.0 }
            .sortedWith(
                compareByDescending<ScoredVideo> { it.score }
                    .thenByDescending { it.video.stat.viewCount }
                    .thenBy { it.index },
            )
            .take(MAX_DANMAKU_CANDIDATES)

        val (cids, failure) = coroutineScope {
            val outcomes = Channel<Pair<Int, AppResult<Long>>>(Channel.UNLIMITED)
            val jobs = ranked.mapIndexed { index, entry ->
                launch {
                    val video = entry.video
                    val result = if (video.cid > 0L) {
                        AppResult.Success(video.cid)
                    } else {
                        danmaku.videoCid(video.bvid)
                    }
                    outcomes.send(index to result)
                }
            }
            val results = arrayOfNulls<AppResult<Long>>(ranked.size)
            var received = 0
            var hasFailure = false
            while (received < ranked.size) {
                val (index, result) = outcomes.receive()
                results[index] = result
                received++
                if (result is AppResult.Failure) {
                    hasFailure = true
                    while (true) {
                        val extra = outcomes.tryReceive().getOrNull() ?: break
                        results[extra.first] = extra.second
                    }
                    jobs.forEach { it.cancel() }
                    break
                }
            }
            if (hasFailure) {
                val firstError = results.indices.firstNotNullOfOrNull { index ->
                    (results[index] as? AppResult.Failure)?.error
                }
                emptyList<Long>() to firstError
            } else {
                results.map { (it as AppResult.Success).value } to null
            }
        }
        if (failure != null) return AppResult.Failure(failure)

        val candidates = ArrayList<DanmakuCandidate>(ranked.size)
        ranked.forEachIndexed { index, entry ->
            val cid = cids[index]
            if (cid <= 0L) return@forEachIndexed
            val video = entry.video
            candidates += DanmakuCandidate(
                cid = cid,
                bvid = video.bvid,
                title = video.title,
                author = video.up.name,
                viewCount = video.stat.viewCount,
                score = entry.score,
            )
        }
        return AppResult.Success(candidates)
    }

    suspend fun loadDanmakuSegment(cid: Long, segmentIndex: Int): AppResult<DanmakuSegment> =
        danmaku.loadSegment(cid, segmentIndex)

    /**
     * 按候选来源加载弹幕分段：B 站走既有 cid 通道，弹弹play 按 episodeId 拉取全部评论后切片。
     * 分段按 [DanmakuProtocolConfig.SEGMENT_DURATION_MS] 划分，弹幕保留绝对 progressMs。
     */
    suspend fun loadDanmakuSegment(
        candidate: DanmakuCandidate,
        segmentIndex: Int,
        durationMs: Long = 0L,
    ): AppResult<DanmakuSegment> {
        if (candidate.provider == DANMAKU_PROVIDER_DANDANPLAY) {
            return loadDandanplaySegment(candidate.episodeId, segmentIndex, durationMs)
        }
        if (candidate.provider.isBlank() || candidate.provider == DANMAKU_PROVIDER_BILI) {
            return loadDanmakuSegment(candidate.cid, segmentIndex)
        }
        return AppResult.Failure(
            AppError.Unknown(IllegalArgumentException("不支持的弹幕来源: ${candidate.provider}")),
        )
    }

    private suspend fun matchDandanplay(
        subjectTitle: String,
        episodeLabel: String,
    ): List<DanmakuCandidate>? {
        val endpoint = dandanplayEndpoint ?: return null
        val settings = settingsRepository ?: return null
        val config = settings.dandanplayConfig.first() ?: return null
        if (!config.enabled || !config.configured) return null
        val episodes = when (
            val result = endpoint.search(
                anime = subjectTitle,
                episode = episodeLabel,
                appId = config.appId.trim(),
                appSecret = config.appSecret.trim(),
            )
        ) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> return null
        }
        if (episodes.isEmpty()) return null
        val seenIds = HashSet<Long>()
        val candidates = ArrayList<DanmakuCandidate>(minOf(episodes.size, MAX_DANMAKU_CANDIDATES))
        for (episode in episodes) {
            if (episode.episodeId <= 0L || !seenIds.add(episode.episodeId)) continue
            candidates += DanmakuCandidate(
                cid = 0L,
                bvid = "",
                title = episode.episodeTitle,
                author = "弹弹play",
                score = 1.0,
                provider = DANMAKU_PROVIDER_DANDANPLAY,
                episodeId = episode.episodeId,
            )
            if (candidates.size >= MAX_DANMAKU_CANDIDATES) break
        }
        return candidates.takeIf { it.isNotEmpty() }
    }

    private suspend fun loadDandanplaySegment(
        episodeId: Long,
        segmentIndex: Int,
        durationMs: Long,
    ): AppResult<DanmakuSegment> {
        if (segmentIndex < 0) {
            return AppResult.Failure(
                AppError.Parse("danmaku.segmentIndex", "弹幕分段序号不能为负数"),
            )
        }
        if (episodeId <= 0L) return configFailure("弹弹play 剧集 ID 无效")
        val settings = settingsRepository ?: return configFailure("设置存储不可用")
        val config = settings.dandanplayConfig.first() ?: return configFailure("尚未配置弹弹play 弹幕源")
        if (!config.enabled) return configFailure("弹弹play 弹幕源未启用")
        if (!config.configured) return configFailure("弹弹play 凭证不完整")
        val endpoint = dandanplayEndpoint ?: return configFailure("弹弹play 接口未配置")
        val startMs = segmentIndex.toLong() * DanmakuProtocolConfig.SEGMENT_DURATION_MS
        if (durationMs > 0L && startMs >= durationMs) {
            return AppResult.Success(
                DanmakuSegment(
                    cid = 0L,
                    segmentIndex = segmentIndex,
                    items = emptyList(),
                    fetchedAtMs = clockMs(),
                ),
            )
        }
        val loaded = dandanplayDanmakuCache.load(episodeId) {
            when (
                val commentsResult = endpoint.comments(
                    episodeId = episodeId,
                    appId = config.appId.trim(),
                    appSecret = config.appSecret.trim(),
                )
            ) {
                is AppResult.Success -> AppResult.Success(
                    mapDandanplayComments(episodeId, commentsResult.value),
                )
                is AppResult.Failure -> commentsResult
            }
        }
        return when (loaded) {
            is AppResult.Failure -> loaded
            is AppResult.Success -> AppResult.Success(
                DanmakuSegment(
                    cid = 0L,
                    segmentIndex = segmentIndex,
                    items = sliceDanmakuSegment(loaded.value, segmentIndex, durationMs),
                    fetchedAtMs = clockMs(),
                ),
            )
        }
    }

    private fun invalidateDandanplayCache() {
        if (dandanplayCacheDelegate.isInitialized()) {
            dandanplayDanmakuCache.invalidate()
        }
    }

    private fun EmbyConfig.toSummary(): EmbySourceConfigSummary = EmbySourceConfigSummary(
        baseUrl = baseUrl,
        userId = userId,
        userName = userName,
        serverName = serverName,
    )

    private fun DandanplayConfig.toSummary(): DandanplaySourceConfigSummary =
        DandanplaySourceConfigSummary(appId = appId, enabled = enabled)

    private fun configFailure(message: String): AppResult.Failure =
        AppResult.Failure(AppError.Unknown(IllegalArgumentException(message)))

    private fun requireDatabase(): BilumeDatabase =
        database ?: throw IllegalStateException("本地数据库不可用")

    private fun nowSec(): Long = clockMs() / 1000L

    private fun toFollowedAnime(entity: AnimeFollowEntity): FollowedAnime? {
        val subject = AnimeSubjectCodec.decode(entity.payload) ?: return null
        return FollowedAnime(
            subject = subject,
            followedAtSec = entity.followedAtSec,
            lastEpisodeLabel = entity.lastEpisodeLabel,
            updatedAtSec = entity.updatedAtSec,
        )
    }

    private fun toAnimeRule(entity: AnimeRuleEntity): AnimeRule = AnimeRule(
        id = entity.id,
        name = entity.name,
        version = entity.version,
        author = entity.author,
        baseUrl = entity.baseUrl,
        enabled = entity.enabled,
        updatedAtSec = entity.updatedAtSec,
        rawJson = entity.rawJson,
    )

    private fun AnimeRule.toEntity(): AnimeRuleEntity = AnimeRuleEntity(
        id = id,
        name = name,
        version = version,
        author = author,
        baseUrl = baseUrl,
        enabled = enabled,
        rawJson = rawJson,
        updatedAtSec = updatedAtSec,
    )

    private fun flattenChapters(
        rule: AnimeRule,
        item: RuleSearchItem,
        roads: List<RuleChapterRoad>,
        episodeTitle: String,
        out: MutableList<ChapterCandidate>,
    ) {
        for (road in roads) {
            for (chapter in road.chapters) {
                out += ChapterCandidate(
                    option = RulePlayOption(
                        ruleId = rule.id,
                        ruleName = rule.name,
                        matchedTitle = item.title,
                        roadName = road.name,
                        chapterTitle = chapter.title,
                        pageUrl = chapter.url,
                    ),
                    episodeNumber = extractEpisodeNumber(chapter.title),
                    titleScore = titleSimilarity(episodeTitle, chapter.title),
                )
            }
        }
    }

    private fun rankByTitle(
        candidates: List<ChapterCandidate>,
        episodeTitle: String,
    ): List<Pair<ChapterCandidate, Double>> {
        if (normalizeTitle(episodeTitle).isEmpty()) {
            return candidates.map { it to it.titleScore }
        }
        return candidates
            .map { it to titleSimilarity(episodeTitle, it.option.chapterTitle) }
            .filter { it.second > 0.0 }
    }

    private fun scoreVideo(subjectTitle: String, episodeLabel: String, video: VideoSummary): Double {
        val title = normalizeTitle(video.title)
        if (title.isEmpty()) return 0.0
        var score = 0.0
        val subject = normalizeTitle(subjectTitle)
        if (subject.isNotEmpty() && title.contains(subject)) {
            score += SUBJECT_MATCH_SCORE
        }
        val episodeNorm = normalizeTitle(episodeLabel)
        if (episodeNorm.isNotEmpty() && title.contains(episodeNorm)) {
            score += EPISODE_LABEL_MATCH_SCORE
        }
        val targetEpisode = extractEpisodeNumber(episodeLabel)
        if (targetEpisode != null) {
            val videoEpisode = extractEpisodeNumber(video.title)
            if (videoEpisode != null && videoEpisode == targetEpisode) {
                score += EPISODE_NUMBER_MATCH_SCORE
            }
        }
        if (score <= 0.0) return 0.0
        val views = video.stat.viewCount.coerceAtLeast(0L)
        return score + minOf(MAX_VIEW_BONUS, ln(1.0 + views) / VIEW_BONUS_DIVISOR)
    }

    private data class ChapterCandidate(
        val option: RulePlayOption,
        val episodeNumber: Double?,
        val titleScore: Double,
    )

    private data class ScoredVideo(
        val video: VideoSummary,
        val score: Double,
        val index: Int,
    )

    companion object {
        const val MAX_PLAY_OPTIONS: Int = 8
        const val MAX_DANMAKU_CANDIDATES: Int = 5
        const val DEFAULT_EMBY_PAGE_SIZE: Int = 20
        const val MAX_EMBY_PAGE_SIZE: Int = 100
        private const val MAX_SEARCH_ITEMS: Int = 2
        private const val NUMERIC_MATCH_BASE_SCORE: Double = 100.0

        private const val SUBJECT_MATCH_SCORE: Double = 40.0
        private const val EPISODE_LABEL_MATCH_SCORE: Double = 25.0
        private const val EPISODE_NUMBER_MATCH_SCORE: Double = 20.0
        private const val MAX_VIEW_BONUS: Double = 3.0
        private const val VIEW_BONUS_DIVISOR: Double = 5.0

        private const val HEX_CHARS = "0123456789abcdef"

        private val EPISODE_PATTERNS = listOf(
            Regex("""第\s*(\d+(?:\.\d+)?)\s*[集话話回]"""),
            Regex("""(?i)(?<![A-Za-z])(?:EP|E)\s*\.?\s*(\d+(?:\.\d+)?)"""),
            Regex("""【\s*(\d+(?:\.\d+)?)\s*】"""),
            Regex("""(?<![\d.])(\d+(?:\.\d+)?)(?![\d.])"""),
        )

        private fun isHttpUrl(text: String): Boolean =
            text.startsWith("http://", ignoreCase = true) ||
                text.startsWith("https://", ignoreCase = true)

        internal fun ruleId(name: String, baseUrl: String): String =
            sha256Hex("$name|$baseUrl").take(16)

        internal fun extractEpisodeNumber(title: String): Double? {
            for (pattern in EPISODE_PATTERNS) {
                val match = pattern.find(title) ?: continue
                match.groupValues.getOrNull(1)?.toDoubleOrNull()?.let { return it }
            }
            return null
        }

        internal fun normalizeTitle(text: String): String {
            val lowered = text.lowercase(Locale.ROOT)
            val out = StringBuilder(lowered.length)
            for (ch in lowered) {
                if (ch.isLetterOrDigit()) out.append(ch)
            }
            return out.toString()
        }

        internal fun titleSimilarity(query: String, candidate: String): Double {
            val a = normalizeTitle(query)
            val b = normalizeTitle(candidate)
            if (a.isEmpty() || b.isEmpty()) return 0.0
            if (a == b) return 1.0
            if (b.contains(a)) return 0.8 + 0.2 * (a.length.toDouble() / b.length)
            if (a.contains(b)) return 0.65 + 0.2 * (b.length.toDouble() / a.length)
            return diceCoefficient(a, b)
        }

        private fun diceCoefficient(a: String, b: String): Double {
            if (a.length < 2 || b.length < 2) return 0.0
            val remaining = HashMap<String, Int>()
            for (index in 0 until a.length - 1) {
                val gram = a.substring(index, index + 2)
                remaining[gram] = (remaining[gram] ?: 0) + 1
            }
            var overlap = 0
            for (index in 0 until b.length - 1) {
                val gram = b.substring(index, index + 2)
                val count = remaining[gram] ?: 0
                if (count > 0) {
                    overlap += 1
                    remaining[gram] = count - 1
                }
            }
            return 2.0 * overlap / ((a.length - 1) + (b.length - 1))
        }

        private fun sha256Hex(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(text.toByteArray(Charsets.UTF_8))
            return buildString(digest.size * 2) {
                for (byte in digest) {
                    append(HEX_CHARS[(byte.toInt() ushr 4) and 0x0F])
                    append(HEX_CHARS[byte.toInt() and 0x0F])
                }
            }
        }

        private fun SearchResult.videoItems(): List<VideoSummary> =
            items.mapNotNull { (it as? SearchItem.Video)?.video }
    }
}
