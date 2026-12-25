package app.bilume.feature.settings

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.CacheUsage
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.ContrastLevel
import app.bilume.core.datastore.DanmakuType
import app.bilume.core.datastore.SkipCategory
import app.bilume.core.datastore.StoragePreferences
import app.bilume.core.datastore.SubtitlePosition
import app.bilume.core.datastore.ThemeMode
import app.bilume.core.datastore.VideoQuality
import app.cash.turbine.test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeSettingsRepository
    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeSettingsRepository()
        viewModel = SettingsViewModel(repository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `state starts loading until the repository emits`() = runTest(dispatcher) {
        val freshRepository = FakeSettingsRepository()
        val freshViewModel = SettingsViewModel(freshRepository)
        assertTrue(freshViewModel.uiState.value.isLoading)
        assertNull(freshViewModel.uiState.value.preferences)

        advanceUntilIdle()

        val state = freshViewModel.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.loadError)
        assertEquals(AppPreferences(), state.preferences)
    }

    @Test
    fun `appearance and playback events persist through repository`() = runTest(dispatcher) {
        advanceUntilIdle()

        viewModel.onEvent(SettingsEvent.SetThemeMode(ThemeMode.Dark))
        viewModel.onEvent(SettingsEvent.SetContrast(ContrastLevel.High))
        viewModel.onToggle(SettingsEvent.SetDynamicColor(false))
        viewModel.onEvent(SettingsEvent.SetDefaultQuality(VideoQuality.P1080))
        viewModel.onEvent(SettingsEvent.SetCodecPreference(CodecPreference.Hevc))
        viewModel.onToggle(SettingsEvent.SetAutoplay(false))
        viewModel.onToggle(SettingsEvent.SetAutoNext(false))
        viewModel.onToggle(SettingsEvent.SetPipAutoEnter(true))
        viewModel.onToggle(SettingsEvent.SetGesturesEnabled(false))
        viewModel.onToggle(SettingsEvent.SetRememberSpeed(true))
        advanceUntilIdle()

        val preferences = assertNotNull(viewModel.uiState.value.preferences)
        assertEquals(ThemeMode.Dark, preferences.appearance.themeMode)
        assertEquals(ContrastLevel.High, preferences.appearance.contrast)
        assertFalse(preferences.appearance.dynamicColor)
        assertEquals(VideoQuality.P1080, preferences.playback.defaultQuality)
        assertEquals(CodecPreference.Hevc, preferences.playback.codecPreference)
        assertFalse(preferences.playback.autoplay)
        assertFalse(preferences.playback.autoNext)
        assertTrue(preferences.playback.pipAutoEnter)
        assertFalse(preferences.playback.gesturesEnabled)
        assertTrue(preferences.playback.rememberSpeed)
    }

    @Test
    fun `remember speed toggles and playback speed stays sanitized`() = runTest(dispatcher) {
        advanceUntilIdle()

        val initial = assertNotNull(viewModel.uiState.value.preferences).playback
        assertFalse(initial.rememberSpeed)
        assertEquals(1f, initial.lastSpeed)

        viewModel.onToggle(SettingsEvent.SetRememberSpeed(true))
        advanceUntilIdle()
        assertTrue(assertNotNull(viewModel.uiState.value.preferences).playback.rememberSpeed)

        viewModel.onToggle(SettingsEvent.SetRememberSpeed(false))
        advanceUntilIdle()
        assertFalse(assertNotNull(viewModel.uiState.value.preferences).playback.rememberSpeed)

        repository.updatePlayback { it.copy(rememberSpeed = true, lastSpeed = 5f) }
        advanceUntilIdle()
        val clamped = assertNotNull(viewModel.uiState.value.preferences).playback
        assertTrue(clamped.rememberSpeed)
        assertEquals(2f, clamped.lastSpeed)

        repository.updatePlayback { it.copy(lastSpeed = Float.NaN) }
        advanceUntilIdle()
        assertEquals(1f, assertNotNull(viewModel.uiState.value.preferences).playback.lastSpeed)
    }

    @Test
    fun `subtitle events persist and clamp values`() = runTest(dispatcher) {
        advanceUntilIdle()

        viewModel.onToggle(SettingsEvent.SetSubtitlesEnabled(true))
        viewModel.onEvent(SettingsEvent.SetSubtitleLanguage("ja"))
        viewModel.onEvent(SettingsEvent.SetSubtitleFontScale(5f))
        viewModel.onEvent(SettingsEvent.SetSubtitleBackgroundOpacity(-1f))
        viewModel.onEvent(SettingsEvent.SetSubtitlePosition(SubtitlePosition.Top))
        advanceUntilIdle()

        val subtitles = assertNotNull(viewModel.uiState.value.preferences).subtitles
        assertTrue(subtitles.enabled)
        assertEquals("ja", subtitles.preferredLanguage)
        assertEquals(2f, subtitles.fontScale)
        assertEquals(0f, subtitles.backgroundOpacity)
        assertEquals(SubtitlePosition.Top, subtitles.position)

        viewModel.onEvent(SettingsEvent.SetSubtitleLanguage("  "))
        advanceUntilIdle()

        assertNull(assertNotNull(viewModel.uiState.value.preferences).subtitles.preferredLanguage)
    }

    @Test
    fun `danmaku events persist filters and reject invalid entries`() = runTest(dispatcher) {
        advanceUntilIdle()

        viewModel.onToggle(SettingsEvent.SetDanmakuEnabled(false))
        viewModel.onEvent(SettingsEvent.SetDanmakuOpacity(0.6f))
        viewModel.onEvent(SettingsEvent.SetDanmakuFontScale(1.25f))
        viewModel.onEvent(SettingsEvent.SetDanmakuSpeed(1.2f))
        viewModel.onEvent(SettingsEvent.SetDanmakuAreaFraction(0.5f))
        viewModel.onEvent(SettingsEvent.ToggleDanmakuType(DanmakuType.Advanced))
        viewModel.onEvent(SettingsEvent.ToggleDanmakuType(DanmakuType.Scroll))
        viewModel.onEvent(SettingsEvent.AddBlockedKeyword("剧透"))
        viewModel.onEvent(SettingsEvent.AddBlockedKeyword("Spoiler"))
        viewModel.onEvent(SettingsEvent.AddBlockedKeyword("spoiler"))
        viewModel.onEvent(SettingsEvent.AddBlockedRegex("["))
        viewModel.onEvent(SettingsEvent.AddBlockedRegex("^广告"))
        viewModel.onEvent(SettingsEvent.AddBlockedColor(0xFB7299))
        viewModel.onEvent(SettingsEvent.AddBlockedColor(-1))
        viewModel.onEvent(SettingsEvent.SetDanmakuMinWeight(4))
        viewModel.onToggle(SettingsEvent.SetSpecialPoolEnabled(true))
        viewModel.onToggle(SettingsEvent.SetDanmakuShadow(false))
        advanceUntilIdle()

        val danmaku = assertNotNull(viewModel.uiState.value.preferences).danmaku
        assertFalse(danmaku.enabled)
        assertEquals(0.6f, danmaku.opacity)
        assertEquals(1.25f, danmaku.fontScale)
        assertEquals(1.2f, danmaku.speed)
        assertEquals(0.5f, danmaku.areaFraction)
        assertFalse(DanmakuType.Advanced in danmaku.blockedTypes)
        assertTrue(DanmakuType.Scroll in danmaku.blockedTypes)
        assertEquals(listOf("剧透", "Spoiler"), danmaku.blockedKeywords)
        assertEquals(listOf("^广告"), danmaku.blockedRegex)
        assertEquals(setOf(0xFB7299), danmaku.blockedColors)
        assertEquals(4, danmaku.minWeight)
        assertTrue(1 in danmaku.allowedPools)
        assertFalse(danmaku.shadow)

        viewModel.onEvent(SettingsEvent.RemoveBlockedKeyword("剧透"))
        viewModel.onEvent(SettingsEvent.RemoveBlockedRegex("^广告"))
        viewModel.onEvent(SettingsEvent.RemoveBlockedColor(0xFB7299))
        viewModel.onToggle(SettingsEvent.SetSpecialPoolEnabled(false))
        advanceUntilIdle()

        val cleaned = assertNotNull(viewModel.uiState.value.preferences).danmaku
        assertEquals(listOf("Spoiler"), cleaned.blockedKeywords)
        assertTrue(cleaned.blockedRegex.isEmpty())
        assertTrue(cleaned.blockedColors.isEmpty())
        assertFalse(1 in cleaned.allowedPools)
    }

    @Test
    fun `duplicate or invalid entries do not write to repository`() = runTest(dispatcher) {
        advanceUntilIdle()

        viewModel.onEvent(SettingsEvent.AddBlockedKeyword("剧透"))
        advanceUntilIdle()
        val writesAfterFirstAdd = repository.updateCount

        viewModel.onEvent(SettingsEvent.AddBlockedKeyword("剧透"))
        viewModel.onEvent(SettingsEvent.AddBlockedRegex("["))
        viewModel.onEvent(SettingsEvent.AddBlockedColor(-1))
        advanceUntilIdle()

        assertEquals(writesAfterFirstAdd, repository.updateCount)
        assertEquals(
            listOf("剧透"),
            assertNotNull(viewModel.uiState.value.preferences).danmaku.blockedKeywords,
        )
    }

    @Test
    fun `privacy and timeline events persist`() = runTest(dispatcher) {
        advanceUntilIdle()

        viewModel.onToggle(SettingsEvent.SetSearchHistoryEnabled(false))
        viewModel.onToggle(SettingsEvent.SetPlaybackHistoryEnabled(false))
        viewModel.onToggle(SettingsEvent.SetCdnOptimizationEnabled(false))
        viewModel.onToggle(SettingsEvent.SetMarksEnabled(false))
        viewModel.onEvent(SettingsEvent.SetSponsorBlockNodeUrl("  https://sb.example.com  "))
        viewModel.onToggle(SettingsEvent.SetAutoSkipCategory(SkipCategory.Sponsor, true))
        viewModel.onToggle(SettingsEvent.SetAutoSkipCategory(SkipCategory.Intro, true))
        advanceUntilIdle()

        val preferences = assertNotNull(viewModel.uiState.value.preferences)
        assertFalse(preferences.privacy.searchHistoryEnabled)
        assertFalse(preferences.privacy.playbackHistoryEnabled)
        assertFalse(preferences.privacy.cdnOptimizationEnabled)
        assertFalse(preferences.timeline.marksEnabled)
        assertEquals("https://sb.example.com", preferences.timeline.sponsorBlockNodeUrl)
        assertEquals(
            setOf(SkipCategory.Sponsor, SkipCategory.Intro),
            preferences.timeline.autoSkipCategories,
        )

        viewModel.onToggle(SettingsEvent.SetAutoSkipCategory(SkipCategory.Sponsor, false))
        advanceUntilIdle()

        assertEquals(
            setOf(SkipCategory.Intro),
            assertNotNull(viewModel.uiState.value.preferences).timeline.autoSkipCategories,
        )
    }

    @Test
    fun `storage limits persist and cache clear is requested`() = runTest(dispatcher) {
        advanceUntilIdle()

        viewModel.onEvent(SettingsEvent.SetImageCacheLimitMb(512))
        viewModel.onEvent(SettingsEvent.SetVideoCacheLimitMb(99999))
        advanceUntilIdle()

        val storage = assertNotNull(viewModel.uiState.value.preferences).storage
        assertEquals(512, storage.imageCacheLimitMb)
        assertEquals(StoragePreferences.MAX_CACHE_LIMIT_MB, storage.videoCacheLimitMb)

        viewModel.effects.test {
            viewModel.onEvent(SettingsEvent.ClearCache(CacheClearTarget.ImageCache))
            advanceUntilIdle()
            assertEquals(SettingsEffect.CacheCleared(CacheClearTarget.ImageCache), awaitItem())
        }

        assertEquals(listOf(CacheClearTarget.ImageCache), repository.clearRequestsMade)
        val cleared = assertNotNull(viewModel.uiState.value.preferences).storage
        assertEquals(1L, cleared.clearGenerations[CacheClearTarget.ImageCache])
    }

    @Test
    fun `cache clear failure emits operation failed`() = runTest(dispatcher) {
        advanceUntilIdle()
        repository.failClear = true

        viewModel.effects.test {
            viewModel.onEvent(SettingsEvent.ClearCache(CacheClearTarget.VideoCache))
            advanceUntilIdle()
            assertEquals(SettingsEffect.OperationFailed, awaitItem())
        }

        assertNull(assertNotNull(viewModel.uiState.value.preferences).storage.clearGenerations[CacheClearTarget.VideoCache])
    }

    @Test
    fun `production clear cache callback waits for success before emitting cleared`() = runTest(dispatcher) {
        val targets = mutableListOf<CacheClearTarget>()
        val productionViewModel = SettingsViewModel(
            repository,
            clearCache = { target ->
                targets += target
                AppResult.Success(Unit)
            },
        )
        advanceUntilIdle()

        productionViewModel.effects.test {
            productionViewModel.onEvent(SettingsEvent.ClearCache(CacheClearTarget.ImageCache))
            advanceUntilIdle()
            assertEquals(SettingsEffect.CacheCleared(CacheClearTarget.ImageCache), awaitItem())
            expectNoEvents()
        }

        assertEquals(listOf(CacheClearTarget.ImageCache), targets)
        assertTrue(repository.clearRequestsMade.isEmpty())
    }

    @Test
    fun `production clear cache failure emits CacheClearFailed without success`() = runTest(dispatcher) {
        val productionViewModel = SettingsViewModel(
            repository,
            clearCache = { AppResult.Failure(AppError.NetworkUnavailable) },
        )
        advanceUntilIdle()

        productionViewModel.effects.test {
            productionViewModel.onEvent(SettingsEvent.ClearCache(CacheClearTarget.VideoCache))
            advanceUntilIdle()
            assertEquals(SettingsEffect.CacheClearFailed(CacheClearTarget.VideoCache), awaitItem())
            expectNoEvents()
        }

        assertTrue(repository.clearRequestsMade.isEmpty())
    }

    @Test
    fun `production clear cache exception emits CacheClearFailed`() = runTest(dispatcher) {
        val productionViewModel = SettingsViewModel(
            repository,
            clearCache = { throw IllegalStateException("disk failure") },
        )
        advanceUntilIdle()

        productionViewModel.effects.test {
            productionViewModel.onEvent(SettingsEvent.ClearCache(CacheClearTarget.LocalData))
            advanceUntilIdle()
            assertEquals(SettingsEffect.CacheClearFailed(CacheClearTarget.LocalData), awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun `download wifi only toggles and persists`() = runTest(dispatcher) {
        advanceUntilIdle()
        assertTrue(assertNotNull(viewModel.uiState.value.preferences).download.wifiOnly)

        viewModel.onToggle(SettingsEvent.SetDownloadWifiOnly(false))
        advanceUntilIdle()

        assertFalse(assertNotNull(viewModel.uiState.value.preferences).download.wifiOnly)
        assertEquals(1, repository.updateCount)
    }

    @Test
    fun `cache usage refreshes after clear`() = runTest(dispatcher) {
        var usage = CacheUsage(imageCacheBytes = 2048, videoCacheBytes = 4096)
        val usageViewModel = SettingsViewModel(
            repository = repository,
            clearCache = { AppResult.Success(Unit) },
            cacheUsageProvider = { usage },
        )
        advanceUntilIdle()

        usageViewModel.onEvent(SettingsEvent.RefreshCacheUsage)
        advanceUntilIdle()
        assertEquals(CacheUsage(2048, 4096), usageViewModel.uiState.value.cacheUsage)

        usage = CacheUsage(imageCacheBytes = 0, videoCacheBytes = 512)
        usageViewModel.onEvent(SettingsEvent.ClearCache(CacheClearTarget.ImageCache))
        advanceUntilIdle()
        assertEquals(CacheUsage(0, 512), usageViewModel.uiState.value.cacheUsage)
    }

    @Test
    fun `reset restores defaults and emits reset completed`() = runTest(dispatcher) {
        advanceUntilIdle()

        viewModel.onEvent(SettingsEvent.SetThemeMode(ThemeMode.Dark))
        viewModel.onToggle(SettingsEvent.SetAutoplay(false))
        viewModel.onEvent(SettingsEvent.SetSponsorBlockNodeUrl("https://sb.example.com"))
        advanceUntilIdle()
        assertEquals(ThemeMode.Dark, assertNotNull(viewModel.uiState.value.preferences).appearance.themeMode)

        viewModel.effects.test {
            viewModel.onEvent(SettingsEvent.ResetToDefaults)
            advanceUntilIdle()
            assertEquals(SettingsEffect.ResetCompleted, awaitItem())
        }

        assertEquals(1, repository.resetCount)
        assertEquals(AppPreferences(), viewModel.uiState.value.preferences)
    }

    @Test
    fun `reset failure emits save failed and keeps current preferences`() = runTest(dispatcher) {
        advanceUntilIdle()
        viewModel.onEvent(SettingsEvent.SetThemeMode(ThemeMode.Light))
        advanceUntilIdle()
        val before = viewModel.uiState.value
        repository.failReset = true

        viewModel.effects.test {
            viewModel.onEvent(SettingsEvent.ResetToDefaults)
            advanceUntilIdle()
            assertEquals(SettingsEffect.SaveFailed, awaitItem())
        }

        val after = viewModel.uiState.value
        assertEquals(before.preferences, after.preferences)
        assertTrue(after.revision > before.revision)
    }

    @Test
    fun `update failure emits save failed and keeps committed preferences`() = runTest(dispatcher) {
        advanceUntilIdle()
        val before = viewModel.uiState.value
        repository.failNextUpdate = true

        viewModel.effects.test {
            viewModel.onToggle(SettingsEvent.SetAutoplay(false))
            advanceUntilIdle()
            assertEquals(SettingsEffect.SaveFailed, awaitItem())
        }

        val after = viewModel.uiState.value
        assertTrue(assertNotNull(after.preferences).playback.autoplay)
        assertTrue(after.revision > before.revision)
    }

    @Test
    fun `load failure shows error and retry recovers`() = runTest(dispatcher) {
        val failingRepository = FakeSettingsRepository().apply { failPreferencesReads = true }
        val failingViewModel = SettingsViewModel(failingRepository)
        advanceUntilIdle()

        assertTrue(failingViewModel.uiState.value.loadError)
        assertFalse(failingViewModel.uiState.value.isLoading)
        assertNull(failingViewModel.uiState.value.preferences)

        failingRepository.failPreferencesReads = false
        failingViewModel.onEvent(SettingsEvent.RetryLoad)
        advanceUntilIdle()

        assertFalse(failingViewModel.uiState.value.loadError)
        assertEquals(AppPreferences(), failingViewModel.uiState.value.preferences)
    }
}
