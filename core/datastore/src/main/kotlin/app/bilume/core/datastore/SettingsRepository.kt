package app.bilume.core.datastore

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf

/**
 * 设置读写契约（SET-01..SET-08）。实现见 [DataStoreSettingsRepository]，测试可提供内存 fake。
 *
 * 读取通过 [preferences] 流式订阅；写入通过 [update] 或其按领域拆分的方法完成。
 */
interface SettingsRepository {
    val preferences: Flow<AppPreferences>

    /** 一次性缓存/数据清理请求；进程内订阅者收到后执行实际清理。 */
    val clearRequests: SharedFlow<CacheClearTarget>

    suspend fun current(): AppPreferences = preferences.first()

    suspend fun update(transform: (AppPreferences) -> AppPreferences)

    suspend fun updateAppearance(transform: (AppearancePreferences) -> AppearancePreferences) {
        update { it.copy(appearance = transform(it.appearance)) }
    }

    suspend fun updatePlayback(transform: (PlaybackPreferences) -> PlaybackPreferences) {
        update { it.copy(playback = transform(it.playback)) }
    }

    suspend fun updateSubtitles(transform: (SubtitlePreferences) -> SubtitlePreferences) {
        update { it.copy(subtitles = transform(it.subtitles)) }
    }

    suspend fun updateDanmaku(transform: (DanmakuPreferences) -> DanmakuPreferences) {
        update { it.copy(danmaku = transform(it.danmaku)) }
    }

    suspend fun updatePrivacy(transform: (PrivacyPreferences) -> PrivacyPreferences) {
        update { it.copy(privacy = transform(it.privacy)) }
    }

    suspend fun updateStorage(transform: (StoragePreferences) -> StoragePreferences) {
        update { it.copy(storage = transform(it.storage)) }
    }

    suspend fun updateDownload(transform: (DownloadPreferences) -> DownloadPreferences) {
        update { it.copy(download = transform(it.download)) }
    }

    suspend fun updateTimeline(transform: (TimelinePreferences) -> TimelinePreferences) {
        update { it.copy(timeline = transform(it.timeline)) }
    }

    suspend fun updateHome(transform: (HomePreferences) -> HomePreferences) {
        update { it.copy(home = transform(it.home)) }
    }

    /**
     * 触发清理 [target] 对应的缓存或本地数据；持久化递增代数并通知 [clearRequests]。
     */
    suspend fun requestCacheClear(target: CacheClearTarget)

    suspend fun resetToDefaults() {
        update { AppPreferences() }
    }

    /** 已保存的 Emby 源配置；未配置或未提供实现时为 null。 */
    val embyConfig: Flow<EmbyConfig?> get() = flowOf(null)

    /** 弹弹play 凭证配置；未配置或未提供实现时为 null。 */
    val dandanplayConfig: Flow<DandanplayConfig?> get() = flowOf(null)

    /** 保存或清除（传 null）Emby 配置；返回是否落盘成功。 */
    suspend fun saveEmbyConfig(config: EmbyConfig?): Boolean = false

    /** 保存或清除（传 null）弹弹play 配置；返回是否落盘成功。 */
    suspend fun saveDandanplayConfig(config: DandanplayConfig?): Boolean = false
}
