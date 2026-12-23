package app.bilume.theme

import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.AppearancePreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.PlaybackPreferences
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.datastore.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ThemeStateFlowTest {
    @Test
    fun `theme flow emits only when appearance changes`() = runTest {
        val preferences = MutableStateFlow(AppPreferences())
        val repository = FakeSettingsRepository(preferences)
        val emissions = mutableListOf<BilumeAppThemeState>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.themeStateFlow().collect { state -> emissions += state }
        }

        preferences.value = AppPreferences(playback = PlaybackPreferences(autoplay = false))
        val darkAppearance = AppearancePreferences(themeMode = ThemeMode.Dark)
        preferences.value = AppPreferences(appearance = darkAppearance)
        preferences.value = AppPreferences(
            appearance = darkAppearance,
            playback = PlaybackPreferences(autoNext = false),
        )

        job.cancel()
        assertEquals(
            listOf(
                BilumeAppThemeState(),
                BilumeAppThemeState(darkTheme = true),
            ),
            emissions,
        )
    }
}

private class FakeSettingsRepository(
    override val preferences: StateFlow<AppPreferences>,
) : SettingsRepository {
    override val clearRequests = MutableSharedFlow<CacheClearTarget>()

    override suspend fun update(transform: (AppPreferences) -> AppPreferences) = Unit

    override suspend fun requestCacheClear(target: CacheClearTarget) = Unit
}
