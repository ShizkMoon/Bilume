package app.bilume.feature.profile

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.LocalBilumeContentWidth
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.UiMessage
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp")
class ProfileScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setContent(
        state: ProfileUiState,
        actions: ProfileActions = ProfileActions(),
        contentWidth: Dp = 400.dp,
    ) {
        composeRule.setContent {
            BilumeTheme {
                CompositionLocalProvider(LocalBilumeContentWidth provides contentWidth) {
                    val snackbarHostState = remember { SnackbarHostState() }
                    ProfileScreenContent(
                        state = state,
                        snackbarHostState = snackbarHostState,
                        actions = actions,
                    )
                }
            }
        }
    }

    // ---- 游客态 ----

    @Test
    fun guestStateShowsLoginPromptWithoutServiceGrid() {
        var loginClicks = 0
        setContent(
            state = ProfileUiState(
                account = ProfileAccount.Guest,
                history = ProfilePreviewState(loading = false),
                toView = ProfilePreviewState(loading = false),
                favFolders = ProfilePreviewState(loading = false),
            ),
            actions = ProfileActions(onLogin = { loginClicks++ }),
        )

        composeRule.onNodeWithText("我的").assertIsDisplayed()
        composeRule.onNodeWithText("登录后查看我的内容").assertIsDisplayed()
        composeRule.onNodeWithText("登录 Bilume 后可查看历史记录、稍后再看、收藏夹与离线缓存。")
            .assertIsDisplayed()
        composeRule.onNodeWithText("我的服务").assertDoesNotExist()
        composeRule.onNodeWithText("离线下载").assertDoesNotExist()
        composeRule.onNodeWithText("观看历史").assertDoesNotExist()

        composeRule.onNodeWithText("登录").performClick()
        assertEquals(1, loginClicks)
    }

    // ---- 登录后空态 ----

    @Test
    fun loggedInEmptyStateShowsIdentityFourSegmentsAndFourShelves() {
        setContent(state = loggedInState())

        composeRule.onNodeWithText("我的").assertIsDisplayed()
        composeRule.onNodeWithText("测试用户").assertIsDisplayed()
        composeRule.onNodeWithText("UID: 12345").assertIsDisplayed()
        composeRule.onNodeWithText("一句话签名").assertIsDisplayed()
        composeRule.onNodeWithText("年度大会员").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("关注 128").assertExists()
        composeRule.onNodeWithContentDescription("硬币 42.5").assertExists()
        composeRule.onNodeWithContentDescription("消息").assertExists()
        composeRule.onNodeWithContentDescription("设置").assertExists()

        listOf(
            "历史记录",
            "还没有历史记录",
            "稍后再看",
            "稍后再看是空的",
            "收藏夹",
            "还没有收藏夹",
            "离线缓存",
            "还没有离线缓存",
        ).forEach { text ->
            composeRule.onNodeWithText(text).assertExists()
        }
        // 空态下只有收藏夹标题保留“展示全部”，其余货架不画箭头。
        composeRule.onAllNodesWithContentDescription("展示全部").assertCountEquals(1)
        composeRule.onNodeWithText("我的服务").assertDoesNotExist()
    }

    @Test
    fun profileErrorOffersRetry() {
        var retryProfile = 0
        setContent(
            state = loggedInState(
                account = ProfileAccount.LoggedIn(
                    mid = 12345L,
                    uname = "测试用户",
                    avatarUrl = "",
                    profile = null,
                    isLoadingProfile = false,
                    profileError = UiMessage("网络不可用", "检查网络连接后重试", canRetry = true),
                ),
            ),
            actions = ProfileActions(onRetryProfile = { retryProfile++ }),
        )

        composeRule.onNodeWithText("检查网络连接后重试").assertExists()
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retryProfile)
    }

    @Test
    fun shelfErrorOffersInlineRetryPerShelf() {
        var retryHistory = 0
        var retryFavFolders = 0
        setContent(
            state = loggedInState(
                history = ProfilePreviewState(
                    loading = false,
                    error = UiMessage("网络不可用", "检查网络连接后重试", canRetry = true),
                ),
                toView = ProfilePreviewState(
                    loading = false,
                    error = UiMessage("请求超时", "检查网络后重试", canRetry = true),
                ),
                favFolders = ProfilePreviewState(
                    loading = false,
                    error = UiMessage("服务器异常", "请稍后重试", canRetry = true),
                ),
            ),
            actions = ProfileActions(
                onRetryHistory = { retryHistory++ },
                onRetryFavoriteFolders = { retryFavFolders++ },
            ),
        )

        composeRule.onNodeWithText("检查网络连接后重试").assertExists()
        composeRule.onNodeWithText("检查网络后重试").assertExists()
        composeRule.onNodeWithText("请稍后重试").assertExists()

        composeRule.onAllNodesWithText("重试")[0].performClick()
        assertEquals(1, retryHistory)
        assertEquals(0, retryFavFolders)
    }

    // ---- 四段胶囊回调 ----

    @Test
    fun segmentClicksInvokeCorrespondingCallbacks() {
        var followings = 0
        var coins = 0
        var messages = 0
        var settings = 0
        setContent(
            state = loggedInState(),
            actions = ProfileActions(
                onOpenFollowings = { followings++ },
                onOpenCoinLog = { coins++ },
                onOpenMessages = { messages++ },
                onOpenSettings = { settings++ },
            ),
        )

        composeRule.onNodeWithContentDescription("关注 128").performClick()
        composeRule.onNodeWithContentDescription("硬币 42.5").performClick()
        composeRule.onNodeWithContentDescription("消息").performClick()
        composeRule.onNodeWithContentDescription("设置").performClick()

        assertEquals(1, followings)
        assertEquals(1, coins)
        assertEquals(1, messages)
        assertEquals(1, settings)
    }

    @Test
    fun identityClickOpensOwnSpace() {
        var openedMid = 0L
        setContent(
            state = loggedInState(),
            actions = ProfileActions(onOpenUserSpace = { openedMid = it }),
        )

        composeRule.onNodeWithContentDescription("查看个人空间 测试用户").performClick()
        assertEquals(12345L, openedMid)
    }

    @Test
    fun uidPillCopiesAndShowsSnackbarFeedback() {
        var openedMid = 0L
        setContent(
            state = loggedInState(),
            actions = ProfileActions(onOpenUserSpace = { openedMid = it }),
        )

        composeRule.onNodeWithContentDescription("复制 UID 12345").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("已复制").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("已复制").assertExists()
        assertEquals(0L, openedMid)
    }

    @Test
    fun headerRefreshButtonInvokesRefresh() {
        var refreshes = 0
        setContent(
            state = loggedInState(),
            actions = ProfileActions(onRefresh = { refreshes++ }),
        )

        composeRule.onNodeWithContentDescription("刷新").performClick()
        assertEquals(1, refreshes)
    }

    @Test
    fun headerShowsRefreshingIndicatorWhenShelfRefreshesWithItems() {
        setContent(
            state = loggedInState(
                history = ProfilePreviewState(
                    loading = true,
                    items = listOf(
                        HistoryItem(bvid = "BV1", cid = 1L, title = "刷新中的视频", durationMs = 60_000L),
                    ),
                ),
            ),
        )

        composeRule.onNodeWithContentDescription("正在刷新").assertExists()
        composeRule.onNodeWithContentDescription("刷新").assertDoesNotExist()
        composeRule.onNodeWithText("刷新中的视频").assertExists()
    }

    @Test
    fun privateFavoriteFolderShowsPrivateMeta() {
        setContent(
            state = loggedInState(
                favFolders = ProfilePreviewState(
                    loading = false,
                    items = listOf(
                        ProfileFavoriteFolder(mediaId = "2", title = "私密夹", count = 7, isPublic = false),
                    ),
                ),
            ),
        )

        composeRule.onNodeWithText("私密夹").assertExists()
        composeRule.onNodeWithText("7 个视频  私密").assertExists()
        composeRule.onNodeWithContentDescription("私密夹，7 个视频  私密").assertExists()
    }

    @Test
    fun longPressIdentityMenuCopiesSignature() {
        setContent(state = loggedInState())

        composeRule.onNodeWithContentDescription("查看个人空间 测试用户")
            .performTouchInput { longClick() }
        composeRule.onNodeWithText("复制签名").assertExists().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("已复制").fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ---- 有数据时的货架与回调 ----

    @Test
    fun contentShelvesRenderCardsAndInvokeCallbacks() {
        val videoClicks = mutableListOf<ProfileVideoTarget>()
        var openHistory = 0
        var openWatchLater = 0
        var openFavorites = 0
        var openOffline = 0
        var openedFolder: String? = null
        setContent(
            state = loggedInState(
                history = ProfilePreviewState(
                    loading = false,
                    items = listOf(
                        HistoryItem(
                            bvid = "BV1",
                            cid = 42L,
                            title = "看到一半的视频",
                            coverUrl = "",
                            upName = "UP",
                            progressMs = 300_000L,
                            durationMs = 600_000L,
                        ),
                    ),
                ),
                toView = ProfilePreviewState(
                    loading = false,
                    items = listOf(
                        WatchLaterItem(
                            bvid = "BV2",
                            title = "稍后再看视频",
                            coverUrl = "",
                            upName = "UP",
                            durationMs = 60_000L,
                        ),
                    ),
                ),
                favFolders = ProfilePreviewState(
                    loading = false,
                    items = listOf(ProfileFavoriteFolder(mediaId = "88", title = "默认收藏夹", count = 12)),
                ),
                offline = listOf(
                    ProfileOfflineItem(
                        id = "off-1",
                        bvid = "BV3",
                        cid = 99L,
                        page = 3,
                        title = "离线视频",
                        coverUrl = "",
                        upName = "UP",
                        pageTitle = "P3 第三集",
                        durationMs = 120_000L,
                        downloadedBytes = 1024L * 1024L,
                        createdAtMs = 10L,
                    ),
                ),
                offlineUsedBytes = 12L * 1024L * 1024L + 512L * 1024L,
            ),
            actions = ProfileActions(
                onVideoClick = { bvid, cid, page -> videoClicks += ProfileVideoTarget(bvid, cid, page) },
                onOpenHistory = { openHistory++ },
                onOpenWatchLater = { openWatchLater++ },
                onOpenFavorites = { openFavorites++ },
                onOpenOffline = { openOffline++ },
                onOpenFavFolder = { openedFolder = it },
            ),
        )

        composeRule.onNodeWithText("看到一半的视频").assertExists()
        composeRule.onNodeWithText("看到 05:00").assertExists()
        composeRule.onNodeWithText("稍后再看视频").assertExists()
        composeRule.onNodeWithText("默认收藏夹").assertExists()
        composeRule.onNodeWithText("12 个视频  公开").assertExists()
        composeRule.onNodeWithText("离线视频").assertExists()
        composeRule.onNodeWithText("1 个视频  12.5 MB").assertExists()

        composeRule.onNodeWithContentDescription("看到一半的视频，看到 05:00").performClick()
        composeRule.onNodeWithContentDescription("稍后再看视频").performClick()
        composeRule.onNodeWithContentDescription("默认收藏夹，12 个视频  公开").performClick()
        composeRule.onNodeWithContentDescription("离线视频，P3 第三集  1.0 MB").performClick()

        assertEquals(
            listOf(
                ProfileVideoTarget("BV1", 42L, 1),
                ProfileVideoTarget("BV2", null, 1),
                ProfileVideoTarget("BV3", 99L, 3),
            ),
            videoClicks,
        )
        assertEquals("88", openedFolder)

        composeRule.onNodeWithContentDescription("历史记录，展示全部").performClick()
        composeRule.onNodeWithContentDescription("稍后再看，展示全部").performClick()
        composeRule.onNodeWithContentDescription("收藏夹，展示全部").performClick()
        composeRule.onNodeWithContentDescription("离线缓存，展示全部").performClick()

        assertEquals(1, openHistory)
        assertEquals(1, openWatchLater)
        assertEquals(1, openFavorites)
        assertEquals(1, openOffline)
    }

    @Test
    fun offlineLoadingShowsSkeletonInsteadOfEmptyText() {
        composeRule.mainClock.autoAdvance = false
        setContent(state = loggedInState(offlineLoading = true))
        composeRule.mainClock.advanceTimeBy(100)

        composeRule.onNodeWithText("离线缓存").assertExists()
        composeRule.onNodeWithText("还没有离线缓存").assertDoesNotExist()
    }

    @Test
    fun invalidFavoriteFolderIdIsNotClickable() {
        var opened: String? = null
        setContent(
            state = loggedInState(
                favFolders = ProfilePreviewState(
                    loading = false,
                    items = listOf(
                        ProfileFavoriteFolder(mediaId = "bad id", title = "无效收藏夹", count = 1),
                        ProfileFavoriteFolder(mediaId = "88", title = "默认收藏夹", count = 12),
                    ),
                ),
            ),
            actions = ProfileActions(onOpenFavFolder = { opened = it }),
        )

        composeRule.onNodeWithContentDescription("无效收藏夹，1 个视频  公开")
            .performClick()
        composeRule.runOnIdle { assertTrue(opened == null) }
        composeRule.onNodeWithContentDescription("默认收藏夹，12 个视频  公开")
            .performClick()
        assertEquals("88", opened)
    }

    @Test
    fun longPressFavoriteFolderOffersCopyTitle() {
        setContent(
            state = loggedInState(
                favFolders = ProfilePreviewState(
                    loading = false,
                    items = listOf(ProfileFavoriteFolder(mediaId = "88", title = "默认收藏夹", count = 12)),
                ),
            ),
        )

        composeRule.onNodeWithContentDescription("默认收藏夹，12 个视频  公开")
            .performTouchInput { longClick() }
        composeRule.onNodeWithText("复制标题").assertExists().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("已复制").fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ---- 宽屏与极窄布局分支 ----

    @Test
    @Config(sdk = [34], qualifiers = "w1000dp-h1600dp")
    fun wideLayoutPlacesSegmentsBesideIdentity() {
        setContent(state = loggedInState(), contentWidth = 1000.dp)

        val identity = composeRule.onNodeWithContentDescription("查看个人空间 测试用户")
            .fetchSemanticsNode().boundsInRoot
        val follow = composeRule.onNodeWithContentDescription("关注 128")
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            follow.left >= identity.right - 1f,
            "expected segments to the right of identity, identity=$identity follow=$follow",
        )
        assertTrue(
            abs(follow.center.y - identity.center.y) < 48f,
            "expected segments vertically centered with identity, identity=$identity follow=$follow",
        )
        composeRule.onNodeWithText("历史记录").assertExists()
        composeRule.onNodeWithText("还没有历史记录").assertExists()
    }

    @Test
    fun compactLayoutPlacesSegmentsBelowIdentity() {
        setContent(state = loggedInState(), contentWidth = 400.dp)

        val identity = composeRule.onNodeWithContentDescription("查看个人空间 测试用户")
            .fetchSemanticsNode().boundsInRoot
        val follow = composeRule.onNodeWithContentDescription("关注 128")
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            follow.top >= identity.bottom - 1f,
            "expected segments below identity, identity=$identity follow=$follow",
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w220dp-h1200dp")
    fun narrowLayoutCollapsesSegmentsIntoOverflowMenu() {
        var settings = 0
        setContent(
            state = loggedInState(),
            contentWidth = 220.dp,
            actions = ProfileActions(onOpenSettings = { settings++ }),
        )

        composeRule.onNodeWithContentDescription("关注 128").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("更多操作").performClick()
        composeRule.onNodeWithText("关注  128").assertExists()
        composeRule.onNodeWithText("设置").performClick()
        assertEquals(1, settings)
    }

    // ---- 测试数据 ----

    private fun loggedInState(
        account: ProfileAccount.LoggedIn = LoggedInAccount,
        history: ProfilePreviewState<HistoryItem> = ProfilePreviewState(loading = false),
        toView: ProfilePreviewState<WatchLaterItem> = ProfilePreviewState(loading = false),
        favFolders: ProfilePreviewState<ProfileFavoriteFolder> = ProfilePreviewState(loading = false),
        offline: List<ProfileOfflineItem> = emptyList(),
        offlineUsedBytes: Long = 0L,
        offlineLoading: Boolean = false,
    ): ProfileUiState = ProfileUiState(
        account = account,
        history = history,
        toView = toView,
        favFolders = favFolders,
        offline = offline,
        offlineUsedBytes = offlineUsedBytes,
        offlineLoading = offlineLoading,
    )

    private val LoggedInAccount = ProfileAccount.LoggedIn(
        mid = 12345L,
        uname = "测试用户",
        avatarUrl = "",
        profile = ProfileSummary(
            user = UserSummary(
                mid = 12345L,
                name = "测试用户",
                avatarUrl = "",
                level = 5,
                isVip = true,
                vipLabel = "年度大会员",
                sign = "一句话签名",
            ),
            following = 128,
            coins = 42.5,
        ),
        isLoadingProfile = false,
    )
}
