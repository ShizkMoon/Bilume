package app.bilume.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataStoreSettingsRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: DataStoreSettingsRepository

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = createDataStore(File(tempFolder.newFolder(), "settings.preferences_pb"))
        repository = DataStoreSettingsRepository.create(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun createDataStore(file: File): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        scope = scope,
        produceFile = { file },
    )

    @Test
    fun defaultsMatchProductDefaults() = runBlocking {
        val prefs = repository.current()

        assertEquals(AppPreferences(), prefs)
        assertEquals(ThemeMode.System, prefs.appearance.themeMode)
        assertEquals(true, prefs.appearance.dynamicColor)
        assertEquals(ContrastLevel.Standard, prefs.appearance.contrast)
        assertEquals(VideoQuality.Auto, prefs.playback.defaultQuality)
        assertEquals(CodecPreference.Auto, prefs.playback.codecPreference)
        assertEquals(true, prefs.playback.autoplay)
        assertEquals(true, prefs.playback.autoNext)
        assertEquals(false, prefs.playback.pipAutoEnter)
        assertEquals(true, prefs.playback.gesturesEnabled)
        assertEquals(false, prefs.playback.rememberSpeed)
        assertEquals(1f, prefs.playback.lastSpeed)
        assertEquals(false, prefs.subtitles.enabled)
        assertNull(prefs.subtitles.preferredLanguage)
        assertEquals(1f, prefs.subtitles.fontScale)
        assertEquals(SubtitlePreferences.DEFAULT_BACKGROUND_OPACITY, prefs.subtitles.backgroundOpacity)
        assertEquals(SubtitlePosition.Bottom, prefs.subtitles.position)
        assertEquals(true, prefs.danmaku.enabled)
        assertEquals(1f, prefs.danmaku.opacity)
        assertEquals(1f, prefs.danmaku.fontScale)
        assertEquals(1f, prefs.danmaku.speed)
        assertEquals(0.75f, prefs.danmaku.areaFraction)
        assertEquals(
            setOf(DanmakuType.Advanced, DanmakuType.Code, DanmakuType.Bas),
            prefs.danmaku.blockedTypes,
        )
        assertEquals(emptyList<String>(), prefs.danmaku.blockedKeywords)
        assertEquals(emptyList<String>(), prefs.danmaku.blockedRegex)
        assertEquals(0, prefs.danmaku.minWeight)
        assertEquals(setOf(0), prefs.danmaku.allowedPools)
        assertEquals(true, prefs.privacy.searchHistoryEnabled)
        assertEquals(true, prefs.privacy.playbackHistoryEnabled)
        assertEquals(true, prefs.privacy.cdnOptimizationEnabled)
        assertEquals(128, prefs.storage.imageCacheLimitMb)
        assertEquals(256, prefs.storage.videoCacheLimitMb)
        assertEquals(emptyMap<CacheClearTarget, Long>(), prefs.storage.clearGenerations)
        assertEquals(true, prefs.timeline.marksEnabled)
        assertEquals("", prefs.timeline.sponsorBlockNodeUrl)
        assertEquals(emptySet<SkipCategory>(), prefs.timeline.autoSkipCategories)
        assertEquals(listOf(HomeTab.Recommend, HomeTab.Popular), prefs.home.tabOrder)
    }

    @Test
    fun updatesAllDomainsAndPersistsToNewRepositoryInstance() = runBlocking {
        repository.updateAppearance {
            it.copy(themeMode = ThemeMode.Dark, dynamicColor = false, contrast = ContrastLevel.High)
        }
        repository.updatePlayback {
            it.copy(
                defaultQuality = VideoQuality.P1080,
                codecPreference = CodecPreference.Hevc,
                autoplay = false,
                autoNext = false,
                pipAutoEnter = true,
                gesturesEnabled = false,
                rememberSpeed = true,
                lastSpeed = 1.5f,
            )
        }
        repository.updateSubtitles {
            it.copy(
                enabled = true,
                preferredLanguage = "zh-Hans",
                fontScale = 1.25f,
                backgroundOpacity = 0.3f,
                position = SubtitlePosition.Top,
            )
        }
        repository.updateDanmaku {
            it.copy(
                enabled = false,
                opacity = 0.5f,
                fontScale = 1.25f,
                speed = 1.5f,
                areaFraction = 0.5f,
                blockedTypes = setOf(DanmakuType.Top, DanmakuType.Scroll),
                blockedColors = setOf(0xFF0000, 0x00FF00),
                blockedKeywords = listOf("剧透", "spoiler"),
                blockedRegex = listOf("^广告.*$"),
                minWeight = 4,
                allowedPools = setOf(0, 1),
                shadow = false,
            )
        }
        repository.updatePrivacy {
            it.copy(
                searchHistoryEnabled = false,
                playbackHistoryEnabled = false,
                cdnOptimizationEnabled = false,
            )
        }
        repository.updateStorage {
            it.copy(imageCacheLimitMb = 64, videoCacheLimitMb = 512)
        }
        repository.updateTimeline {
            it.copy(
                marksEnabled = false,
                sponsorBlockNodeUrl = "https://sb.example.test",
                autoSkipCategories = setOf(SkipCategory.Sponsor, SkipCategory.Intro),
            )
        }
        repository.updateHome {
            it.copy(tabOrder = listOf(HomeTab.Popular, HomeTab.Recommend))
        }

        val expected = AppPreferences(
            appearance = AppearancePreferences(ThemeMode.Dark, dynamicColor = false, contrast = ContrastLevel.High),
            playback = PlaybackPreferences(
                defaultQuality = VideoQuality.P1080,
                codecPreference = CodecPreference.Hevc,
                autoplay = false,
                autoNext = false,
                pipAutoEnter = true,
                gesturesEnabled = false,
                rememberSpeed = true,
                lastSpeed = 1.5f,
            ),
            subtitles = SubtitlePreferences(
                enabled = true,
                preferredLanguage = "zh-Hans",
                fontScale = 1.25f,
                backgroundOpacity = 0.3f,
                position = SubtitlePosition.Top,
            ),
            danmaku = DanmakuPreferences(
                enabled = false,
                opacity = 0.5f,
                fontScale = 1.25f,
                speed = 1.5f,
                areaFraction = 0.5f,
                blockedTypes = setOf(DanmakuType.Top, DanmakuType.Scroll),
                blockedColors = setOf(0xFF0000, 0x00FF00),
                blockedKeywords = listOf("剧透", "spoiler"),
                blockedRegex = listOf("^广告.*$"),
                minWeight = 4,
                allowedPools = setOf(0, 1),
                shadow = false,
            ),
            privacy = PrivacyPreferences(
                searchHistoryEnabled = false,
                playbackHistoryEnabled = false,
                cdnOptimizationEnabled = false,
            ),
            storage = StoragePreferences(imageCacheLimitMb = 64, videoCacheLimitMb = 512),
            timeline = TimelinePreferences(
                marksEnabled = false,
                sponsorBlockNodeUrl = "https://sb.example.test",
                autoSkipCategories = setOf(SkipCategory.Sponsor, SkipCategory.Intro),
            ),
            home = HomePreferences(tabOrder = listOf(HomeTab.Popular, HomeTab.Recommend)),
        )

        assertEquals(expected, repository.current())
        assertEquals(expected, repository.preferences.first())
        assertEquals(expected, DataStoreSettingsRepository.create(dataStore).current())
    }

    @Test
    fun remembersPlaybackSpeedAndSanitizesInvalidValues() = runBlocking {
        repository.updatePlayback { it.copy(rememberSpeed = true, lastSpeed = 1.5f) }

        val saved = DataStoreSettingsRepository.create(dataStore).current()
        assertEquals(true, saved.playback.rememberSpeed)
        assertEquals(1.5f, saved.playback.lastSpeed)

        dataStore.edit { prefs ->
            prefs[SettingsKeys.REMEMBER_SPEED] = false
            prefs[SettingsKeys.LAST_SPEED] = Float.NaN
        }
        val nanPrefs = repository.current()
        assertEquals(false, nanPrefs.playback.rememberSpeed)
        assertEquals(1f, nanPrefs.playback.lastSpeed)

        dataStore.edit { prefs -> prefs[SettingsKeys.LAST_SPEED] = Float.POSITIVE_INFINITY }
        assertEquals(1f, repository.current().playback.lastSpeed)

        repository.updatePlayback { it.copy(lastSpeed = 0.1f) }
        assertEquals(0.5f, repository.current().playback.lastSpeed)

        repository.updatePlayback { it.copy(lastSpeed = 8f) }
        assertEquals(2f, repository.current().playback.lastSpeed)
    }

    @Test
    fun sanitizesInvalidAndOutOfRangeValues() = runBlocking {
        val manyKeywords = (1..150).map { "kw$it" }
        val manyRegex = (1..30).map { "re$it" }
        repository.update {
            it.copy(
                subtitles = it.subtitles.copy(
                    preferredLanguage = "   ",
                    fontScale = 9f,
                    backgroundOpacity = -1f,
                ),
                danmaku = it.danmaku.copy(
                    opacity = 0.05f,
                    fontScale = Float.NaN,
                    speed = 99f,
                    areaFraction = 0.1f,
                    blockedTypes = it.danmaku.blockedTypes,
                    blockedColors = setOf(-1, 0x1000000, 0x123456),
                    blockedKeywords = listOf("", "   ", "a", "a") + manyKeywords,
                    blockedRegex = listOf("", "x".repeat(65), "^ok$") + manyRegex,
                    minWeight = 99,
                    allowedPools = setOf(-1, 0, 2),
                ),
                storage = it.storage.copy(imageCacheLimitMb = -5, videoCacheLimitMb = 99_999),
                timeline = it.timeline.copy(sponsorBlockNodeUrl = "  https://sb.example.test/path  "),
                home = it.home.copy(tabOrder = listOf(HomeTab.Popular, HomeTab.Popular)),
            )
        }

        val prefs = repository.current()

        assertNull(prefs.subtitles.preferredLanguage)
        assertEquals(2f, prefs.subtitles.fontScale)
        assertEquals(0f, prefs.subtitles.backgroundOpacity)
        assertEquals(0.2f, prefs.danmaku.opacity)
        assertEquals(1f, prefs.danmaku.fontScale)
        assertEquals(1.5f, prefs.danmaku.speed)
        assertEquals(0.25f, prefs.danmaku.areaFraction)
        assertEquals(setOf(0x123456), prefs.danmaku.blockedColors)
        assertEquals(DanmakuPreferences.MAX_KEYWORDS, prefs.danmaku.blockedKeywords.size)
        assertEquals("a", prefs.danmaku.blockedKeywords.first())
        assertEquals(DanmakuPreferences.MAX_REGEX, prefs.danmaku.blockedRegex.size)
        assertTrue(prefs.danmaku.blockedRegex.contains("^ok$"))
        assertEquals(DanmakuPreferences.MAX_WEIGHT, prefs.danmaku.minWeight)
        assertEquals(setOf(0, 2), prefs.danmaku.allowedPools)
        assertEquals(0, prefs.storage.imageCacheLimitMb)
        assertEquals(StoragePreferences.MAX_CACHE_LIMIT_MB, prefs.storage.videoCacheLimitMb)
        assertEquals("https://sb.example.test/path", prefs.timeline.sponsorBlockNodeUrl)
        assertEquals(listOf(HomeTab.Popular, HomeTab.Recommend), prefs.home.tabOrder)
    }

    @Test
    fun requestCacheClearPersistsGenerationAndEmitsEvent() = runBlocking {
        val event = async(start = CoroutineStart.UNDISPATCHED) { repository.clearRequests.first() }

        repository.requestCacheClear(CacheClearTarget.ImageCache)

        assertEquals(CacheClearTarget.ImageCache, event.await())
        assertEquals(
            mapOf(CacheClearTarget.ImageCache to 1L),
            repository.current().storage.clearGenerations,
        )

        repository.requestCacheClear(CacheClearTarget.ImageCache)
        repository.requestCacheClear(CacheClearTarget.TimelineMarks)

        val persisted = DataStoreSettingsRepository.create(dataStore).current()
        assertEquals(
            mapOf(
                CacheClearTarget.ImageCache to 2L,
                CacheClearTarget.TimelineMarks to 1L,
            ),
            persisted.storage.clearGenerations,
        )
    }

    @Test
    fun resetToDefaultsRestoresEveryKey() = runBlocking {
        repository.updateAppearance { it.copy(themeMode = ThemeMode.Light, dynamicColor = false) }
        repository.updateDanmaku { it.copy(opacity = 0.4f, blockedKeywords = listOf("x")) }
        repository.updateTimeline { it.copy(sponsorBlockNodeUrl = "https://node.example") }
        repository.requestCacheClear(CacheClearTarget.LocalData)

        repository.resetToDefaults()

        assertEquals(AppPreferences(), repository.current())
        assertEquals(AppPreferences(), DataStoreSettingsRepository.create(dataStore).current())
    }

    @Test
    fun invalidStoredValuesFallBackPerField() = runBlocking {
        dataStore.edit { prefs ->
            prefs[SettingsKeys.THEME_MODE] = "NotATheme"
            prefs[SettingsKeys.CONTRAST] = ""
            prefs[SettingsKeys.DEFAULT_QUALITY] = "P9999"
            prefs[SettingsKeys.CODEC_PREFERENCE] = "Vp9"
            prefs[SettingsKeys.DANMAKU_BLOCKED_TYPES] = """["Scroll","NoSuchType"]"""
            prefs[SettingsKeys.DANMAKU_BLOCKED_COLORS] = "not json"
            prefs[SettingsKeys.DANMAKU_BLOCKED_KEYWORDS] = """{"oops":true}"""
            prefs[SettingsKeys.DANMAKU_BLOCKED_REGEX] = """[1,2]"""
            prefs[SettingsKeys.DANMAKU_OPACITY] = Float.NaN
            prefs[SettingsKeys.DANMAKU_SPEED] = 10f
            prefs[SettingsKeys.DANMAKU_MIN_WEIGHT] = -4
            prefs[SettingsKeys.IMAGE_CACHE_LIMIT_MB] = -10
            prefs[SettingsKeys.SUBTITLE_POSITION] = "Middle"
            prefs[SettingsKeys.AUTO_SKIP_CATEGORIES] = """["Sponsor","Bogus"]"""
            prefs[SettingsKeys.HOME_TAB_ORDER] = """["Bogus"]"""
        }

        val prefs = repository.current()

        assertEquals(ThemeMode.System, prefs.appearance.themeMode)
        assertEquals(ContrastLevel.Standard, prefs.appearance.contrast)
        assertEquals(VideoQuality.Auto, prefs.playback.defaultQuality)
        assertEquals(CodecPreference.Auto, prefs.playback.codecPreference)
        assertEquals(setOf(DanmakuType.Scroll), prefs.danmaku.blockedTypes)
        assertEquals(emptySet<Int>(), prefs.danmaku.blockedColors)
        assertEquals(emptyList<String>(), prefs.danmaku.blockedKeywords)
        assertEquals(emptyList<String>(), prefs.danmaku.blockedRegex)
        assertEquals(1f, prefs.danmaku.opacity)
        assertEquals(1.5f, prefs.danmaku.speed)
        assertEquals(0, prefs.danmaku.minWeight)
        assertEquals(0, prefs.storage.imageCacheLimitMb)
        assertEquals(SubtitlePosition.Bottom, prefs.subtitles.position)
        assertEquals(setOf(SkipCategory.Sponsor), prefs.timeline.autoSkipCategories)
        assertEquals(listOf(HomeTab.Recommend, HomeTab.Popular), prefs.home.tabOrder)
    }

    @Test
    fun corruptedPreferencesFileFallsBackToDefaults() = runBlocking {
        val file = File(tempFolder.newFolder(), "corrupt.preferences_pb")
        file.writeBytes(byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x01, 0x02, 0x03))
        val localScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val localStore = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = localScope,
                produceFile = { file },
            )
            val localRepository = DataStoreSettingsRepository.create(localStore)

            assertEquals(AppPreferences(), localRepository.current())
        } finally {
            localScope.cancel()
        }
    }

    @Test
    fun contextFactoryCreatesSingletonBackedRepository() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val created = DataStoreSettingsRepository.create(context)

        created.updateAppearance { it.copy(themeMode = ThemeMode.Dark) }

        assertEquals(ThemeMode.Dark, created.current().appearance.themeMode)
        assertEquals(
            ThemeMode.Dark,
            DataStoreSettingsRepository.create(context).current().appearance.themeMode,
        )
    }
}
