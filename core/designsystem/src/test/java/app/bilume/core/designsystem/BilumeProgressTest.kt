package app.bilume.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BilumeProgressTest {
    @Test
    fun `reduce motion uses a static resting progress frame`() {
        assertNull(bilumeRestingProgress(reduceMotion = false))
        assertEquals(BilumeRestingProgress, bilumeRestingProgress(reduceMotion = true))
        assertTrue(BilumeRestingProgress > 0f && BilumeRestingProgress < 1f)
    }
}
