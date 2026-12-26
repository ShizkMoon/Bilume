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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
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

        override fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun release() = Unit
        override fun currentPositionMs(): Long = 0L
    }
}
