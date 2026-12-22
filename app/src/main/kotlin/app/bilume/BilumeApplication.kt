package app.bilume

import android.app.Application
import app.bilume.core.auth.AuthState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class BilumeApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        container.applicationScope.launch {
            container.authRepository.restore()
            if (container.authRepository.authState.value is AuthState.LoggedIn) {
                try {
                    container.authRepository.refreshCookieIfNeeded()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    // Restore already published the offline/cached state; refresh failures stay non-fatal.
                }
            }
        }
    }

    override fun onTerminate() {
        container.close()
        super.onTerminate()
    }
}
