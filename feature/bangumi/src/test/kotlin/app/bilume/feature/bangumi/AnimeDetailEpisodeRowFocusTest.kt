package app.bilume.feature.bangumi

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnimeDetailEpisodeRowFocusTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `playable episode row accepts focus`() {
        composeRule.setContent {
            EpisodeRowHost(playable = true)
        }

        composeRule.onNodeWithText("第1话")
            .performSemanticsAction(SemanticsActions.RequestFocus)
            .assertIsFocused()
    }

    @Test
    fun `unplayable episode row is disabled and takes no focus`() {
        composeRule.setContent {
            EpisodeRowHost(playable = false)
        }

        val row = composeRule.onNodeWithText("第1话")
        row.assertIsNotEnabled()
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.RequestFocus))
    }

    @Composable
    private fun EpisodeRowHost(playable: Boolean) {
        MaterialTheme {
            AnimeDetailEpisodeRow(
                label = "第1话",
                secondaryTitle = "",
                meta = "",
                playable = playable,
                loading = false,
                onClick = {},
            )
        }
    }
}
