package app.bilume

import app.bilume.core.auth.AuthState
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Mirrors the repository-backed auth state into a lightweight app-level flow.
 *
 * The flow exists before the repository is constructed, so the UI and repositories never need
 * to touch the heavy auth graph just to observe login state. [attach] runs once when the real
 * repository becomes available; later updates are forwarded on [scope].
 */
internal class AuthStateBridge(private val scope: CoroutineScope) {
    private val _authState = MutableStateFlow<AuthState>(AuthState.Unknown)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _isLoggedIn = MutableStateFlow(false)
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val attached = AtomicBoolean(false)

    /** 同步发布状态，使首帧 ready 界面立即看到本地恢复结果。 */
    fun publish(state: AuthState) {
        _authState.value = state
        _isLoggedIn.value = state is AuthState.LoggedIn || state is AuthState.Refreshing
    }

    fun attach(source: StateFlow<AuthState>) {
        if (!attached.compareAndSet(false, true)) return
        publish(source.value)
        scope.launch {
            source.collect { state -> publish(state) }
        }
    }
}
