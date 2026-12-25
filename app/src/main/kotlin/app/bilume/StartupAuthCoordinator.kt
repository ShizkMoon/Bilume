package app.bilume

import app.bilume.core.auth.AuthState
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 启动阶段的登录态协调器。
 *
 * 先用本地会话与 Cookie 同步发布状态，让首页与骨架尽早可用；远端 nav 校验在后台只启动一次，
 * 完成后再刷新登录态与资料。远端耗时或失败都不阻塞启动，也不会覆盖本地已发布状态。
 */
internal class StartupAuthCoordinator(
    private val scope: CoroutineScope,
    private val loadLocal: suspend () -> AuthState,
    private val verifyRemote: suspend () -> AuthState,
    private val publish: (AuthState) -> Unit,
    private val onRemoteVerified: (AuthState) -> Unit = {},
) {
    private val remoteStarted = AtomicBoolean(false)

    suspend fun restoreLocal(): AuthState {
        val state = loadLocal()
        publish(state)
        return state
    }

    fun startRemoteVerification() {
        if (!remoteStarted.compareAndSet(false, true)) return
        scope.launch {
            try {
                val state = verifyRemote()
                publish(state)
                onRemoteVerified(state)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // 远端校验失败时保留本地状态，下次操作或刷新再重试。
            }
        }
    }
}
