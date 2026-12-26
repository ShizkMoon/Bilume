package app.bilume.feature.bangumi

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnimeHomeSkeletonTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `catalog skeleton waits 200ms then exposes loading semantics`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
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
        composeRule.onNodeWithContentDescription("正在加载番剧").assertDoesNotExist()

        composeRule.mainClock.advanceTimeBy(100)
        composeRule.onNodeWithContentDescription("正在加载番剧").assertExists()
    }
}
