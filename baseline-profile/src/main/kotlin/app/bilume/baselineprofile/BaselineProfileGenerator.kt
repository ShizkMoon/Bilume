package app.bilume.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val AppPackage = "app.bilume"
private const val PlaybackTransitionTimeoutMs = 8_000L
private const val PlayerReadyTimeoutMs = 5_000L

/** Generates baseline profiles for `:app` on a device or emulator. */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startupProfile() {
        rule.collect(packageName = AppPackage, includeInStartupProfile = true) {
            launchHome()
        }
    }

    @Test
    fun homeFeedScrollProfile() {
        rule.collect(packageName = AppPackage, includeInStartupProfile = false) {
            launchHome()
            requireVideoCardOrSkip(device)
            device.pause(500)
            repeat(3) { index ->
                assertTrue(
                    "Home feed swipe ${index + 1} was rejected by UiDevice",
                    device.swipeFeedUp(),
                )
                device.pause(700)
            }
        }
    }

    @Test
    fun videoPlaybackProfile() {
        rule.collect(packageName = AppPackage, includeInStartupProfile = false) {
            launchHome()
            openFirstVideo(device)
            exercisePlayPause(device)
        }
    }

    @Test
    fun videoDanmakuProfile() {
        rule.collect(packageName = AppPackage, includeInStartupProfile = false) {
            launchHome()
            openFirstVideo(device)
            openSendDanmakuSheet(device)
        }
    }

    @Test
    fun commentsPanelProfile() {
        rule.collect(packageName = AppPackage, includeInStartupProfile = false) {
            launchHome()
            openFirstVideo(device)
            openCommentsSheet(device)
        }
    }
}

private fun MacrobenchmarkScope.launchHome() {
    pressHome()
    startActivityAndWait()
    requireVisibleDesc(
        device,
        AppUiDescriptions.HomeSearch,
        HomeReadyTimeoutMs,
        "Home screen top bar was not reached within ${HomeReadyTimeoutMs}ms",
    )
}

private fun requireVisibleDesc(
    device: UiDevice,
    description: String,
    timeoutMs: Long,
    message: String,
): UiObject2 {
    val node = device.awaitVisibleDesc(description, timeoutMs)
    assertNotNull(message, node)
    return requireNotNull(node)
}

private fun requireVideoCardOrSkip(device: UiDevice): UiObject2 {
    val card = device.awaitVideoCard(FeedContentTimeoutMs)
    Assume.assumeTrue(
        "Home feed content did not load within ${FeedContentTimeoutMs}ms; skipping this journey.",
        card != null,
    )
    return requireNotNull(card)
}

private fun openFirstVideo(device: UiDevice) {
    val card = requireVideoCardOrSkip(device)
    assertTrue("Home video card could not be clicked (empty visible bounds)", card.clickVisible())
    requireVisibleDesc(
        device,
        AppUiDescriptions.Back,
        PageOpenTimeoutMs,
        "Video page did not open (missing back control)",
    )
    device.pause(500)
}

private fun exercisePlayPause(device: UiDevice) {
    assertTrue("Player controls could not be revealed", device.revealPlayerControls())
    var pause = device.awaitVisibleDesc(AppUiDescriptions.Pause, PlayerReadyTimeoutMs)
    if (pause == null) {
        val play = device.awaitVisibleDesc(AppUiDescriptions.Play, 1_500L)
        Assume.assumeTrue(
            "Player play/pause control is unavailable (player not ready); skipping playback profile.",
            play != null,
        )
        assertTrue("Play control could not be clicked", requireNotNull(play).clickVisible())
        pause = device.awaitVisibleDesc(AppUiDescriptions.Pause, PlaybackTransitionTimeoutMs)
        Assume.assumeTrue(
            "Player did not reach the playing state; skipping playback profile.",
            pause != null,
        )
    }
    assertTrue("Pause control could not be clicked", requireNotNull(pause).clickVisible())
    val paused = device.awaitVisibleDesc(AppUiDescriptions.Play, PlaybackTransitionTimeoutMs)
    assertNotNull("Playback did not pause after tapping pause", paused)
    device.pause(2_000)
    assertTrue(
        "Player controls could not be revealed while paused",
        device.revealPlayerControls(),
    )
    val playAgain = requireVisibleDesc(
        device,
        AppUiDescriptions.Play,
        1_500L,
        "Play control is missing while paused",
    )
    assertTrue("Play control could not be clicked", playAgain.clickVisible())
    val resumed = device.awaitVisibleDesc(AppUiDescriptions.Pause, PlaybackTransitionTimeoutMs)
    assertNotNull("Playback did not resume after tapping play", resumed)
    device.pause(2_000)
}

private fun openSendDanmakuSheet(device: UiDevice) {
    assertTrue("Player controls could not be revealed", device.revealPlayerControls())
    var send = device.awaitVisibleDesc(AppUiDescriptions.SendDanmaku, 1_500L)
    if (send == null) {
        assertTrue("Player controls could not be revealed for danmaku", device.revealPlayerControls())
        send = device.awaitVisibleDesc(AppUiDescriptions.SendDanmaku, 1_500L)
    }
    Assume.assumeTrue(
        "Send-danmaku control is not visible on this screen; skipping danmaku panel profile.",
        send != null,
    )
    assertTrue("Send-danmaku control could not be clicked", requireNotNull(send).clickVisible())
    requireVisibleDesc(
        device,
        AppUiDescriptions.CloseSendDanmaku,
        PageOpenTimeoutMs,
        "Send-danmaku sheet did not open",
    )
    device.pause(1_000)
    val close = requireVisibleDesc(
        device,
        AppUiDescriptions.CloseSendDanmaku,
        1_500L,
        "Close send-danmaku control disappeared while the sheet was open",
    )
    assertTrue("Close send-danmaku control could not be clicked", close.clickVisible())
    assertTrue(
        "Send-danmaku sheet did not close",
        device.awaitDescGone(AppUiDescriptions.CloseSendDanmaku, PageOpenTimeoutMs),
    )
    device.pause(500)
}

private fun openCommentsSheet(device: UiDevice) {
    device.pause(1_000)
    when (device.scrollUntilVisibleDesc(AppUiDescriptions.OpenComments, maxSwipes = 4)) {
        ScrollOutcome.SWIPE_FAILED -> fail(
            "Video detail swipe was rejected while looking for the comment entry",
        )
        ScrollOutcome.NOT_FOUND -> Assume.assumeTrue(
            "Comment entry is unavailable (video detail/network prerequisite); skipping comments profile.",
            false,
        )
        ScrollOutcome.FOUND -> Unit
    }
    val entry = requireVisibleDesc(
        device,
        AppUiDescriptions.OpenComments,
        2_000L,
        "Comment entry is not visible after scrolling",
    )
    assertTrue("Comment entry could not be clicked", entry.clickVisible())
    requireVisibleDesc(
        device,
        AppUiDescriptions.CloseComments,
        PageOpenTimeoutMs,
        "Comment sheet did not open",
    )
    device.pause(1_000)
    val close = requireVisibleDesc(
        device,
        AppUiDescriptions.CloseComments,
        1_500L,
        "Close-comments control disappeared while the sheet was open",
    )
    assertTrue("Close-comments control could not be clicked", close.clickVisible())
    assertTrue(
        "Comment sheet did not close",
        device.awaitDescGone(AppUiDescriptions.CloseComments, PageOpenTimeoutMs),
    )
    device.pause(500)
}
