package app.bilume.feature.video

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
class RelatedLoadingIndicatorTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `related loading announces one polite text node without duplicate description`() {
        composeRule.setContent {
            MaterialTheme {
                RelatedLoadingIndicator(text = "正在刷新相关推荐")
            }
        }

        composeRule.onNodeWithText("正在刷新相关推荐")
            .assertExists()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.LiveRegion,
                    LiveRegionMode.Polite,
                ),
            )
        composeRule.onAllNodesWithText("正在刷新相关推荐").assertCountEquals(1)
        composeRule.onAllNodesWithContentDescription("正在刷新相关推荐").assertCountEquals(0)
    }
}
