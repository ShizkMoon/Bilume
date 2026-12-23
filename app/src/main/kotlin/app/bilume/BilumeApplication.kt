package app.bilume

import android.app.Application
import app.bilume.core.auth.AuthState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class BilumeApplication : Application() {
    private val containerDelegate = lazy { AppContainer(this) }
    val container: AppContainer by containerDelegate

    override fun onCreate() {
        super.onCreate()
        val container = container
        // AppContainer construction stays lightweight; heavy subsystems warm up on the background
        // scope so the first frame can compose the launch shell immediately.
        container.warmUp()
        container.applicationScope.launch {
            try {
                val authRepository = container.authRepository
                authRepository.restore()
                if (authRepository.authState.value is AuthState.LoggedIn) {
                    try {
                        authRepository.refreshCookieIfNeeded()
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Throwable) {
                        // Restore already published the offline/cached state; refresh failures stay non-fatal.
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Failure leaves the lightweight auth state at Unknown and keeps lazy
                // construction available for a later on-demand retry.
            }
        }
    }

    override fun onTerminate() {
        if (containerDelegate.isInitialized()) {
            containerDelegate.value.close()
        }
        super.onTerminate()
    }
}
