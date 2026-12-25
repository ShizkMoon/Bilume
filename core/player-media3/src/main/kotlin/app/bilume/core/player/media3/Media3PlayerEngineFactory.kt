package app.bilume.core.player.media3

import android.content.Context
import app.bilume.core.network.CdnClient
import java.io.File

/**
 * 统一创建 [Media3PlayerEngine] 的入口。
 *
 * 引擎内部的 [Media3CacheRegistry] 按缓存目录共享单例缓存，因此视频页与番剧页都通过这里创建时，
 * 不需要各自持有工厂即可获得同一份缓存租约与释放排队语义。
 *
 * 应用播放路径应传入共享 [CdnClient]；引擎只借用该客户端，释放时不关闭。仅当未提供客户端时，
 * 引擎才自行创建并拥有默认 [CdnClient]（供测试或独立调用使用）。
 */
object Media3PlayerEngineFactory {
    fun create(
        context: Context,
        config: Media3PlayerConfig = Media3PlayerConfig(),
        cdnClient: CdnClient? = null,
        cacheDirectory: File? = null,
    ): Media3PlayerEngine = Media3PlayerEngine(
        context = context,
        config = config,
        cdnClient = cdnClient,
        cacheDirectory = cacheDirectory,
    )
}
