package app.bilume.feature.settings

import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.SettingsRepository
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/** In-memory [SettingsRepository] with switchable failures for ViewModel tests. */
class FakeSettingsRepository(
    initial: AppPreferences = AppPreferences(),
) : SettingsRepository {

    private val state = MutableStateFlow(initial.sanitized())
    private val _clearRequests = MutableSharedFlow<CacheClearTarget>(extraBufferCapacity = 16)

    override val preferences: Flow<AppPreferences> = flow {
        if (failPreferencesReads) throw IOException("fake preferences read failure")
        emitAll(state)
    }

    override val clearRequests: SharedFlow<CacheClearTarget> = _clearRequests

    var failPreferencesReads: Boolean = false
    var failNextUpdate: Boolean = false
    var failClear: Boolean = false
    var failReset: Boolean = false

    var updateCount: Int = 0
        private set
    var resetCount: Int = 0
        private set
    val clearRequestsMade: MutableList<CacheClearTarget> = mutableListOf()

    override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        updateCount++
        if (failNextUpdate) {
            failNextUpdate = false
            throw IOException("fake update failure")
        }
        state.value = transform(state.value).sanitized()
    }

    override suspend fun requestCacheClear(target: CacheClearTarget) {
        clearRequestsMade += target
        if (failClear) {
            failClear = false
            throw IOException("fake clear failure")
        }
        state.value = state.value.copy(
            storage = state.value.storage.copy(
                clearGenerations = state.value.storage.clearGenerations +
                    (target to (state.value.storage.clearGenerations[target] ?: 0L) + 1L),
            ),
        )
        _clearRequests.emit(target)
    }

    override suspend fun resetToDefaults() {
        resetCount++
        if (failReset) {
            failReset = false
            throw IOException("fake reset failure")
        }
        update { AppPreferences() }
    }

    fun publish(preferences: AppPreferences) {
        state.value = preferences.sanitized()
    }
}
