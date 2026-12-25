package app.bilume.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 应用级 DataStore Preferences 单例。文件损坏时由 [ReplaceFileCorruptionHandler] 重置为空设置。
 */
val Context.appSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DataStoreSettingsRepository.SETTINGS_FILE_NAME,
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * 基于 DataStore Preferences 的 [SettingsRepository]（SET-01..SET-08）。
 *
 * 不持久化 Cookie 或任何登录敏感信息；写入经 [AppPreferences.sanitized]，读取时坏值逐项回退默认。
 */
class DataStoreSettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val animeSourceConfigStore: AnimeSourceConfigStore? = null,
) : SettingsRepository {
    private val clearRequestFlow = MutableSharedFlow<CacheClearTarget>(extraBufferCapacity = 16)
    private val configMutex = Mutex()
    private val embyConfigState by lazy { MutableStateFlow(loadEmbyConfig()) }
    private val dandanplayConfigState by lazy { MutableStateFlow(loadDandanplayConfig()) }

    override val clearRequests: SharedFlow<CacheClearTarget> = clearRequestFlow.asSharedFlow()

    override val embyConfig: Flow<EmbyConfig?> get() = embyConfigState

    override val dandanplayConfig: Flow<DandanplayConfig?> get() = dandanplayConfigState

    override val preferences: Flow<AppPreferences> = dataStore.data
        .catch { throwable ->
            if (throwable is IOException) {
                emit(emptyPreferences())
            } else {
                throw throwable
            }
        }
        .map(::decode)
        .distinctUntilChanged()

    override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        dataStore.edit { mutable ->
            val next = transform(decode(mutable)).sanitized()
            write(mutable, next)
        }
    }

    override suspend fun requestCacheClear(target: CacheClearTarget) {
        try {
            dataStore.edit { mutable ->
                val current = decode(mutable)
                val nextGeneration = (current.storage.clearGenerations[target] ?: 0L) + 1L
                val next = current.copy(
                    storage = current.storage.copy(
                        clearGenerations = current.storage.clearGenerations + (target to nextGeneration),
                    ),
                )
                write(mutable, next.sanitized())
            }
        } catch (_: IOException) {
            // 写入失败时仍通知进程内监听者执行清理。
        }
        clearRequestFlow.emit(target)
    }

    override suspend fun saveEmbyConfig(config: EmbyConfig?): Boolean = configMutex.withLock {
        val store = animeSourceConfigStore ?: return@withLock false
        val normalized = if (config == null) {
            null
        } else {
            val baseUrl = AnimeSourceConfigRules.normalizeBaseUrl(config.baseUrl) ?: return@withLock false
            val apiKey = config.apiKey.trim()
            if (apiKey.isEmpty()) return@withLock false
            config.copy(
                baseUrl = baseUrl,
                apiKey = apiKey,
                userId = config.userId.trim(),
                userName = config.userName.trim(),
                serverName = config.serverName.trim(),
            )
        }
        val written = withContext(Dispatchers.IO) { store.writeEmby(normalized) }
        if (written) embyConfigState.value = normalized
        written
    }

    override suspend fun saveDandanplayConfig(config: DandanplayConfig?): Boolean = configMutex.withLock {
        val store = animeSourceConfigStore ?: return@withLock false
        val normalized = if (config == null) {
            null
        } else {
            val appId = config.appId.trim()
            val appSecret = config.appSecret.trim()
            if (appId.isEmpty() || appSecret.isEmpty()) return@withLock false
            config.copy(appId = appId, appSecret = appSecret)
        }
        val written = withContext(Dispatchers.IO) { store.writeDandanplay(normalized) }
        if (written) dandanplayConfigState.value = normalized
        written
    }

    private fun loadEmbyConfig(): EmbyConfig? =
        runCatching { animeSourceConfigStore?.readEmby() }.getOrNull()

    private fun loadDandanplayConfig(): DandanplayConfig? =
        runCatching { animeSourceConfigStore?.readDandanplay() }.getOrNull()

    private fun decode(prefs: Preferences): AppPreferences = AppPreferences(
        appearance = AppearancePreferences(
            themeMode = prefs[SettingsKeys.THEME_MODE].toEnum(ThemeMode.System),
            dynamicColor = prefs[SettingsKeys.DYNAMIC_COLOR] ?: true,
            contrast = prefs[SettingsKeys.CONTRAST].toEnum(ContrastLevel.Standard),
        ),
        playback = PlaybackPreferences(
            defaultQuality = prefs[SettingsKeys.DEFAULT_QUALITY].toEnum(VideoQuality.Auto),
            codecPreference = prefs[SettingsKeys.CODEC_PREFERENCE].toEnum(CodecPreference.Auto),
            autoplay = prefs[SettingsKeys.AUTOPLAY] ?: true,
            autoNext = prefs[SettingsKeys.AUTO_NEXT] ?: true,
            pipAutoEnter = prefs[SettingsKeys.PIP_AUTO_ENTER] ?: false,
            gesturesEnabled = prefs[SettingsKeys.GESTURES_ENABLED] ?: true,
            rememberSpeed = prefs[SettingsKeys.REMEMBER_SPEED] ?: false,
            lastSpeed = prefs[SettingsKeys.LAST_SPEED] ?: PlaybackPreferences.DEFAULT_SPEED,
        ),
        subtitles = SubtitlePreferences(
            enabled = prefs[SettingsKeys.SUBTITLE_ENABLED] ?: false,
            preferredLanguage = prefs[SettingsKeys.SUBTITLE_LANGUAGE],
            fontScale = prefs[SettingsKeys.SUBTITLE_FONT_SCALE] ?: 1f,
            backgroundOpacity = prefs[SettingsKeys.SUBTITLE_BACKGROUND] ?: SubtitlePreferences.DEFAULT_BACKGROUND_OPACITY,
            position = prefs[SettingsKeys.SUBTITLE_POSITION].toEnum(SubtitlePosition.Bottom),
        ),
        danmaku = DanmakuPreferences(
            enabled = prefs[SettingsKeys.DANMAKU_ENABLED] ?: true,
            opacity = prefs[SettingsKeys.DANMAKU_OPACITY] ?: 1f,
            fontScale = prefs[SettingsKeys.DANMAKU_FONT_SCALE] ?: 1f,
            speed = prefs[SettingsKeys.DANMAKU_SPEED] ?: 1f,
            areaFraction = prefs[SettingsKeys.DANMAKU_AREA_FRACTION] ?: DanmakuPreferences.DEFAULT_AREA_FRACTION,
            blockedTypes = decodeEnumSet(
                prefs[SettingsKeys.DANMAKU_BLOCKED_TYPES],
                DanmakuPreferences.DEFAULT_BLOCKED_TYPES,
            ),
            blockedColors = decodeIntSet(prefs[SettingsKeys.DANMAKU_BLOCKED_COLORS], emptySet()),
            blockedKeywords = decodeStringList(prefs[SettingsKeys.DANMAKU_BLOCKED_KEYWORDS], emptyList()),
            blockedRegex = decodeStringList(prefs[SettingsKeys.DANMAKU_BLOCKED_REGEX], emptyList()),
            minWeight = prefs[SettingsKeys.DANMAKU_MIN_WEIGHT] ?: 0,
            allowedPools = decodeIntSet(prefs[SettingsKeys.DANMAKU_ALLOWED_POOLS], DanmakuPreferences.DEFAULT_ALLOWED_POOLS),
            shadow = prefs[SettingsKeys.DANMAKU_SHADOW] ?: true,
        ),
        privacy = PrivacyPreferences(
            searchHistoryEnabled = prefs[SettingsKeys.SEARCH_HISTORY_ENABLED] ?: true,
            playbackHistoryEnabled = prefs[SettingsKeys.PLAYBACK_HISTORY_ENABLED] ?: true,
            cdnOptimizationEnabled = prefs[SettingsKeys.CDN_OPTIMIZATION_ENABLED] ?: true,
        ),
        storage = StoragePreferences(
            imageCacheLimitMb = prefs[SettingsKeys.IMAGE_CACHE_LIMIT_MB]
                ?: StoragePreferences.DEFAULT_IMAGE_CACHE_LIMIT_MB,
            videoCacheLimitMb = prefs[SettingsKeys.VIDEO_CACHE_LIMIT_MB]
                ?: StoragePreferences.DEFAULT_VIDEO_CACHE_LIMIT_MB,
            clearGenerations = decodeClearGenerations(prefs),
        ),
        timeline = TimelinePreferences(
            marksEnabled = prefs[SettingsKeys.TIMELINE_MARKS_ENABLED] ?: true,
            sponsorBlockNodeUrl = prefs[SettingsKeys.SPONSOR_BLOCK_NODE_URL] ?: "",
            autoSkipCategories = decodeEnumSet(prefs[SettingsKeys.AUTO_SKIP_CATEGORIES], emptySet()),
        ),
        home = HomePreferences(
            tabOrder = decodeEnumList(prefs[SettingsKeys.HOME_TAB_ORDER]) ?: HomePreferences.DEFAULT_TAB_ORDER,
        ),
        download = DownloadPreferences(
            wifiOnly = prefs[SettingsKeys.DOWNLOAD_WIFI_ONLY] ?: true,
        ),
    ).sanitized()

    private fun write(prefs: MutablePreferences, value: AppPreferences) {
        val appearance = value.appearance
        prefs[SettingsKeys.THEME_MODE] = appearance.themeMode.name
        prefs[SettingsKeys.DYNAMIC_COLOR] = appearance.dynamicColor
        prefs[SettingsKeys.CONTRAST] = appearance.contrast.name

        val playback = value.playback
        prefs[SettingsKeys.DEFAULT_QUALITY] = playback.defaultQuality.name
        prefs[SettingsKeys.CODEC_PREFERENCE] = playback.codecPreference.name
        prefs[SettingsKeys.AUTOPLAY] = playback.autoplay
        prefs[SettingsKeys.AUTO_NEXT] = playback.autoNext
        prefs[SettingsKeys.PIP_AUTO_ENTER] = playback.pipAutoEnter
        prefs[SettingsKeys.GESTURES_ENABLED] = playback.gesturesEnabled
        prefs[SettingsKeys.REMEMBER_SPEED] = playback.rememberSpeed
        prefs[SettingsKeys.LAST_SPEED] = playback.lastSpeed

        val subtitles = value.subtitles
        prefs[SettingsKeys.SUBTITLE_ENABLED] = subtitles.enabled
        val language = subtitles.preferredLanguage
        if (language != null) {
            prefs[SettingsKeys.SUBTITLE_LANGUAGE] = language
        } else {
            prefs.remove(SettingsKeys.SUBTITLE_LANGUAGE)
        }
        prefs[SettingsKeys.SUBTITLE_FONT_SCALE] = subtitles.fontScale
        prefs[SettingsKeys.SUBTITLE_BACKGROUND] = subtitles.backgroundOpacity
        prefs[SettingsKeys.SUBTITLE_POSITION] = subtitles.position.name

        val danmaku = value.danmaku
        prefs[SettingsKeys.DANMAKU_ENABLED] = danmaku.enabled
        prefs[SettingsKeys.DANMAKU_OPACITY] = danmaku.opacity
        prefs[SettingsKeys.DANMAKU_FONT_SCALE] = danmaku.fontScale
        prefs[SettingsKeys.DANMAKU_SPEED] = danmaku.speed
        prefs[SettingsKeys.DANMAKU_AREA_FRACTION] = danmaku.areaFraction
        prefs[SettingsKeys.DANMAKU_BLOCKED_TYPES] = encodeEnumSet(danmaku.blockedTypes)
        prefs[SettingsKeys.DANMAKU_BLOCKED_COLORS] = encodeIntSet(danmaku.blockedColors)
        prefs[SettingsKeys.DANMAKU_BLOCKED_KEYWORDS] = encodeStringList(danmaku.blockedKeywords)
        prefs[SettingsKeys.DANMAKU_BLOCKED_REGEX] = encodeStringList(danmaku.blockedRegex)
        prefs[SettingsKeys.DANMAKU_MIN_WEIGHT] = danmaku.minWeight
        prefs[SettingsKeys.DANMAKU_ALLOWED_POOLS] = encodeIntSet(danmaku.allowedPools)
        prefs[SettingsKeys.DANMAKU_SHADOW] = danmaku.shadow

        prefs[SettingsKeys.DOWNLOAD_WIFI_ONLY] = value.download.wifiOnly

        val privacy = value.privacy
        prefs[SettingsKeys.SEARCH_HISTORY_ENABLED] = privacy.searchHistoryEnabled
        prefs[SettingsKeys.PLAYBACK_HISTORY_ENABLED] = privacy.playbackHistoryEnabled
        prefs[SettingsKeys.CDN_OPTIMIZATION_ENABLED] = privacy.cdnOptimizationEnabled

        val storage = value.storage
        prefs[SettingsKeys.IMAGE_CACHE_LIMIT_MB] = storage.imageCacheLimitMb
        prefs[SettingsKeys.VIDEO_CACHE_LIMIT_MB] = storage.videoCacheLimitMb
        for (target in CacheClearTarget.entries) {
            val key = SettingsKeys.clearGeneration(target)
            val generation = storage.clearGenerations[target] ?: 0L
            if (generation > 0L) {
                prefs[key] = generation
            } else {
                prefs.remove(key)
            }
        }

        val timeline = value.timeline
        prefs[SettingsKeys.TIMELINE_MARKS_ENABLED] = timeline.marksEnabled
        prefs[SettingsKeys.SPONSOR_BLOCK_NODE_URL] = timeline.sponsorBlockNodeUrl
        prefs[SettingsKeys.AUTO_SKIP_CATEGORIES] = encodeEnumSet(timeline.autoSkipCategories)

        prefs[SettingsKeys.HOME_TAB_ORDER] = encodeEnumList(value.home.tabOrder)
    }

    private fun decodeClearGenerations(prefs: Preferences): Map<CacheClearTarget, Long> {
        val result = LinkedHashMap<CacheClearTarget, Long>()
        for (target in CacheClearTarget.entries) {
            val generation = prefs[SettingsKeys.clearGeneration(target)]
            if (generation != null && generation > 0L) {
                result[target] = generation
            }
        }
        return result
    }

    companion object {
        const val SETTINGS_FILE_NAME = "bilume_settings"

        /** 注入已有 DataStore（测试或由上层管理生命周期时使用）。 */
        fun create(
            dataStore: DataStore<Preferences>,
            animeSourceConfigStore: AnimeSourceConfigStore? = null,
        ): DataStoreSettingsRepository =
            DataStoreSettingsRepository(dataStore, animeSourceConfigStore)

        /** 使用应用级单例 [appSettingsDataStore] 与加密源配置存储创建仓库，不依赖 Hilt。 */
        fun create(context: Context): DataStoreSettingsRepository {
            val app = context.applicationContext
            return DataStoreSettingsRepository(
                dataStore = app.appSettingsDataStore,
                animeSourceConfigStore = EncryptedAnimeSourceConfigStore.create(app),
            )
        }
    }
}

internal object SettingsKeys {
    val THEME_MODE = stringPreferencesKey("appearance.theme_mode")
    val DYNAMIC_COLOR = booleanPreferencesKey("appearance.dynamic_color")
    val CONTRAST = stringPreferencesKey("appearance.contrast")

    val DEFAULT_QUALITY = stringPreferencesKey("playback.default_quality")
    val CODEC_PREFERENCE = stringPreferencesKey("playback.codec_preference")
    val AUTOPLAY = booleanPreferencesKey("playback.autoplay")
    val AUTO_NEXT = booleanPreferencesKey("playback.auto_next")
    val PIP_AUTO_ENTER = booleanPreferencesKey("playback.pip_auto_enter")
    val GESTURES_ENABLED = booleanPreferencesKey("playback.gestures_enabled")
    val REMEMBER_SPEED = booleanPreferencesKey("playback.remember_speed")
    val LAST_SPEED = floatPreferencesKey("playback.last_speed")

    val SUBTITLE_ENABLED = booleanPreferencesKey("subtitles.enabled")
    val SUBTITLE_LANGUAGE = stringPreferencesKey("subtitles.preferred_language")
    val SUBTITLE_FONT_SCALE = floatPreferencesKey("subtitles.font_scale")
    val SUBTITLE_BACKGROUND = floatPreferencesKey("subtitles.background_opacity")
    val SUBTITLE_POSITION = stringPreferencesKey("subtitles.position")

    val DANMAKU_ENABLED = booleanPreferencesKey("danmaku.enabled")
    val DANMAKU_OPACITY = floatPreferencesKey("danmaku.opacity")
    val DANMAKU_FONT_SCALE = floatPreferencesKey("danmaku.font_scale")
    val DANMAKU_SPEED = floatPreferencesKey("danmaku.speed")
    val DANMAKU_AREA_FRACTION = floatPreferencesKey("danmaku.area_fraction")
    val DANMAKU_BLOCKED_TYPES = stringPreferencesKey("danmaku.blocked_types")
    val DANMAKU_BLOCKED_COLORS = stringPreferencesKey("danmaku.blocked_colors")
    val DANMAKU_BLOCKED_KEYWORDS = stringPreferencesKey("danmaku.blocked_keywords")
    val DANMAKU_BLOCKED_REGEX = stringPreferencesKey("danmaku.blocked_regex")
    val DANMAKU_MIN_WEIGHT = intPreferencesKey("danmaku.min_weight")
    val DANMAKU_ALLOWED_POOLS = stringPreferencesKey("danmaku.allowed_pools")
    val DANMAKU_SHADOW = booleanPreferencesKey("danmaku.shadow")

    val SEARCH_HISTORY_ENABLED = booleanPreferencesKey("privacy.search_history_enabled")
    val PLAYBACK_HISTORY_ENABLED = booleanPreferencesKey("privacy.playback_history_enabled")
    val CDN_OPTIMIZATION_ENABLED = booleanPreferencesKey("privacy.cdn_optimization_enabled")

    val DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download.wifi_only")

    val IMAGE_CACHE_LIMIT_MB = intPreferencesKey("storage.image_cache_limit_mb")
    val VIDEO_CACHE_LIMIT_MB = intPreferencesKey("storage.video_cache_limit_mb")

    val TIMELINE_MARKS_ENABLED = booleanPreferencesKey("timeline.marks_enabled")
    val SPONSOR_BLOCK_NODE_URL = stringPreferencesKey("timeline.sponsor_block_node_url")
    val AUTO_SKIP_CATEGORIES = stringPreferencesKey("timeline.auto_skip_categories")

    val HOME_TAB_ORDER = stringPreferencesKey("home.tab_order")

    private val clearGenerationKeys: Map<CacheClearTarget, Preferences.Key<Long>> =
        CacheClearTarget.entries.associateWith { longPreferencesKey("storage.clear_generation.${it.name}") }

    fun clearGeneration(target: CacheClearTarget): Preferences.Key<Long> =
        clearGenerationKeys.getValue(target)
}

private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
    this?.let { raw -> enumValues<T>().firstOrNull { it.name == raw } } ?: default

private inline fun <reified T : Enum<T>> decodeEnumSet(raw: String?, default: Set<T>): Set<T> {
    if (raw == null) return default
    val names = parseStringArray(raw) ?: return default
    val values = enumValues<T>()
    return names.mapNotNull { name -> values.firstOrNull { it.name == name } }.toSet()
}

private inline fun <reified T : Enum<T>> decodeEnumList(raw: String?): List<T>? {
    if (raw == null) return null
    val names = parseStringArray(raw) ?: return null
    val values = enumValues<T>()
    return names.mapNotNull { name -> values.firstOrNull { it.name == name } }
}

private fun decodeIntSet(raw: String?, default: Set<Int>): Set<Int> {
    if (raw == null) return default
    val array = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonArray ?: return default
    val result = LinkedHashSet<Int>(array.size)
    for (element in array) {
        val primitive = element as? JsonPrimitive ?: return default
        val value = primitive.intOrNull ?: return default
        result += value
    }
    return result
}

private fun decodeStringList(raw: String?, default: List<String>): List<String> {
    if (raw == null) return default
    return parseStringArray(raw) ?: default
}

private fun parseStringArray(raw: String): List<String>? {
    val array = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonArray ?: return null
    val result = ArrayList<String>(array.size)
    for (element in array) {
        val primitive = element as? JsonPrimitive ?: return null
        if (!primitive.isString) return null
        result += primitive.contentOrNull ?: return null
    }
    return result
}

private fun encodeStringList(values: List<String>): String =
    JsonArray(values.map { JsonPrimitive(it) }).toString()

private fun encodeIntSet(values: Set<Int>): String =
    JsonArray(values.sorted().map { JsonPrimitive(it) }).toString()

private inline fun <reified T : Enum<T>> encodeEnumSet(values: Set<T>): String =
    JsonArray(values.map { it.name }.sorted().map { JsonPrimitive(it) }).toString()

private inline fun <reified T : Enum<T>> encodeEnumList(values: List<T>): String =
    JsonArray(values.map { JsonPrimitive(it.name) }).toString()
