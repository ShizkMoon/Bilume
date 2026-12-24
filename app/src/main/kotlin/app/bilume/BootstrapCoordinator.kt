package app.bilume

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One node in the background warm-up graph.
 *
 * [dependsOn] names steps that must finish (successfully or not) before this step runs.
 * Independent steps run concurrently. A failing step is isolated: it is retried in the
 * background up to [maxAttempts] total attempts, its dependents still get their attempt, and
 * [BootstrapCoordinator.ready] still flips so the UI cannot stay on the bootstrap shell.
 */
internal data class BootstrapStep(
    val name: String,
    val dependsOn: Set<String> = emptySet(),
    val maxAttempts: Int = 1,
    val execute: suspend () -> Unit,
)

/**
 * Validates the step graph and returns [steps] when every dependency exists and the graph is
 * acyclic. A cycle would leave the coordinator waiting forever, so it is rejected eagerly.
 */
internal fun validateBootstrapSteps(steps: List<BootstrapStep>): List<BootstrapStep> {
    val names = steps.map { it.name }
    val uniqueNames = names.toSet()
    require(uniqueNames.size == names.size) { "Bootstrap step names must be unique" }

    steps.forEach { step ->
        require(step.name.isNotBlank()) { "Bootstrap step name must not be blank" }
        require(step.maxAttempts >= 1) {
            "Bootstrap step '${step.name}' must attempt at least once"
        }
        val unknown = step.dependsOn - uniqueNames
        require(unknown.isEmpty()) {
            "Bootstrap step '${step.name}' depends on unknown step(s): " +
                unknown.sorted().joinToString()
        }
    }

    val remaining = steps.associate { step -> step.name to step.dependsOn.toMutableSet() }.toMutableMap()
    val ready = ArrayDeque(remaining.filterValues { it.isEmpty() }.keys.sorted())
    var visited = 0
    while (ready.isNotEmpty()) {
        val name = ready.removeFirst()
        visited += 1
        remaining.remove(name)
        for ((other, dependencies) in remaining) {
            if (dependencies.remove(name) && dependencies.isEmpty()) {
                ready.addLast(other)
            }
        }
    }
    require(visited == steps.size) { "Bootstrap steps contain a dependency cycle" }
    return steps
}

/**
 * Runs heavy warm-up steps once on [scope] following their dependency graph and publishes
 * when the attempt has finished.
 *
 * Each step catches its own failure (after its bounded retries), so a failed step never cancels
 * siblings. Lazy fields in [AppContainer] remain uninitialized and can retry on demand.
 * [ready] flips after every step has finished or failed, so one broken subsystem never keeps
 * the UI on the bootstrap shell.
 */
internal class BootstrapCoordinator(
    private val scope: CoroutineScope,
    steps: List<BootstrapStep>,
) {
    private val steps: List<BootstrapStep> = validateBootstrapSteps(steps)
    private val started = AtomicBoolean(false)
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            try {
                val completed = steps.associate { it.name to CompletableDeferred<Unit>() }
                coroutineScope {
                    for (step in steps) {
                        launch {
                            try {
                                for (dependency in step.dependsOn) {
                                    completed.getValue(dependency).await()
                                }
                                runStep(step)
                            } finally {
                                completed.getValue(step.name).complete(Unit)
                            }
                        }
                    }
                }
            } finally {
                _ready.value = true
            }
        }
    }

    private suspend fun runStep(step: BootstrapStep) {
        var attempt = 0
        while (attempt < step.maxAttempts) {
            attempt += 1
            try {
                step.execute()
                return
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Retry in the background; the final failure leaves the lazy delegate retryable.
            }
        }
    }
}
