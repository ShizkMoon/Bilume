package app.bilume.feature.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerBottomBarLayoutTest {

    @Test
    fun `inline speed fits on a 411dp phone at 200 percent font`() {
        // 00:00 measured at labelSmall 2x, 1x pill at 48dp, 411dp minus 16dp row padding.
        assertTrue(
            fitsInlineSpeed(
                availableWidthDp = 395f,
                timeWidthDp = 66f,
                speedButtonWidthDp = 48f,
            ),
        )
    }

    @Test
    fun `inline speed fits on a 411dp phone at 100 percent font`() {
        assertTrue(
            fitsInlineSpeed(
                availableWidthDp = 395f,
                timeWidthDp = 41f,
                speedButtonWidthDp = 48f,
            ),
        )
    }

    @Test
    fun `non compact bars keep the speed pill at 440dp`() {
        assertTrue(
            shouldShowInlineSpeed(
                compactControls = false,
                playerWidthDp = 440f,
                fontScale = 1f,
                timeWidthDp = 400f,
                speedButtonWidthDp = 400f,
            ),
        )
    }

    @Test
    fun `non compact bars keep the speed pill at 520dp`() {
        assertTrue(
            shouldShowInlineSpeed(
                compactControls = false,
                playerWidthDp = 520f,
                fontScale = 1f,
                timeWidthDp = 41f,
                speedButtonWidthDp = 48f,
            ),
        )
    }

    @Test
    fun `first frame before width is measured falls back to font scale`() {
        assertTrue(
            shouldShowInlineSpeed(
                compactControls = true,
                playerWidthDp = 0f,
                fontScale = 1f,
                timeWidthDp = 41f,
                speedButtonWidthDp = 48f,
            ),
        )
        assertFalse(
            shouldShowInlineSpeed(
                compactControls = true,
                playerWidthDp = 0f,
                fontScale = 2f,
                timeWidthDp = 66f,
                speedButtonWidthDp = 48f,
            ),
        )
    }

    @Test
    fun `compact 440dp bar at 200 percent font keeps the speed pill`() {
        assertTrue(
            shouldShowInlineSpeed(
                compactControls = true,
                playerWidthDp = 440f,
                fontScale = 2f,
                timeWidthDp = 66f,
                speedButtonWidthDp = 48f,
            ),
        )
    }

    @Test
    fun `inline speed falls back to overflow when the bar is too narrow`() {
        // 320dp phone minus 16dp padding leaves 304dp; the 200 percent bar needs 354dp.
        assertFalse(
            fitsInlineSpeed(
                availableWidthDp = 304f,
                timeWidthDp = 66f,
                speedButtonWidthDp = 48f,
            ),
        )
    }
}
