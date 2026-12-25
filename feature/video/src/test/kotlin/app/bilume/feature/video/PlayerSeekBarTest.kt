package app.bilume.feature.video

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerSeekBarTest {

    @Test
    fun `fraction clamps to the duration range`() {
        assertEquals(0f, seekFraction(-10L, 100_000L), 0.0001f)
        assertEquals(0.25f, seekFraction(25_000L, 100_000L), 0.0001f)
        assertEquals(1f, seekFraction(120_000L, 100_000L), 0.0001f)
        assertEquals(0f, seekFraction(50L, 0L), 0.0001f)
    }

    @Test
    fun `fraction converts back to clamped milliseconds`() {
        assertEquals(25_000L, seekPositionMs(0.25f, 100_000L))
        assertEquals(0L, seekPositionMs(-0.5f, 100_000L))
        assertEquals(100_000L, seekPositionMs(1.5f, 100_000L))
        assertEquals(0L, seekPositionMs(0.5f, 0L))
    }

    @Test
    fun `tap fraction removes the thumb inset on both edges`() {
        assertEquals(0f, seekTapFraction(8f, 108f, 8f), 0.0001f)
        assertEquals(0.5f, seekTapFraction(54f, 108f, 8f), 0.0001f)
        assertEquals(1f, seekTapFraction(100f, 108f, 8f), 0.0001f)
        assertEquals(0f, seekTapFraction(50f, 10f, 8f), 0.0001f)
    }

    @Test
    fun `relative drag adds pixel delta over the usable span`() {
        assertEquals(0.4f, seekDragFraction(0.25f, 15f, 100f), 0.0001f)
        assertEquals(1f, seekDragFraction(0.9f, 50f, 100f), 0.0001f)
        assertEquals(0f, seekDragFraction(0.1f, -50f, 100f), 0.0001f)
        assertEquals(0.3f, seekDragFraction(0.3f, 20f, 0f), 0.0001f)
    }

    @Test
    fun `track height and thumb radius match the active state`() {
        assertEquals(4f, seekTrackHeightDp(active = false), 0.0001f)
        assertEquals(6f, seekTrackHeightDp(active = true), 0.0001f)
        assertEquals(5f, seekThumbRadiusDp(dragging = false), 0.0001f)
        assertEquals(8f, seekThumbRadiusDp(dragging = true), 0.0001f)
    }

    @Test
    fun `keyboard targets step left and right and jump to home and end`() {
        assertEquals(55_000L, seekKeyboardTarget(Key.DirectionLeft, 60_000L, 100_000L))
        assertEquals(65_000L, seekKeyboardTarget(Key.DirectionRight, 60_000L, 100_000L))
        assertEquals(0L, seekKeyboardTarget(Key.DirectionLeft, 1_000L, 100_000L))
        assertEquals(100_000L, seekKeyboardTarget(Key.DirectionRight, 99_000L, 100_000L))
        assertEquals(0L, seekKeyboardTarget(Key.MoveHome, 60_000L, 100_000L))
        assertEquals(100_000L, seekKeyboardTarget(Key.MoveEnd, 60_000L, 100_000L))
        assertNull(seekKeyboardTarget(Key.Spacebar, 60_000L, 100_000L))
        assertNull(seekKeyboardTarget(Key.DirectionLeft, 60_000L, 0L))
    }

    @Test
    fun `bubble position stays inside the track container`() {
        assertEquals(0, seekBubbleX(centerPx = 2f, bubbleWidthPx = 60, containerWidthPx = 200))
        assertEquals(70, seekBubbleX(centerPx = 100f, bubbleWidthPx = 60, containerWidthPx = 200))
        assertEquals(140, seekBubbleX(centerPx = 198f, bubbleWidthPx = 60, containerWidthPx = 200))
        assertEquals(0, seekBubbleX(centerPx = 100f, bubbleWidthPx = 60, containerWidthPx = 40))
    }
}
