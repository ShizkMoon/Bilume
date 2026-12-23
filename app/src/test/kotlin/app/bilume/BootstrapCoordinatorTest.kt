package app.bilume

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BootstrapCoordinatorTest {
    @Test
    fun `warm up runs steps once and marks ready`() = runTest {
        val ran = mutableListOf<String>()
        val coordinator = BootstrapCoordinator(
            scope = this,
            steps = listOf(
                { ran += "settings" },
                { ran += "repositories" },
            ),
        )

        assertFalse(coordinator.ready.value)

        coordinator.start()
        coordinator.start()
        advanceUntilIdle()

        assertEquals(listOf("settings", "repositories"), ran)
        assertTrue(coordinator.ready.value)
    }

    @Test
    fun `failing step does not stop later steps and still marks ready`() = runTest {
        val ran = mutableListOf<String>()
        val coordinator = BootstrapCoordinator(
            scope = this,
            steps = listOf(
                { ran += "settings" },
                {
                    ran += "network"
                    throw IllegalStateException("network construction failed")
                },
                { ran += "repositories" },
            ),
        )

        coordinator.start()
        advanceUntilIdle()

        assertEquals(listOf("settings", "network", "repositories"), ran)
        assertTrue(coordinator.ready.value)
    }
}
