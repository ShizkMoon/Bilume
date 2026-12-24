package app.bilume

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BootstrapCoordinatorTest {
    @Test
    fun `warm up runs steps once and marks ready`() = runTest {
        val counts = mutableMapOf<String, Int>()
        val coordinator = BootstrapCoordinator(
            scope = this,
            steps = listOf(
                BootstrapStep("settings") { counts.merge("settings", 1, Int::plus) },
                BootstrapStep("repositories") { counts.merge("repositories", 1, Int::plus) },
            ),
        )

        assertFalse(coordinator.ready.value)

        coordinator.start()
        coordinator.start()
        advanceUntilIdle()

        assertEquals(mapOf("settings" to 1, "repositories" to 1), counts)
        assertTrue(coordinator.ready.value)
    }

    @Test
    fun `independent steps run in parallel while dependents wait`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val coordinator = BootstrapCoordinator(
            scope = this,
            steps = listOf(
                BootstrapStep("network") {
                    events += "network:start"
                    gate.await()
                    events += "network:finish"
                },
                BootstrapStep("settings") { events += "settings" },
                BootstrapStep("repositories", dependsOn = setOf("settings", "network")) {
                    events += "repositories"
                },
                BootstrapStep("auth", dependsOn = setOf("network")) { events += "auth" },
            ),
        )

        coordinator.start()
        advanceUntilIdle()

        assertTrue("network:start" in events)
        assertTrue("settings" in events)
        assertFalse("network:finish" in events)
        assertFalse("auth" in events)
        assertFalse("repositories" in events)
        assertFalse(coordinator.ready.value)

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue("network:finish" in events)
        assertTrue("auth" in events)
        assertTrue("repositories" in events)
        assertTrue(events.indexOf("network:finish") < events.indexOf("auth"))
        assertTrue(events.indexOf("network:finish") < events.indexOf("repositories"))
        assertTrue(events.indexOf("settings") < events.indexOf("repositories"))
        assertTrue(coordinator.ready.value)
    }

    @Test
    fun `failing step does not stop siblings or dependents and still marks ready`() = runTest {
        val ran = mutableListOf<String>()
        val coordinator = BootstrapCoordinator(
            scope = this,
            steps = listOf(
                BootstrapStep("network") {
                    ran += "network"
                    throw IllegalStateException("network construction failed")
                },
                BootstrapStep("auth", dependsOn = setOf("network")) { ran += "auth" },
                BootstrapStep("settings") { ran += "settings" },
            ),
        )

        coordinator.start()
        advanceUntilIdle()

        assertEquals(setOf("network", "auth", "settings"), ran.toSet())
        assertEquals(3, ran.size)
        assertTrue(coordinator.ready.value)
    }

    @Test
    fun `failed step retries in the background before dependents run`() = runTest {
        var attempts = 0
        val ran = mutableListOf<String>()
        val coordinator = BootstrapCoordinator(
            scope = this,
            steps = listOf(
                BootstrapStep("network", maxAttempts = 2) {
                    attempts += 1
                    if (attempts == 1) throw IllegalStateException("transient failure")
                },
                BootstrapStep("auth", dependsOn = setOf("network")) { ran += "auth" },
            ),
        )

        coordinator.start()
        advanceUntilIdle()

        assertEquals(2, attempts)
        assertEquals(listOf("auth"), ran)
        assertTrue(coordinator.ready.value)
    }

    @Test
    fun `retries stop at max attempts and still mark ready`() = runTest {
        var attempts = 0
        val ran = mutableListOf<String>()
        val coordinator = BootstrapCoordinator(
            scope = this,
            steps = listOf(
                BootstrapStep("network", maxAttempts = 3) {
                    attempts += 1
                    throw IllegalStateException("persistent failure")
                },
                BootstrapStep("auth", dependsOn = setOf("network")) { ran += "auth" },
                BootstrapStep("settings") { ran += "settings" },
            ),
        )

        coordinator.start()
        advanceUntilIdle()

        assertEquals(3, attempts)
        assertEquals(setOf("auth", "settings"), ran.toSet())
        assertTrue(coordinator.ready.value)
    }

    @Test
    fun `rejects unknown dependencies and cycles before starting`() = runTest {
        assertFailsWith<IllegalArgumentException> {
            BootstrapCoordinator(
                scope = this,
                steps = listOf(BootstrapStep("network", dependsOn = setOf("missing")) {}),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BootstrapCoordinator(
                scope = this,
                steps = listOf(
                    BootstrapStep("a", dependsOn = setOf("b")) {},
                    BootstrapStep("b", dependsOn = setOf("a")) {},
                ),
            )
        }
    }
}
