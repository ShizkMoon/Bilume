package app.bilume

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs heavy warm-up steps once on [scope] and publishes when the attempt has finished.
 *
 * A failing step is isolated so later steps still run; lazy fields in [AppContainer] remain
 * uninitialized and can retry on demand. [ready] flips after the attempt even when a step fails,
 * so the UI never stays on the bootstrap shell because of one failed subsystem.
 */
internal class BootstrapCoordinator(
    private val scope: CoroutineScope,
    private val steps: List<() -> Unit>,
) {
    private val started = AtomicBoolean(false)
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            try {
                steps.forEach { step ->
                    try {
                        step()
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Throwable) {
                        // Keep going: lazy delegates can retry failed construction on demand.
                    }
                }
            } finally {
                _ready.value = true
            }
        }
    }
}
