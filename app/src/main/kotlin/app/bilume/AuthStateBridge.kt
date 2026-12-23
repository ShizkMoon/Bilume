package app.bilume

import app.bilume.core.auth.AuthState
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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

    val isLoggedIn: StateFlow<Boolean> = authState
        .map { state -> state is AuthState.LoggedIn }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = false,
        )

    private val attached = AtomicBoolean(false)

    fun attach(source: StateFlow<AuthState>) {
        if (!attached.compareAndSet(false, true)) return
        _authState.value = source.value
        scope.launch {
            source.collect { state -> _authState.value = state }
        }
    }
}
