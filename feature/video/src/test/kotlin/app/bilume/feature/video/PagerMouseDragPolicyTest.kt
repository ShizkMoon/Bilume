package app.bilume.feature.video

import app.bilume.core.designsystem.BilumePointerSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PagerMouseDragPolicyTest {

    @Test
    fun `mouse drag is blocked only in the two pane layout`() {
        assertTrue(shouldBlockPagerMouseDrag(BilumePointerSource.Mouse, twoPane = true))
        assertFalse(shouldBlockPagerMouseDrag(BilumePointerSource.Mouse, twoPane = false))
    }

    @Test
    fun `touch stylus and unknown pointers keep pager dragging`() {
        assertFalse(shouldBlockPagerMouseDrag(BilumePointerSource.Touch, twoPane = true))
        assertFalse(shouldBlockPagerMouseDrag(BilumePointerSource.Stylus, twoPane = true))
        assertFalse(shouldBlockPagerMouseDrag(BilumePointerSource.Unknown, twoPane = true))
    }
}
