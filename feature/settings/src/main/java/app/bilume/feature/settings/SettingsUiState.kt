package app.bilume.feature.settings

import androidx.compose.runtime.Immutable
import app.bilume.core.data.CacheUsage
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.ContrastLevel
import app.bilume.core.datastore.DanmakuType
import app.bilume.core.datastore.SkipCategory
import app.bilume.core.datastore.SubtitlePosition
import app.bilume.core.datastore.ThemeMode
import app.bilume.core.datastore.VideoQuality

/**
 * UI state of the settings screen.
 *
 * [preferences] is always the latest value emitted by `SettingsRepository.preferences`; the screen
 * never keeps a second copy of persisted settings. [revision] increases on every repository
 * emission and on a failed write so transient controls (sliders, text fields) resync to the
 * committed value.
 */
@Immutable
data class SettingsUiState(
    val preferences: AppPreferences? = null,
    val loadError: Boolean = false,
    val revision: Long = 0L,
    val cacheUsage: CacheUsage? = null,
) {
    /** True until the first repository emission arrives. */
    val isLoading: Boolean get() = preferences == null && !loadError
}

/** One-shot feedback emitted by [SettingsViewModel]; the screen shows these as snackbars. */
sealed interface SettingsEffect {
    data object SaveFailed : SettingsEffect
    data object OperationFailed : SettingsEffect
    data object ResetCompleted : SettingsEffect
    data class CacheCleared(val target: CacheClearTarget) : SettingsEffect
    data class CacheClearFailed(val target: CacheClearTarget) : SettingsEffect
}

/** User intents handled by [SettingsViewModel.onEvent]. */
sealed interface SettingsEvent {
    /** Marker for rows backed by one boolean preference; routed through [SettingsViewModel.onToggle]. */
    sealed interface Toggle : SettingsEvent

    // Appearance (SET-01)
    data class SetThemeMode(val mode: ThemeMode) : SettingsEvent
    data class SetDynamicColor(val enabled: Boolean) : Toggle
    data class SetContrast(val contrast: ContrastLevel) : SettingsEvent

    // Playback (SET-02)
    data class SetDefaultQuality(val quality: VideoQuality) : SettingsEvent
    data class SetCodecPreference(val codec: CodecPreference) : SettingsEvent
    data class SetAutoplay(val enabled: Boolean) : Toggle
    data class SetAutoNext(val enabled: Boolean) : Toggle
    data class SetPipAutoEnter(val enabled: Boolean) : Toggle
    data class SetGesturesEnabled(val enabled: Boolean) : Toggle
    data class SetRememberSpeed(val enabled: Boolean) : Toggle

    // Subtitles (SET-02)
    data class SetSubtitlesEnabled(val enabled: Boolean) : Toggle
    data class SetSubtitleLanguage(val language: String?) : SettingsEvent
    data class SetSubtitleFontScale(val scale: Float) : SettingsEvent
    data class SetSubtitleBackgroundOpacity(val opacity: Float) : SettingsEvent
    data class SetSubtitlePosition(val position: SubtitlePosition) : SettingsEvent

    // Danmaku (SET-03, DAN-05)
    data class SetDanmakuEnabled(val enabled: Boolean) : Toggle
    data class SetDanmakuOpacity(val opacity: Float) : SettingsEvent
    data class SetDanmakuFontScale(val scale: Float) : SettingsEvent
    data class SetDanmakuSpeed(val speed: Float) : SettingsEvent
    data class SetDanmakuAreaFraction(val fraction: Float) : SettingsEvent
    data class ToggleDanmakuType(val type: DanmakuType) : SettingsEvent
    data class AddBlockedKeyword(val keyword: String) : SettingsEvent
    data class RemoveBlockedKeyword(val keyword: String) : SettingsEvent
    data class AddBlockedRegex(val regex: String) : SettingsEvent
    data class RemoveBlockedRegex(val regex: String) : SettingsEvent
    data class AddBlockedColor(val color: Int) : SettingsEvent
    data class RemoveBlockedColor(val color: Int) : SettingsEvent
    data class SetDanmakuMinWeight(val weight: Int) : SettingsEvent
    data class SetSpecialPoolEnabled(val enabled: Boolean) : Toggle
    data class SetDanmakuShadow(val enabled: Boolean) : Toggle

    // Content and privacy (SET-08)
    data class SetSearchHistoryEnabled(val enabled: Boolean) : Toggle
    data class SetPlaybackHistoryEnabled(val enabled: Boolean) : Toggle
    data class SetCdnOptimizationEnabled(val enabled: Boolean) : Toggle
    data class SetDownloadWifiOnly(val enabled: Boolean) : Toggle
    data class SetMarksEnabled(val enabled: Boolean) : Toggle
    data class SetSponsorBlockNodeUrl(val url: String) : SettingsEvent
    data class SetAutoSkipCategory(val category: SkipCategory, val enabled: Boolean) : Toggle

    // Storage (SET-04) and global actions
    data class SetImageCacheLimitMb(val limitMb: Int) : SettingsEvent
    data class SetVideoCacheLimitMb(val limitMb: Int) : SettingsEvent
    data class ClearCache(val target: CacheClearTarget) : SettingsEvent
    data object RefreshCacheUsage : SettingsEvent
    data object ResetToDefaults : SettingsEvent
    data object RetryLoad : SettingsEvent
}
