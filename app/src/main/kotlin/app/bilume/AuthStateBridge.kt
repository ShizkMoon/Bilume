package app.bilume

import app.bilume.core.auth.AuthState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Mirrors the repository-backed auth state into a lightweight app-level flow.
 *
 * The flow exists before the repository is constructed, so the UI and repositories never need
 * to touch the heavy auth graph just to observe login state. [attach] runs once when the real
 * repository becomes available; later updates are forwarded on [scope].
 *
 * 所有发布串行化到同一把锁；attach 之后以已挂载的 source 为权威，异步 collector 的过期发射
 * 不会覆盖更新的同步发布。[isLoggedIn] 由 [authState] 同步派生，两个流永远一致。
 */
internal class AuthStateBridge(private val scope: CoroutineScope) {
    private val lock = Any()
    private val _authState = MutableStateFlow<AuthState>(AuthState.Unknown)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    val isLoggedIn: StateFlow<Boolean> = object : StateFlow<Boolean> {
        override val value: Boolean
            get() = authState.value.isLoggedIn()

        override val replayCache: List<Boolean>
            get() = listOf(value)

        override suspend fun collect(collector: FlowCollector<Boolean>): Nothing {
            authState.map { it.isLoggedIn() }.distinctUntilChanged().collect(collector)
            throw IllegalStateException("StateFlow collection completed")
        }
    }

    private var attached: StateFlow<AuthState>? = null

    /** 同步发布状态，使首帧 ready 界面立即看到本地恢复结果。 */
    fun publish(state: AuthState) {
        synchronized(lock) {
            val source = attached
            if (source != null && source.value != state) return
            _authState.value = state
        }
    }

    fun attach(source: StateFlow<AuthState>) {
        synchronized(lock) {
            if (attached != null) return
            attached = source
            _authState.value = source.value
        }
        scope.launch {
            source.collect { state -> publishFromSource(source, state) }
        }
    }

    private fun publishFromSource(source: StateFlow<AuthState>, state: AuthState) {
        synchronized(lock) {
            if (attached !== source) return
            // source 已前进到更新值时丢弃迟到的旧发射，由后续最新发射收敛。
            if (source.value != state) return
            _authState.value = state
        }
    }
}

private fun AuthState.isLoggedIn(): Boolean = this is AuthState.LoggedIn || this is AuthState.Refreshing
