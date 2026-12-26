package app.bilume.feature.bangumi

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import app.bilume.core.data.anime.EmbyPlayMediaType
import app.bilume.core.data.anime.EmbyPlayRequest
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnimePlayerFocusTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `controls focus scope ignores overlay focus and tracks controls descendants`() {
        var controlsFocused by mutableStateOf(false)
        composeRule.setContent {
            MaterialTheme {
                Column {
                    Box(modifier = Modifier.animePlayerControlsFocus { controlsFocused = it }) {
                        TextButton(onClick = {}) { Text("控制按钮") }
                    }
                    TextButton(onClick = {}) { Text("覆盖层按钮") }
                    Text(if (controlsFocused) "controls-focused" else "controls-idle")
                }
            }
        }

        composeRule.onNodeWithText("覆盖层按钮")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("controls-idle").assertExists()

        composeRule.onNodeWithText("控制按钮")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("controls-focused").assertExists()
    }

    @Test
    fun `controls focus observer is skipped in focus traversal`() {
        var controlsFocused by mutableStateOf(false)
        lateinit var focusManager: FocusManager
        composeRule.setContent {
            focusManager = LocalFocusManager.current
            MaterialTheme {
                Column {
                    TextButton(onClick = {}) { Text("前一个按钮") }
                    Box(modifier = Modifier.animePlayerControlsFocus { controlsFocused = it }) {
                        TextButton(onClick = {}) { Text("控制按钮") }
                    }
                    Text(if (controlsFocused) "controls-focused" else "controls-idle")
                }
            }
        }

        composeRule.onNodeWithText("前一个按钮")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()

        composeRule.runOnIdle { focusManager.moveFocus(FocusDirection.Next) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("控制按钮").assertIsFocused()
        composeRule.onNodeWithText("controls-focused").assertExists()

        composeRule.runOnIdle { focusManager.moveFocus(FocusDirection.Previous) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("前一个按钮").assertIsFocused()
        composeRule.onNodeWithText("controls-idle").assertExists()
    }

    @Test
    fun `focused control keeps controls active and direction key is not handled as player shortcut`() {
        val engine = FakeFocusPlayerEngine()
        val repository = testAnimeRepository(Dispatchers.Unconfined)
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAnimePlayerEngineFactory provides { engine }) {
                    AnimePlayerScreen(
                        repository = repository,
                        subjectId = 1L,
                        subjectTitle = "测试番剧",
                        episodeLabel = "第1话",
                        episodeSort = 1.0,
                        ruleId = "",
                        ruleName = "Emby",
                        matchedTitle = "",
                        chapterTitle = "",
                        pageUrl = "",
                        onBack = {},
                        directMedia = EmbyPlayRequest(
                            url = "https://cdn.example.com/video.mp4",
                            headers = emptyMap(),
                            mediaType = EmbyPlayMediaType.Progressive,
                        ),
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").assertIsFocused()

        composeRule.onNodeWithContentDescription("返回")
            .performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()

        assertTrue(engine.seekTargets.isEmpty(), "direction key triggered player seek: ${engine.seekTargets}")
        composeRule.onNodeWithContentDescription("返回").assertExists()
    }

    @Test
    fun `hiding focused controls returns focus to player root`() {
        val engine = FakeFocusPlayerEngine()
        val repository = testAnimeRepository(Dispatchers.Unconfined)
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAnimePlayerEngineFactory provides { engine }) {
                    AnimePlayerScreen(
                        repository = repository,
                        subjectId = 1L,
                        subjectTitle = "测试番剧",
                        episodeLabel = "第1话",
                        episodeSort = 1.0,
                        ruleId = "",
                        ruleName = "Emby",
                        matchedTitle = "",
                        chapterTitle = "",
                        pageUrl = "",
                        onBack = {},
                        directMedia = EmbyPlayRequest(
                            url = "https://cdn.example.com/video.mp4",
                            headers = emptyMap(),
                            mediaType = EmbyPlayMediaType.Progressive,
                        ),
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("返回")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("播放器").performTouchInput { click(center) }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("返回").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("播放器").assertIsFocused()
    }

    private class FakeFocusPlayerEngine : PlayerEngine {
        override val state = MutableStateFlow<PlayerState>(
            PlayerState.Ready(
                durationMs = 120_000L,
                playWhenReady = true,
                isPlaying = true,
                isBuffering = false,
                speed = 1f,
            ),
        )
        override val positionMs = MutableStateFlow(0L)
        override val isPlaying = MutableStateFlow(true)
        override val durationMs: Long = 120_000L
        val seekTargets = mutableListOf<Long>()

        override fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) {
            seekTargets += positionMs
        }
        override fun setSpeed(speed: Float) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun release() = Unit
        override fun currentPositionMs(): Long = 0L
    }
}
