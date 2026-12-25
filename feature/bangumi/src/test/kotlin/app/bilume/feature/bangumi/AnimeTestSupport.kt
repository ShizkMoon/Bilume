package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.data.anime.AnimeDanmakuPort
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.AnimeRule
import app.bilume.core.data.anime.AnimeRuleEngine
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.DandanplayConfig
import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.AnimeSubjectPage
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import app.bilume.core.model.SearchResult
import app.bilume.core.network.anime.AnimeRuleFetcher
import app.bilume.core.network.anime.BangumiEndpoint
import app.bilume.core.network.anime.BiliAnimeEndpoint
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow

internal class FakeBangumiEndpoint : BangumiEndpoint {
    var searchHandler: suspend (String, Int) -> AppResult<List<AnimeSubject>> =
        { _, _ -> AppResult.Success(emptyList()) }
    var calendarHandler: suspend () -> AppResult<List<AnimeCalendarDay>> =
        { AppResult.Success(emptyList()) }
    var detailHandler: suspend (Long) -> AppResult<AnimeSubjectDetail> =
        { AppResult.Failure(AppError.Unknown(null)) }

    val searchCalls = mutableListOf<Pair<String, Int>>()
    var calendarCalls: Int = 0
    var detailCalls: Int = 0
    var lastDetailId: Long? = null

    override suspend fun searchSubjects(keyword: String, limit: Int): AppResult<List<AnimeSubject>> {
        searchCalls += keyword to limit
        return searchHandler(keyword, limit)
    }

    override suspend fun calendar(): AppResult<List<AnimeCalendarDay>> {
        calendarCalls++
        return calendarHandler()
    }

    override suspend fun subjectDetail(subjectId: Long): AppResult<AnimeSubjectDetail> {
        detailCalls++
        lastDetailId = subjectId
        return detailHandler(subjectId)
    }
}

internal class FakeBiliAnimeEndpoint : BiliAnimeEndpoint {
    var popularHandler: suspend (Int) -> AppResult<AnimeSubjectPage> =
        { AppResult.Success(AnimeSubjectPage(emptyList())) }
    var timelineHandler: suspend () -> AppResult<List<AnimeCalendarDay>> =
        { AppResult.Success(emptyList()) }
    var searchHandler: suspend (String, Int) -> AppResult<List<AnimeSubject>> =
        { _, _ -> AppResult.Success(emptyList()) }
    var detailHandler: suspend (Long) -> AppResult<AnimeSubjectDetail> =
        { AppResult.Failure(AppError.Unknown(null)) }

    val popularCalls = mutableListOf<Int>()
    var timelineCalls: Int = 0
    val searchCalls = mutableListOf<Pair<String, Int>>()
    val detailCalls = mutableListOf<Long>()

    override suspend fun popular(page: Int): AppResult<AnimeSubjectPage> {
        popularCalls += page
        return popularHandler(page)
    }

    override suspend fun timeline(): AppResult<List<AnimeCalendarDay>> {
        timelineCalls++
        return timelineHandler()
    }

    override suspend fun search(keyword: String, page: Int): AppResult<List<AnimeSubject>> {
        searchCalls += keyword to page
        return searchHandler(keyword, page)
    }

    override suspend fun detail(seasonId: Long): AppResult<AnimeSubjectDetail> {
        detailCalls += seasonId
        return detailHandler(seasonId)
    }
}

internal class FakeAnimeRuleEngine : AnimeRuleEngine {
    var searchHandler: suspend (String, String) -> AppResult<List<RuleSearchItem>> =
        { _, _ -> AppResult.Success(emptyList()) }
    var chaptersHandler: suspend (String, String) -> AppResult<List<RuleChapterRoad>> =
        { _, _ -> AppResult.Success(emptyList()) }

    val searchCalls = mutableListOf<Pair<String, String>>()
    val chapterCalls = mutableListOf<Pair<String, String>>()

    override suspend fun search(ruleJson: String, keyword: String): AppResult<List<RuleSearchItem>> {
        searchCalls += ruleJson to keyword
        return searchHandler(ruleJson, keyword)
    }

    override suspend fun chapters(ruleJson: String, detailUrl: String): AppResult<List<RuleChapterRoad>> {
        chapterCalls += ruleJson to detailUrl
        return chaptersHandler(ruleJson, detailUrl)
    }
}

internal class FakeAnimeRuleFetcher : AnimeRuleFetcher {
    var fetchHandler: suspend (String) -> AppResult<String> =
        { AppResult.Failure(AppError.Unknown(null)) }

    val fetchCalls = mutableListOf<String>()

    override suspend fun fetch(url: String): AppResult<String> {
        fetchCalls += url
        return fetchHandler(url)
    }
}

internal class FakeAnimeDanmakuPort : AnimeDanmakuPort {
    override suspend fun searchVideos(keyword: String): AppResult<SearchResult> =
        AppResult.Failure(AppError.Unknown(null))

    override suspend fun videoCid(bvid: String): AppResult<Long> =
        AppResult.Failure(AppError.Unknown(null))

    override suspend fun loadSegment(cid: Long, segmentIndex: Int): AppResult<DanmakuSegment> =
        AppResult.Failure(AppError.Unknown(null))
}

internal class TestAnimeDispatcherProvider(
    private val dispatcher: CoroutineDispatcher,
) : DispatcherProvider {
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
}

/**
 * 构造真实 [AnimeRepository]：数据库传 null，追番与规则持久化路径按仓库约定返回空/失败，
 * 搜索、日历、详情与规则匹配通过假端点驱动。
 */
internal fun testAnimeRepository(
    dispatcher: CoroutineDispatcher,
    endpoint: FakeBangumiEndpoint = FakeBangumiEndpoint(),
    ruleEngine: FakeAnimeRuleEngine = FakeAnimeRuleEngine(),
    ruleFetcher: FakeAnimeRuleFetcher = FakeAnimeRuleFetcher(),
    biliEndpoint: BiliAnimeEndpoint = FakeBiliAnimeEndpoint(),
    settingsRepository: SettingsRepository? = null,
    embyEndpoint: Any? = null,
    dandanplayEndpoint: Any? = null,
    danmakuPort: AnimeDanmakuPort = FakeAnimeDanmakuPort(),
    database: Any? = null,
): AnimeRepository {
    // feature:bangumi 编译类路径不暴露 core:database 与 core:network 的端点接口，
    // 用反射匹配当前 12 参数主构造器；运行时依赖在 test classpath 上可用。
    val databaseClass = Class.forName("app.bilume.core.database.BilumeDatabase")
    val embyClass = Class.forName("app.bilume.core.network.anime.EmbyEndpoint")
    val dandanplayClass = Class.forName("app.bilume.core.network.anime.DandanplayEndpoint")
    val constructor = AnimeRepository::class.java.getConstructor(
        BangumiEndpoint::class.java,
        AnimeRuleEngine::class.java,
        AnimeRuleFetcher::class.java,
        AnimeDanmakuPort::class.java,
        databaseClass,
        DispatcherProvider::class.java,
        Function0::class.java,
        BiliAnimeEndpoint::class.java,
        SettingsRepository::class.java,
        embyClass,
        dandanplayClass,
        kotlinx.coroutines.CoroutineScope::class.java,
    )
    val clock: () -> Long = { 1_700_000_000_000L }
    return constructor.newInstance(
        endpoint,
        ruleEngine,
        ruleFetcher,
        danmakuPort,
        database,
        TestAnimeDispatcherProvider(dispatcher),
        clock,
        biliEndpoint,
        settingsRepository,
        embyEndpoint,
        dandanplayEndpoint,
        null,
    ) as AnimeRepository
}

/** 外源配置假实现：与仓库测试一致的可观察流与可控失败/闸门。 */
internal class FakeAnimeSourceSettingsRepository : SettingsRepository {
    private val preferencesState = MutableStateFlow(AppPreferences())
    override val preferences: Flow<AppPreferences> = preferencesState
    private val requests = MutableSharedFlow<CacheClearTarget>(extraBufferCapacity = 8)
    override val clearRequests: SharedFlow<CacheClearTarget> = requests
    private val embyConfigState = MutableStateFlow<EmbyConfig?>(null)
    private val dandanplayConfigState = MutableStateFlow<DandanplayConfig?>(null)

    var failSourceConfigSave: Boolean = false
    var saveEmbyGate: CompletableDeferred<Unit>? = null
    var saveDandanplayGate: CompletableDeferred<Unit>? = null

    override val embyConfig: Flow<EmbyConfig?> = embyConfigState
    override val dandanplayConfig: Flow<DandanplayConfig?> = dandanplayConfigState

    override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        preferencesState.value = transform(preferencesState.value)
    }

    override suspend fun requestCacheClear(target: CacheClearTarget) {
        requests.emit(target)
    }

    override suspend fun saveEmbyConfig(config: EmbyConfig?): Boolean {
        saveEmbyGate?.await()
        if (failSourceConfigSave) return false
        embyConfigState.value = config
        return true
    }

    override suspend fun saveDandanplayConfig(config: DandanplayConfig?): Boolean {
        saveDandanplayGate?.await()
        if (failSourceConfigSave) return false
        dandanplayConfigState.value = config
        return true
    }

    fun setEmbyConfig(config: EmbyConfig?) {
        embyConfigState.value = config
    }

    fun setDandanplayConfig(config: DandanplayConfig?) {
        dandanplayConfigState.value = config
    }
}

internal fun testAnimeSubject(
    id: Long,
    nameCn: String = "测试番剧$id",
    name: String = "Test Anime $id",
    rating: Double? = 8.0,
    rank: Int? = null,
    tags: List<String> = emptyList(),
    totalEpisodes: Int? = null,
    airWeekday: Int? = null,
    summary: String = "",
    airDate: String = "2026-01-01",
): AnimeSubject = AnimeSubject(
    id = id,
    name = name,
    nameCn = nameCn,
    summary = summary,
    coverUrl = "https://example.com/$id.jpg",
    rating = rating,
    rank = rank,
    tags = tags,
    totalEpisodes = totalEpisodes,
    airDate = airDate,
    airWeekday = airWeekday,
)

internal fun testAnimeEpisode(
    id: Long,
    subjectId: Long = 100L,
    sort: Double = 1.0,
    title: String = "",
    titleCn: String = "",
): AnimeEpisode = AnimeEpisode(
    id = id,
    subjectId = subjectId,
    sort = sort,
    title = title,
    titleCn = titleCn,
    airDate = "2026-01-01",
    duration = "24 分钟",
)

internal fun testAnimeRule(
    id: String = "rule-1",
    name: String = "测试规则",
    enabled: Boolean = true,
): AnimeRule = AnimeRule(
    id = id,
    name = name,
    version = "1.0",
    author = "tester",
    baseUrl = "https://example.com/",
    enabled = enabled,
    rawJson = """{"name":"$name"}""",
)

/** 通过反射构造 core:network 的 Emby DTO，避免 feature 测试编译类路径暴露 core:network。 */
internal object EmbyFixture {
    private val connectionClass = Class.forName("app.bilume.core.network.anime.EmbyConnection")
    private val seriesClass = Class.forName("app.bilume.core.network.anime.EmbySeries")
    private val seriesPageClass = Class.forName("app.bilume.core.network.anime.EmbySeriesPage")
    private val episodeClass = Class.forName("app.bilume.core.network.anime.EmbyEpisode")

    fun connection(
        userId: String,
        userName: String = "客厅",
        serverName: String = "家庭影院",
    ): Any = connectionClass.getConstructor(
        String::class.java,
        String::class.java,
        String::class.java,
    ).newInstance(userId, userName, serverName)

    fun series(
        id: String,
        name: String,
        overview: String = "",
        productionYear: Int? = null,
        communityRating: Double? = null,
        genres: List<String> = emptyList(),
        imageTag: String = "",
        backdropImageTag: String = "",
    ): Any = seriesClass.getConstructor(
        String::class.java,
        String::class.java,
        String::class.java,
        Integer::class.java,
        java.lang.Double::class.java,
        List::class.java,
        String::class.java,
        String::class.java,
    ).newInstance(id, name, overview, productionYear, communityRating, genres, imageTag, backdropImageTag)

    fun seriesPage(
        items: List<Any>,
        total: Int = items.size,
        hasMore: Boolean = false,
    ): Any = seriesPageClass.getConstructor(
        List::class.java,
        Int::class.javaPrimitiveType,
        Boolean::class.javaPrimitiveType,
    ).newInstance(items, total, hasMore)

    fun episode(
        id: String,
        name: String,
        seriesId: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        overview: String = "",
        durationMs: Long = 0L,
        container: String = "",
    ): Any = episodeClass.getConstructor(
        String::class.java,
        String::class.java,
        String::class.java,
        Integer::class.java,
        Integer::class.java,
        String::class.java,
        Long::class.javaPrimitiveType,
        String::class.java,
    ).newInstance(id, name, seriesId, seasonNumber, episodeNumber, overview, durationMs, container)
}

data class FakeEmbyCall(
    val baseUrl: String,
    val apiKey: String,
    val userId: String,
    val startIndex: Int,
    val limit: Int,
    val query: String? = null,
)

/** 通过 JDK Proxy 动态实现 EmbyEndpoint；处理器直接返回 AppResult，不再挂起。 */
internal class FakeEmbyEndpoint {
    var connectionHandler: (String, String) -> AppResult<Any> = { _, _ ->
        AppResult.Success(EmbyFixture.connection("user-1"))
    }
    var listSeriesHandler: (String, String, String, Int, Int) -> AppResult<Any> = { _, _, _, _, _ ->
        AppResult.Success(EmbyFixture.seriesPage(emptyList()))
    }
    var searchSeriesHandler: (String, String, String, String, Int, Int) -> AppResult<Any> =
        { _, _, _, _, _, _ -> AppResult.Success(EmbyFixture.seriesPage(emptyList())) }
    var seriesDetailHandler: (String, String, String, String) -> AppResult<Any> = { _, _, _, id ->
        AppResult.Success(EmbyFixture.series(id = id, name = "详情"))
    }
    var episodesHandler: (String, String, String, String) -> AppResult<Any> = { _, _, _, _ ->
        AppResult.Success(emptyList<Any>())
    }

    val connectionCalls = mutableListOf<Pair<String, String>>()
    val listSeriesCalls = mutableListOf<FakeEmbyCall>()
    val searchSeriesCalls = mutableListOf<FakeEmbyCall>()
    val seriesDetailCalls = mutableListOf<Triple<String, String, String>>()
    val episodesCalls = mutableListOf<Triple<String, String, String>>()

    fun asEndpoint(): Any {
        val iface = Class.forName("app.bilume.core.network.anime.EmbyEndpoint")
        return Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { proxy, method, args ->
            val a = args ?: emptyArray()
            when (method.name) {
                "testConnection" -> {
                    val baseUrl = a[0] as String
                    val apiKey = a[1] as String
                    connectionCalls += baseUrl to apiKey
                    connectionHandler(baseUrl, apiKey)
                }

                "listSeries" -> {
                    val call = FakeEmbyCall(
                        baseUrl = a[0] as String,
                        apiKey = a[1] as String,
                        userId = a[2] as String,
                        startIndex = a[3] as Int,
                        limit = a[4] as Int,
                    )
                    listSeriesCalls += call
                    listSeriesHandler(call.baseUrl, call.apiKey, call.userId, call.startIndex, call.limit)
                }

                "searchSeries" -> {
                    val call = FakeEmbyCall(
                        baseUrl = a[0] as String,
                        apiKey = a[1] as String,
                        userId = a[2] as String,
                        startIndex = a[4] as Int,
                        limit = a[5] as Int,
                        query = a[3] as String,
                    )
                    searchSeriesCalls += call
                    searchSeriesHandler(
                        call.baseUrl,
                        call.apiKey,
                        call.userId,
                        call.query.orEmpty(),
                        call.startIndex,
                        call.limit,
                    )
                }

                "seriesDetail" -> {
                    val baseUrl = a[0] as String
                    val apiKey = a[1] as String
                    val userId = a[2] as String
                    val seriesId = a[3] as String
                    seriesDetailCalls += Triple(baseUrl, apiKey, seriesId)
                    seriesDetailHandler(baseUrl, apiKey, userId, seriesId)
                }

                "episodes" -> {
                    val baseUrl = a[0] as String
                    val apiKey = a[1] as String
                    val userId = a[2] as String
                    val seriesId = a[3] as String
                    episodesCalls += Triple(baseUrl, apiKey, seriesId)
                    episodesHandler(baseUrl, apiKey, userId, seriesId)
                }

                "toString" -> "FakeEmbyEndpoint"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === a.firstOrNull()
                else -> throw UnsupportedOperationException("Unsupported EmbyEndpoint method: ${method.name}")
            }
        }
    }
}

/**
 * 通过反射构造 BilumeDatabase_Impl 并注入只读规则的 AnimeRuleDao 代理。
 * 仅覆盖统一番剧详情测试需要的规则观察与追番写入路径。
 */
internal fun testAnimeDatabase(rules: List<AnimeRule> = emptyList()): Any {
    val databaseClass = Class.forName("app.bilume.core.database.BilumeDatabase_Impl")
    val database = databaseClass.getDeclaredConstructor().newInstance()

    val ruleEntityClass = Class.forName("app.bilume.core.database.entity.AnimeRuleEntity")
    val ruleEntities: List<Any> = rules.map { rule ->
        ruleEntityClass.getConstructor(
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            Boolean::class.javaPrimitiveType,
            String::class.java,
            Long::class.javaPrimitiveType,
        ).newInstance(
            rule.id,
            rule.name,
            rule.version,
            rule.author,
            rule.baseUrl,
            rule.enabled,
            rule.rawJson,
            1_700_000_000_000L,
        )
    }

    val ruleDaoClass = Class.forName("app.bilume.core.database.dao.AnimeRuleDao")
    val ruleDao = Proxy.newProxyInstance(
        ruleDaoClass.classLoader,
        arrayOf(ruleDaoClass),
    ) { _, method, args ->
        val a = args ?: emptyArray()
        when (method.name) {
            "observeAll" -> MutableStateFlow(ruleEntities)
            "find" -> null
            "upsert" -> Unit
            "delete" -> 0
            "updateEnabled" -> 0
            "toString" -> "FakeAnimeRuleDao"
            "hashCode" -> System.identityHashCode(ruleEntities)
            "equals" -> false
            else -> throw UnsupportedOperationException("Unsupported AnimeRuleDao method: ${method.name} args=${a.size}")
        }
    }

    val followDaoClass = Class.forName("app.bilume.core.database.dao.AnimeFollowDao")
    val followDao = Proxy.newProxyInstance(
        followDaoClass.classLoader,
        arrayOf(followDaoClass),
    ) { _, method, args ->
        val a = args ?: emptyArray()
        when (method.name) {
            "observeAll" -> MutableStateFlow(emptyList<Any>())
            "find" -> null
            "upsert" -> Unit
            "delete" -> 0
            "updateProgress" -> 0
            "toString" -> "FakeAnimeFollowDao"
            "hashCode" -> System.identityHashCode(followDaoClass)
            "equals" -> false
            else -> throw UnsupportedOperationException("Unsupported AnimeFollowDao method: ${method.name} args=${a.size}")
        }
    }

    setLazyField(database, databaseClass, "_animeRuleDao", ruleDao)
    setLazyField(database, databaseClass, "_animeFollowDao", followDao)
    return database
}

private fun setLazyField(database: Any, databaseClass: Class<*>, name: String, value: Any) {
    val field = databaseClass.getDeclaredField(name)
    field.isAccessible = true
    field.set(database, lazyOf(value))
}
