package app.bilume.core.player.media3

import app.bilume.core.network.CdnClient

/**
 * 进程级共享 [CdnClient] 接入点，供无法直接持有 app 容器的组件（如 [PlaybackService]）复用。
 *
 * app 容器在启动时安装返回共享 `network.cdnClient` 的提供者；该客户端归容器所有，
 * 借用它的引擎与服务不得关闭它。容器关闭时清除提供者；测试可安装独立客户端并在结束后清除。
 */
object Media3CdnClientProvider {
    @Volatile
    private var provider: (() -> CdnClient)? = null

    fun install(provider: (() -> CdnClient)?) {
        this.provider = provider
    }

    fun currentOrNull(): CdnClient? = provider?.invoke()
}
