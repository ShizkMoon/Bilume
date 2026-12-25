package app.bilume.core.player.media3

import androidx.media3.exoplayer.source.MediaSource
import app.bilume.core.player.PlayableMedia

/**
 * 离线媒体源装配钩子：由核心离线模块在应用启动时安装，用离线缓存与本地清单构建 [MediaSource]。
 *
 * 播放引擎不直接依赖离线下载模块，避免模块循环依赖。
 */
object Media3OfflineMediaSourceProvider {
    @Volatile
    private var factory: ((PlayableMedia.Offline) -> MediaSource?)? = null

    fun install(factory: ((PlayableMedia.Offline) -> MediaSource?)?) {
        this.factory = factory
    }

    fun create(media: PlayableMedia.Offline): MediaSource? = factory?.invoke(media)
}
