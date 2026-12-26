package app.bilume.feature.search

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeTheme
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchRowCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val buttonRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
    private val cardSurface = SemanticsMatcher.keyIsDefined(SemanticsProperties.Shape)

    private fun SemanticsNodeInteraction.assertIsFocusableRow(): SemanticsNodeInteraction =
        performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()

    private fun setContent(
        state: SearchUiState,
        onHistoryClick: (String) -> Unit = {},
        onDeleteHistory: (String) -> Unit = {},
        onSearch: () -> Unit = {},
        onUserClick: (Long) -> Unit = {},
    ) {
        val focusRequester = FocusRequester()
        composeRule.setContent {
            BilumeTheme {
                SearchScreenContent(
                    state = state,
                    focusRequester = focusRequester,
                    onBack = {},
                    onBrowseHome = {},
                    onQueryChange = {},
                    onSearch = onSearch,
                    onClearQuery = {},
                    onHistoryClick = onHistoryClick,
                    onDeleteHistory = onDeleteHistory,
                    onRequestClearHistory = {},
                    onDismissClearHistory = {},
                    onConfirmClearHistory = {},
                    onTabSelected = {},
                    onListScrolled = {},
                    onRetry = {},
                    onRetryLoadMore = {},
                    onVideoClick = {},
                    onUserClick = onUserClick,
                )
            }
        }
    }

    @Test
    fun `suggestion rows are focusable cards and keep search and suggestion callbacks`() {
        val suggestionClicks = mutableListOf<String>()
        var searchClicks = 0
        setContent(
            state = SearchUiState(
                query = "kot",
                suggestions = listOf("kotlin", "compose"),
            ),
            onHistoryClick = { suggestionClicks += it },
            onSearch = { searchClicks += 1 },
        )

        composeRule.onNodeWithTag("search-direct-row")
            .assertHasClickAction()
            .assert(buttonRole)
            .assert(cardSurface)
            .assertTextContains("搜索“kot”")
            .assertIsFocusableRow()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, searchClicks)

        composeRule.onNodeWithTag("search-suggestion-row:kotlin")
            .assertHasClickAction()
            .assert(buttonRole)
            .assert(cardSurface)
            .assertTextContains("kotlin")
            .assertIsFocusableRow()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(listOf("kotlin"), suggestionClicks)

        val row = composeRule.onNodeWithTag("search-suggestion-row:kotlin").fetchSemanticsNode()
        val text = composeRule.onNodeWithText("kotlin", useUnmergedTree = true)
            .fetchSemanticsNode()

        assertTrue(text.boundsInRoot.left >= row.boundsInRoot.left)
        assertTrue(text.boundsInRoot.right <= row.boundsInRoot.right)
        assertTrue(text.boundsInRoot.top >= row.boundsInRoot.top)
        assertTrue(text.boundsInRoot.bottom <= row.boundsInRoot.bottom)
    }

    @Test
    fun `history rows are focusable cards and keep click and delete callbacks`() {
        val historyClicks = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        setContent(
            state = SearchUiState(
                query = "",
                history = listOf("kotlin", "compose"),
            ),
            onHistoryClick = { historyClicks += it },
            onDeleteHistory = { deleted += it },
        )

        composeRule.onNodeWithTag("search-history-row:kotlin")
            .assertHasClickAction()
            .assert(buttonRole)
            .assert(cardSurface)
            .assertTextContains("kotlin")
            .assertIsFocusableRow()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(listOf("kotlin"), historyClicks)

        composeRule.onNodeWithContentDescription("删除历史记录：compose")
            .assertHasClickAction()
            .performClick()
        assertEquals(listOf("compose"), deleted)
        assertEquals(1, historyClicks.size)
    }

    @Test
    fun `user row renders as a focusable card and keeps the click callback`() {
        var clickedMid: Long? = null
        setContent(
            state = SearchUiState(
                query = "kotlin",
                submittedQuery = "kotlin",
                results = listOf(
                    SearchResultItem.User(
                        mid = 42L,
                        name = "kotlin 用户",
                        avatarUrl = "",
                        sign = "签名",
                        fanCount = 10,
                        videoCount = 2,
                        level = 5,
                        keyword = "kotlin",
                    ),
                ),
                initialized = true,
                end = true,
            ),
            onUserClick = { clickedMid = it },
        )

        composeRule.onNodeWithTag("search-user-row:42")
            .assertHasClickAction()
            .assert(buttonRole)
            .assert(cardSurface)
            .assertTextContains("kotlin 用户")
            .assertIsFocusableRow()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(42L, clickedMid)
    }
}
