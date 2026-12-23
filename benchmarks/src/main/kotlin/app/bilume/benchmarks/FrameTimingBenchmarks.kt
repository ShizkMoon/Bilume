package app.bilume.benchmarks

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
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

private const val BenchmarkPackage = "app.bilume.benchmark"
private const val Iterations = 5
private const val PlaybackTransitionTimeoutMs = 8_000L
private const val PlayerReadyTimeoutMs = 5_000L

/** Frame-timing benchmarks for scroll and video journeys against the `benchmark` build type. */
@RunWith(AndroidJUnit4::class)
class FrameTimingBenchmarks {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun homeFeedScrollCompilationNone() = homeFeedScroll(CompilationMode.None())

    @Test
    fun homeFeedScrollBaselineProfile() =
        homeFeedScroll(CompilationMode.Partial(BaselineProfileMode.Require))

    private fun homeFeedScroll(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = BenchmarkPackage,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.WARM,
            iterations = Iterations,
        ) {
            launchHomeForBenchmark()
            requireVideoCardOrSkip(device)
            device.pause(500)
            repeat(3) { index ->
                assertTrue(
                    "Home feed swipe ${index + 1} was rejected by UiDevice",
                    device.swipeFeedUp(),
                )
                device.pause(500)
            }
        }
    }

    @Test
    fun videoPlaybackCompilationNone() = videoPlayback(CompilationMode.None())

    @Test
    fun videoPlaybackBaselineProfile() =
        videoPlayback(CompilationMode.Partial(BaselineProfileMode.Require))

    private fun videoPlayback(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = BenchmarkPackage,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.WARM,
            iterations = Iterations,
        ) {
            launchHomeForBenchmark()
            openFirstVideoForBenchmark(device)
            exercisePlayPauseForBenchmark(device)
        }
    }

    @Test
    fun videoCommentsCompilationNone() = videoComments(CompilationMode.None())

    @Test
    fun videoCommentsBaselineProfile() =
        videoComments(CompilationMode.Partial(BaselineProfileMode.Require))

    private fun videoComments(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = BenchmarkPackage,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.WARM,
            iterations = Iterations,
        ) {
            launchHomeForBenchmark()
            openFirstVideoForBenchmark(device)
            openCommentsForBenchmark(device)
        }
    }
}

private fun MacrobenchmarkScope.launchHomeForBenchmark() {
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
        "Home feed content did not load within ${FeedContentTimeoutMs}ms; skipping this iteration.",
        card != null,
    )
    return requireNotNull(card)
}

private fun openFirstVideoForBenchmark(device: UiDevice) {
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

private fun exercisePlayPauseForBenchmark(device: UiDevice) {
    assertTrue("Player controls could not be revealed", device.revealPlayerControls())
    var pause = device.awaitVisibleDesc(AppUiDescriptions.Pause, PlayerReadyTimeoutMs)
    if (pause == null) {
        val play = device.awaitVisibleDesc(AppUiDescriptions.Play, 1_500L)
        Assume.assumeTrue(
            "Player play/pause control is unavailable (player not ready); skipping this iteration.",
            play != null,
        )
        assertTrue("Play control could not be clicked", requireNotNull(play).clickVisible())
        pause = device.awaitVisibleDesc(AppUiDescriptions.Pause, PlaybackTransitionTimeoutMs)
        Assume.assumeTrue(
            "Player did not reach the playing state; skipping this iteration.",
            pause != null,
        )
    }
    assertTrue("Pause control could not be clicked", requireNotNull(pause).clickVisible())
    assertNotNull(
        "Playback did not pause after tapping pause",
        device.awaitVisibleDesc(AppUiDescriptions.Play, PlaybackTransitionTimeoutMs),
    )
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
    assertNotNull(
        "Playback did not resume after tapping play",
        device.awaitVisibleDesc(AppUiDescriptions.Pause, PlaybackTransitionTimeoutMs),
    )
    device.pause(2_000)
}

private fun openCommentsForBenchmark(device: UiDevice) {
    device.pause(1_000)
    when (device.scrollUntilVisibleDesc(AppUiDescriptions.OpenComments, maxSwipes = 4)) {
        ScrollOutcome.SWIPE_FAILED -> fail(
            "Video detail swipe was rejected while looking for the comment entry",
        )
        ScrollOutcome.NOT_FOUND -> Assume.assumeTrue(
            "Comment entry is unavailable (video detail/network prerequisite); skipping this iteration.",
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
