package app.bilume.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val AppPackage = "app.bilume"
private const val PlaybackTransitionTimeoutMs = 15_000L
internal const val PromptDismissTimeoutMs = 5_000L
private const val PlayerMoreMenuTimeoutMs = 15_000L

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
            scrollHomeFeed(device)
        }
    }

    @Test
    fun videoPlaybackProfile() {
        rule.collect(packageName = AppPackage, includeInStartupProfile = false) {
            launchHome()
            val geometry = openFirstVideo(device)
            exercisePlayPause(device, geometry)
            leaveVideoAndVisitSettingsAndDownloads(device)
        }
    }

    @Test
    fun videoDanmakuProfile() {
        rule.collect(packageName = AppPackage, includeInStartupProfile = false) {
            launchHome()
            val geometry = openVideoDetailWithPlayer(device)
            openDanmakuSettings(device, geometry)
            leaveVideo(device)
        }
    }

    @Test
    fun commentsPanelProfile() {
        rule.collect(packageName = AppPackage, includeInStartupProfile = false) {
            launchHome()
            openVideoDetail(device)
            browseCommentsAndScroll(device)
            leaveVideo(device)
        }
    }
}

private fun MacrobenchmarkScope.launchHome() {
    pressHome()
    startActivityAndWait()
    requireVisibleText(
        device,
        AppUiText.HomeSearch,
        HomeReadyTimeoutMs,
        "Home search entry was not reached within ${HomeReadyTimeoutMs}ms",
    )
}

private fun requireVisibleText(
    device: UiDevice,
    text: String,
    timeoutMs: Long,
    message: String,
): UiObject2 {
    val node = device.awaitVisibleText(text, timeoutMs)
    assertNotNull(message, node)
    return requireNotNull(node)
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

private fun scrollHomeFeed(device: UiDevice) {
    val initialFingerprint = device.awaitVideoCardFingerprint(FeedContentTimeoutMs)
    assertNotNull("Home feed content did not load within ${FeedContentTimeoutMs}ms", initialFingerprint)
    var previousFingerprint = requireNotNull(initialFingerprint)
    repeat(3) { index ->
        assertTrue("Home feed swipe ${index + 1} was rejected by UiDevice", device.swipeFeedUp())
        val nextFingerprint = device.awaitFeedScrollOutcome(
            previousFingerprint,
            FeedContentTimeoutMs,
        )
        assertNotNull("Home feed did not advance or reach its end after swipe ${index + 1}", nextFingerprint)
        previousFingerprint = requireNotNull(nextFingerprint)
    }
}

private fun openVideoDetail(device: UiDevice) {
    assertTrue(
        "Video detail page did not open (missing info tab)",
        device.openVideoCardUntil(AppUiText.VideoTabInfo, PageOpenTimeoutMs),
    )
    assertTrue(
        "Playback notification prompt did not close",
        device.dismissPlaybackNotificationPrompt(PromptDismissTimeoutMs),
    )
    requireVisibleText(
        device,
        AppUiText.VideoTabInfo,
        PageOpenTimeoutMs,
        "Video detail tab did not appear after opening the video",
    )
}

private fun openVideoDetailWithPlayer(device: UiDevice): PlayerControlsGeometry {
    openVideoDetail(device)
    val player = device.awaitPlayerBounds(PageOpenTimeoutMs)
    assertNotNull("Player surface did not appear on the video detail page", player)
    return playerControlsGeometry(requireNotNull(player))
}

private fun openFirstVideo(device: UiDevice): PlayerControlsGeometry {
    assertTrue(
        "Video detail page did not open (missing info tab)",
        device.openVideoCardUntil(AppUiText.VideoTabInfo, PageOpenTimeoutMs),
    )
    assertTrue(
        "Playback notification prompt did not close",
        device.dismissPlaybackNotificationPrompt(PromptDismissTimeoutMs),
    )
    requireVisibleText(
        device,
        AppUiText.VideoTabInfo,
        PageOpenTimeoutMs,
        "Video detail tab did not appear after opening the video",
    )
    val player = device.awaitPlayerBounds(PageOpenTimeoutMs)
    assertNotNull("Player surface did not appear on the video detail page", player)
    ensurePlayerPlaying(device)
    return playerControlsGeometry(requireNotNull(player))
}

private fun ensurePlayerPlaying(device: UiDevice) {
    assertTrue(
        "Playback notification prompt did not close",
        device.dismissPlaybackNotificationPrompt(PromptDismissTimeoutMs),
    )
    assertTrue(
        "Player controls did not auto-hide after playback started",
        device.awaitPlayerControlsHidden(PlayerControlsHiddenTimeoutMs),
    )
    assertTrue(
        "Playback notification prompt did not close after playback started",
        device.dismissPlaybackNotificationPrompt(PromptDismissTimeoutMs),
    )
}

private fun exercisePlayPause(device: UiDevice, geometry: PlayerControlsGeometry) {
    assertTrue(
        "Playback did not pause after tapping pause",
        device.pausePlaybackAndAwaitPaused(geometry, PlaybackTransitionTimeoutMs),
    )
    assertTrue(
        "Playback position did not change after seeking the progress bar",
        device.seekPlaybackProgress(),
    )
    assertTrue(
        "Playback did not resume after tapping play",
        device.resumePlaybackAndAwaitPlaying(geometry, PlaybackTransitionTimeoutMs),
    )
}

private fun leaveVideo(device: UiDevice) {
    device.pressBack()
    requireVisibleText(
        device,
        AppUiText.HomeSearch,
        HomeReadyTimeoutMs,
        "Home screen did not appear after leaving the video",
    )
}

private fun leaveVideoAndVisitSettingsAndDownloads(device: UiDevice) {
    leaveVideo(device)
    assertTrue(
        "Profile tab did not open the profile screen",
        device.tapTextUntil(AppUiText.NavigationProfile, PageOpenTimeoutMs) {
            findVisibleDesc(AppUiDescriptions.SettingsAction) != null
        },
    )
    assertTrue(
        "Settings screen did not open",
        device.tapDescUntil(AppUiDescriptions.SettingsAction, PageOpenTimeoutMs) {
            findVisibleText(AppUiText.SettingsAppearance) != null
        },
    )
    device.pressBack()
    requireVisibleDesc(
        device,
        AppUiDescriptions.SettingsAction,
        PageOpenTimeoutMs,
        "Profile screen did not return after leaving settings",
    )
    assertTrue(
        "Downloads screen did not open",
        device.tapDescUntil(AppUiDescriptions.DownloadsAction, PageOpenTimeoutMs) {
            findVisibleDesc(AppUiDescriptions.Back) != null
        },
    )
    device.pressBack()
    requireVisibleDesc(
        device,
        AppUiDescriptions.SettingsAction,
        PageOpenTimeoutMs,
        "Profile screen did not return after leaving downloads",
    )
    assertTrue(
        "Home tab did not show the home screen",
        device.tapTextUntil(AppUiText.NavigationHome, HomeReadyTimeoutMs) {
            findVisibleText(AppUiText.HomeSearch) != null
        },
    )
}

private fun openDanmakuSettings(device: UiDevice, geometry: PlayerControlsGeometry) {
    assertTrue(
        "Playback did not pause before opening danmaku settings",
        device.pausePlaybackAndConfirmPaused(geometry, PlaybackPauseTimeoutMs),
    )
    assertTrue(
        "Player more menu did not show danmaku settings",
        device.openPlayerMoreMenu(geometry, PlayerMoreMenuTimeoutMs),
    )
    assertTrue(
        "Danmaku settings sheet did not open",
        device.tapTextUntil(AppUiText.DanmakuSettingsTitle, PageOpenTimeoutMs) {
            findVisibleDesc(AppUiDescriptions.CloseDanmakuSettings) != null
        },
    )
    assertTrue(
        "Danmaku settings sheet scroll was rejected by UiDevice",
        device.scrollDanmakuSettings(),
    )
    assertTrue(
        "Danmaku settings sheet closed while scrolling",
        device.findVisibleDesc(AppUiDescriptions.CloseDanmakuSettings) != null,
    )
    assertTrue(
        "Close-danmaku-settings control could not be clicked",
        device.tapDescUntil(AppUiDescriptions.CloseDanmakuSettings, PageOpenTimeoutMs) {
            findVisibleDesc(AppUiDescriptions.CloseDanmakuSettings) == null
        },
    )
    assertTrue(
        "Danmaku settings sheet did not close",
        device.awaitDescGone(AppUiDescriptions.CloseDanmakuSettings, PageOpenTimeoutMs),
    )
}

private fun browseCommentsAndScroll(device: UiDevice) {
    assertTrue(
        "Comments tab could not be selected",
        device.selectVideoTab(AppUiText.VideoTabComments, PageOpenTimeoutMs),
    )
    assertTrue(
        "Comment sort controls did not appear",
        device.awaitCommentControls(PageOpenTimeoutMs),
    )
    assertTrue(
        "Comment list scroll was rejected by UiDevice",
        device.scrollComments(),
    )
    assertTrue(
        "Comment sort controls left the visible page after scrolling",
        device.awaitCommentControls(PageOpenTimeoutMs),
    )
}
