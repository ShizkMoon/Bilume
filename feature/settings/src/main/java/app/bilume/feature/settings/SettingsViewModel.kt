package app.bilume.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppResult
import app.bilume.core.data.CacheUsage
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.DanmakuPreferences
import app.bilume.core.datastore.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * Owns the settings screen state. Persistence goes through [SettingsRepository] only; the UI state
 * is rebuilt from the repository's `preferences` flow, so a failed write leaves the committed
 * value visible and [SettingsEffect.SaveFailed] explains why.
 */
class SettingsViewModel(
    private val repository: SettingsRepository,
    private val clearCache: (suspend (CacheClearTarget) -> AppResult<Unit>)? = null,
    private val cacheUsageProvider: (suspend () -> CacheUsage)? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _effects = Channel<SettingsEffect>(Channel.BUFFERED)
    val effects: Flow<SettingsEffect> = _effects.receiveAsFlow()

    private var observeJob: Job? = null

    init {
        observePreferences()
        refreshCacheUsage()
    }

    /** 读取图片缓存与视频流缓存的真实占用。 */
    fun refreshCacheUsage() {
        val provider = cacheUsageProvider ?: return
        viewModelScope.launch {
            val usage = try {
                provider()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                return@launch
            }
            _uiState.value = _uiState.value.copy(cacheUsage = usage)
        }
    }

    /**
     * Persists [transform] and reports failures. Success is observed through the repository flow
     * instead of being assumed here.
     */
    fun onUpdate(transform: (AppPreferences) -> AppPreferences) {
        val current = _uiState.value.preferences
        if (current != null && transform(current) == current) return
        viewModelScope.launch {
            try {
                repository.update(transform)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(revision = _uiState.value.revision + 1)
                _effects.send(SettingsEffect.SaveFailed)
            }
        }
    }

    /** Persists a boolean row backed by a [SettingsEvent.Toggle]. */
    fun onToggle(event: SettingsEvent.Toggle) {
        onEvent(event)
    }

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.SetThemeMode -> onUpdate { prefs ->
                prefs.copy(appearance = prefs.appearance.copy(themeMode = event.mode))
            }

            is SettingsEvent.SetDynamicColor -> onUpdate { prefs ->
                prefs.copy(appearance = prefs.appearance.copy(dynamicColor = event.enabled))
            }

            is SettingsEvent.SetContrast -> onUpdate { prefs ->
                prefs.copy(appearance = prefs.appearance.copy(contrast = event.contrast))
            }

            is SettingsEvent.SetDefaultQuality -> onUpdate { prefs ->
                prefs.copy(playback = prefs.playback.copy(defaultQuality = event.quality))
            }

            is SettingsEvent.SetCodecPreference -> onUpdate { prefs ->
                prefs.copy(playback = prefs.playback.copy(codecPreference = event.codec))
            }

            is SettingsEvent.SetAutoplay -> onUpdate { prefs ->
                prefs.copy(playback = prefs.playback.copy(autoplay = event.enabled))
            }

            is SettingsEvent.SetAutoNext -> onUpdate { prefs ->
                prefs.copy(playback = prefs.playback.copy(autoNext = event.enabled))
            }

            is SettingsEvent.SetPipAutoEnter -> onUpdate { prefs ->
                prefs.copy(playback = prefs.playback.copy(pipAutoEnter = event.enabled))
            }

            is SettingsEvent.SetGesturesEnabled -> onUpdate { prefs ->
                prefs.copy(playback = prefs.playback.copy(gesturesEnabled = event.enabled))
            }

            is SettingsEvent.SetRememberSpeed -> onUpdate { prefs ->
                prefs.copy(playback = prefs.playback.copy(rememberSpeed = event.enabled))
            }

            is SettingsEvent.SetSubtitlesEnabled -> onUpdate { prefs ->
                prefs.copy(subtitles = prefs.subtitles.copy(enabled = event.enabled))
            }

            is SettingsEvent.SetSubtitleLanguage -> onUpdate { prefs ->
                prefs.copy(
                    subtitles = prefs.subtitles.copy(
                        preferredLanguage = event.language?.trim()?.takeIf { it.isNotEmpty() },
                    ),
                )
            }

            is SettingsEvent.SetSubtitleFontScale -> onUpdate { prefs ->
                prefs.copy(subtitles = prefs.subtitles.copy(fontScale = event.scale.coerceIn(0.75f, 2f)))
            }

            is SettingsEvent.SetSubtitleBackgroundOpacity -> onUpdate { prefs ->
                prefs.copy(subtitles = prefs.subtitles.copy(backgroundOpacity = event.opacity.coerceIn(0f, 1f)))
            }

            is SettingsEvent.SetSubtitlePosition -> onUpdate { prefs ->
                prefs.copy(subtitles = prefs.subtitles.copy(position = event.position))
            }

            is SettingsEvent.SetDanmakuEnabled -> onUpdate { prefs ->
                prefs.copy(danmaku = prefs.danmaku.copy(enabled = event.enabled))
            }

            is SettingsEvent.SetDanmakuOpacity -> onUpdate { prefs ->
                prefs.copy(danmaku = prefs.danmaku.copy(opacity = event.opacity.coerceIn(0.2f, 1f)))
            }

            is SettingsEvent.SetDanmakuFontScale -> onUpdate { prefs ->
                prefs.copy(danmaku = prefs.danmaku.copy(fontScale = event.scale.coerceIn(0.75f, 1.5f)))
            }

            is SettingsEvent.SetDanmakuSpeed -> onUpdate { prefs ->
                prefs.copy(danmaku = prefs.danmaku.copy(speed = event.speed.coerceIn(0.5f, 1.5f)))
            }

            is SettingsEvent.SetDanmakuAreaFraction -> onUpdate { prefs ->
                prefs.copy(danmaku = prefs.danmaku.copy(areaFraction = event.fraction.coerceIn(0.25f, 1f)))
            }

            is SettingsEvent.ToggleDanmakuType -> onUpdate { prefs ->
                val blockedTypes = prefs.danmaku.blockedTypes
                val updated = if (event.type in blockedTypes) blockedTypes - event.type else blockedTypes + event.type
                prefs.copy(danmaku = prefs.danmaku.copy(blockedTypes = updated))
            }

            is SettingsEvent.AddBlockedKeyword -> onUpdate { prefs ->
                val keyword = event.keyword.trim()
                val current = prefs.danmaku.blockedKeywords
                if (keyword.isEmpty() ||
                    current.any { it.equals(keyword, ignoreCase = true) } ||
                    current.size >= DanmakuPreferences.MAX_KEYWORDS
                ) {
                    prefs
                } else {
                    prefs.copy(danmaku = prefs.danmaku.copy(blockedKeywords = current + keyword))
                }
            }

            is SettingsEvent.RemoveBlockedKeyword -> onUpdate { prefs ->
                prefs.copy(
                    danmaku = prefs.danmaku.copy(
                        blockedKeywords = prefs.danmaku.blockedKeywords.filterNot { it == event.keyword },
                    ),
                )
            }

            is SettingsEvent.AddBlockedRegex -> onUpdate { prefs ->
                val regex = event.regex.trim()
                val current = prefs.danmaku.blockedRegex
                if (regex.isEmpty() ||
                    regex.length > DanmakuPreferences.MAX_REGEX_LENGTH ||
                    regex in current ||
                    current.size >= DanmakuPreferences.MAX_REGEX ||
                    !isValidRegex(regex)
                ) {
                    prefs
                } else {
                    prefs.copy(danmaku = prefs.danmaku.copy(blockedRegex = current + regex))
                }
            }

            is SettingsEvent.RemoveBlockedRegex -> onUpdate { prefs ->
                prefs.copy(
                    danmaku = prefs.danmaku.copy(
                        blockedRegex = prefs.danmaku.blockedRegex.filterNot { it == event.regex },
                    ),
                )
            }

            is SettingsEvent.AddBlockedColor -> onUpdate { prefs ->
                val color = event.color
                val current = prefs.danmaku.blockedColors
                if (color !in 0..DanmakuPreferences.MAX_RGB || color in current) {
                    prefs
                } else {
                    prefs.copy(danmaku = prefs.danmaku.copy(blockedColors = current + color))
                }
            }

            is SettingsEvent.RemoveBlockedColor -> onUpdate { prefs ->
                prefs.copy(
                    danmaku = prefs.danmaku.copy(
                        blockedColors = prefs.danmaku.blockedColors - event.color,
                    ),
                )
            }

            is SettingsEvent.SetDanmakuMinWeight -> onUpdate { prefs ->
                prefs.copy(danmaku = prefs.danmaku.copy(minWeight = event.weight.coerceIn(0, 10)))
            }

            is SettingsEvent.SetSpecialPoolEnabled -> onUpdate { prefs ->
                val pools = prefs.danmaku.allowedPools
                val updated = if (event.enabled) pools + SPECIAL_POOL_ID else pools - SPECIAL_POOL_ID
                prefs.copy(danmaku = prefs.danmaku.copy(allowedPools = updated))
            }

            is SettingsEvent.SetDanmakuShadow -> onUpdate { prefs ->
                prefs.copy(danmaku = prefs.danmaku.copy(shadow = event.enabled))
            }

            is SettingsEvent.SetSearchHistoryEnabled -> onUpdate { prefs ->
                prefs.copy(privacy = prefs.privacy.copy(searchHistoryEnabled = event.enabled))
            }

            is SettingsEvent.SetPlaybackHistoryEnabled -> onUpdate { prefs ->
                prefs.copy(privacy = prefs.privacy.copy(playbackHistoryEnabled = event.enabled))
            }

            is SettingsEvent.SetCdnOptimizationEnabled -> onUpdate { prefs ->
                prefs.copy(privacy = prefs.privacy.copy(cdnOptimizationEnabled = event.enabled))
            }

            is SettingsEvent.SetDownloadWifiOnly -> onUpdate { prefs ->
                prefs.copy(download = prefs.download.copy(wifiOnly = event.enabled))
            }

            is SettingsEvent.SetMarksEnabled -> onUpdate { prefs ->
                prefs.copy(timeline = prefs.timeline.copy(marksEnabled = event.enabled))
            }

            is SettingsEvent.SetSponsorBlockNodeUrl -> onUpdate { prefs ->
                prefs.copy(timeline = prefs.timeline.copy(sponsorBlockNodeUrl = event.url.trim()))
            }

            is SettingsEvent.SetAutoSkipCategory -> onUpdate { prefs ->
                val categories = prefs.timeline.autoSkipCategories
                val updated = if (event.enabled) categories + event.category else categories - event.category
                prefs.copy(timeline = prefs.timeline.copy(autoSkipCategories = updated))
            }

            is SettingsEvent.SetImageCacheLimitMb -> onUpdate { prefs ->
                prefs.copy(storage = prefs.storage.copy(imageCacheLimitMb = event.limitMb))
            }

            is SettingsEvent.SetVideoCacheLimitMb -> onUpdate { prefs ->
                prefs.copy(storage = prefs.storage.copy(videoCacheLimitMb = event.limitMb))
            }

            is SettingsEvent.ClearCache -> onClearCache(event.target)

            SettingsEvent.RefreshCacheUsage -> refreshCacheUsage()

            SettingsEvent.ResetToDefaults -> resetToDefaults()

            SettingsEvent.RetryLoad -> observePreferences()
        }
    }

    private fun onClearCache(target: CacheClearTarget) {
        viewModelScope.launch {
            val clear = clearCache
            if (clear == null) {
                try {
                    repository.requestCacheClear(target)
                    _effects.send(SettingsEffect.CacheCleared(target))
                    refreshCacheUsage()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    _effects.send(SettingsEffect.OperationFailed)
                }
                return@launch
            }
            val effect = try {
                when (clear(target)) {
                    is AppResult.Success -> SettingsEffect.CacheCleared(target)
                    is AppResult.Failure -> SettingsEffect.CacheClearFailed(target)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                SettingsEffect.CacheClearFailed(target)
            }
            _effects.send(effect)
            if (effect is SettingsEffect.CacheCleared) refreshCacheUsage()
        }
    }

    private fun resetToDefaults() {
        viewModelScope.launch {
            try {
                repository.resetToDefaults()
                _effects.send(SettingsEffect.ResetCompleted)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(revision = _uiState.value.revision + 1)
                _effects.send(SettingsEffect.SaveFailed)
            }
        }
    }

    private fun observePreferences() {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadError = false)
            repository.preferences
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    _uiState.value = _uiState.value.copy(loadError = true, revision = _uiState.value.revision + 1)
                }
                .collect { preferences ->
                    val previous = _uiState.value
                    _uiState.value = SettingsUiState(
                        preferences = preferences,
                        loadError = false,
                        revision = previous.revision + 1,
                        cacheUsage = previous.cacheUsage,
                    )
                }
        }
    }

    private fun isValidRegex(pattern: String): Boolean =
        runCatching { Regex(pattern) }.isSuccess

    companion object {
        /** Pool id flagged as the "special" danmaku pool in the datastore model. */
        private const val SPECIAL_POOL_ID = 1

        fun factory(
            repository: SettingsRepository,
            clearCache: (suspend (CacheClearTarget) -> AppResult<Unit>)? = null,
            cacheUsageProvider: (suspend () -> CacheUsage)? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { SettingsViewModel(repository, clearCache, cacheUsageProvider) }
        }
    }
}
