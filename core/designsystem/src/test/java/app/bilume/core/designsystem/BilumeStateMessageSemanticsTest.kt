package app.bilume.core.designsystem

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BilumeStateMessageSemanticsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val politeLiveRegion = SemanticsMatcher.expectValue(
        SemanticsProperties.LiveRegion,
        LiveRegionMode.Polite,
    )

    @Test
    fun `loading state announces default label in polite live region`() {
        composeRule.setContent {
            BilumeTheme {
                BilumeStateMessage(state = BilumeState.Loading)
            }
        }

        composeRule.onNodeWithContentDescription("正在加载")
            .assertContentDescriptionEquals("正在加载")
            .assert(politeLiveRegion)
    }

    @Test
    fun `loading state accepts a caller supplied label`() {
        composeRule.setContent {
            BilumeTheme {
                BilumeStateMessage(
                    state = BilumeState.Loading,
                    loadingContentDescription = "正在加载更多",
                )
            }
        }

        composeRule.onNodeWithContentDescription("正在加载更多")
            .assertContentDescriptionEquals("正在加载更多")
            .assert(politeLiveRegion)
        composeRule.onAllNodes(hasContentDescription("正在加载"))
            .assertCountEquals(0)
    }

    @Test
    fun `empty state has no loading announcement`() {
        composeRule.setContent {
            BilumeTheme {
                BilumeStateMessage(
                    state = BilumeState.Empty(
                        title = "还没有收藏",
                        description = "去视频页点收藏",
                    ),
                )
            }
        }

        composeRule.onAllNodes(hasContentDescription("正在加载"))
            .assertCountEquals(0)
        composeRule.onAllNodes(politeLiveRegion).assertCountEquals(0)
    }

    @Test
    fun `error state keeps assertive live region without a loading announcement`() {
        composeRule.setContent {
            BilumeTheme {
                BilumeStateMessage(
                    state = BilumeState.Error(
                        title = "加载失败",
                        description = "检查网络连接后重试",
                    ),
                )
            }
        }

        composeRule.onAllNodes(hasContentDescription("正在加载"))
            .assertCountEquals(0)
        composeRule.onAllNodes(politeLiveRegion).assertCountEquals(0)
        composeRule.onAllNodes(
            SemanticsMatcher.expectValue(
                SemanticsProperties.LiveRegion,
                LiveRegionMode.Assertive,
            ),
        ).assertCountEquals(1)
    }

    @Test
    fun `loading primitives accept content description and polite live region`() {
        composeRule.setContent {
            BilumeTheme {
                BilumeLoading(
                    contentDescription = "正在加载更多",
                    liveRegion = LiveRegionMode.Polite,
                )
            }
        }

        composeRule.onNodeWithContentDescription("正在加载更多")
            .assertContentDescriptionEquals("正在加载更多")
            .assert(politeLiveRegion)
    }
}
