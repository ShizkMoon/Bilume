package app.bilume

import android.app.Application

class BilumeApplication : Application() {
    private val containerDelegate = lazy { AppContainer(this) }
    val container: AppContainer by containerDelegate

    override fun onCreate() {
        super.onCreate()
        // AppContainer construction stays lightweight; heavy subsystems and auth restoration
        // warm up on the application scope so the first frame can compose the launch shell.
        container.warmUp()
    }

    override fun onTerminate() {
        if (containerDelegate.isInitialized()) {
            containerDelegate.value.close()
        }
        super.onTerminate()
    }
}
