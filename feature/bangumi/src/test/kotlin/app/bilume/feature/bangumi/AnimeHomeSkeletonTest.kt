package app.bilume.feature.bangumi

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnimeHomeSkeletonTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `catalog skeleton waits 200ms then shows placeholder children by 250ms`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    surface = Color.Black,
                    surfaceContainerHigh = Color.White,
                ),
            ) {
                AnimeHomeContent(
                    state = AnimeHomeUiState(
                        selectedTab = AnimeHomeTab.DISCOVER,
                        catalogPhase = AnimeCatalogPhase.Loading,
                    ),
                    onQueryChange = {},
                    onClearQuery = {},
                    onSubmitSearch = {},
                    onRetrySearch = {},
                    onSelectTab = {},
                    onSelectWeekday = {},
                    onRetryCalendar = {},
                    onRetryCatalog = {},
                    onLoadMoreCatalog = {},
                    onOpenDetail = {},
                    onOpenRules = {},
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(150)
        val hiddenGrid = composeRule.onNodeWithContentDescription("正在加载番剧")
        hiddenGrid.assertExists()
        val hiddenBounds = hiddenGrid.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "expected catalog skeleton placeholders hidden before 200ms, visiblePixels=${countVisiblePixels(hiddenGrid)}",
            countVisiblePixels(hiddenGrid) * 20 <= hiddenBounds.width * hiddenBounds.height,
        )

        composeRule.mainClock.advanceTimeBy(100)
        val grid = composeRule.onNodeWithContentDescription("正在加载番剧")
        grid.assertExists()
        val bounds = grid.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "expected catalog skeleton placeholders visible at 250ms, visiblePixels=${countVisiblePixels(grid)}",
            countVisiblePixels(grid) > bounds.width * bounds.height / 20,
        )
    }

    @Test
    fun `bangumi catalog skeleton waits 200ms then shows placeholder children by 250ms`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    surface = Color.Black,
                    surfaceContainerHigh = Color.White,
                ),
            ) {
                BangumiScreenContent(
                    state = BangumiUiState(content = BangumiContent.Loading),
                    onRetry = {},
                    onRefresh = {},
                    onBangumiClick = {},
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(150)
        val hiddenGrid = composeRule.onNodeWithContentDescription("正在加载番剧")
        hiddenGrid.assertExists()
        assertTrue(
            "expected bangumi skeleton placeholders hidden before 200ms, visiblePixels=${countVisiblePixels(hiddenGrid)}",
            countVisiblePixels(hiddenGrid) * 20 <= hiddenGrid.fetchSemanticsNode().boundsInRoot.width *
                hiddenGrid.fetchSemanticsNode().boundsInRoot.height,
        )

        composeRule.mainClock.advanceTimeBy(100)
        val grid = composeRule.onNodeWithContentDescription("正在加载番剧")
        grid.assertExists()
        val visiblePixels = countVisiblePixels(grid)
        assertTrue(
            "expected bangumi skeleton placeholders visible at 250ms, visiblePixels=$visiblePixels",
            visiblePixels > grid.fetchSemanticsNode().boundsInRoot.width *
                grid.fetchSemanticsNode().boundsInRoot.height / 20,
        )
    }

    private fun countVisiblePixels(node: SemanticsNodeInteraction): Int {
        val pixelMap = node.captureToImage().toPixelMap()
        var visiblePixels = 0
        for (y in 0 until pixelMap.height) {
            for (x in 0 until pixelMap.width) {
                val color = pixelMap[x, y]
                if (color.alpha > 0.1f && (color.red + color.green + color.blue) > 0.3f) {
                    visiblePixels++
                }
            }
        }
        return visiblePixels
    }
}
