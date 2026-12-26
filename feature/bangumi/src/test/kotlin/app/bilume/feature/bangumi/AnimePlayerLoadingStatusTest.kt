package app.bilume.feature.bangumi

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnimePlayerLoadingStatusTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `parse loading exposes one polite text node without duplicate description`() {
        assertSingleLiveNode("正在解析播放地址")
    }

    @Test
    fun `emby loading exposes one polite text node without duplicate description`() {
        assertSingleLiveNode("正在准备播放地址")
    }

    private fun assertSingleLiveNode(text: String) {
        composeRule.setContent {
            MaterialTheme {
                AnimePlayerLoadingStatus(text = text)
            }
        }

        composeRule.onNodeWithText(text)
            .assertExists()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.LiveRegion,
                    LiveRegionMode.Polite,
                ),
            )
        composeRule.onAllNodesWithText(text).assertCountEquals(1)
        composeRule.onAllNodesWithContentDescription(text).assertCountEquals(0)
    }
}
