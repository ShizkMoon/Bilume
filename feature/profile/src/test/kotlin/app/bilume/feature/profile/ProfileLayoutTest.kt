package app.bilume.feature.profile

import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.UiMessage
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class ProfileLayoutTest {

    // ---- 快捷胶囊 ----

    @Test
    fun `segment value formats thousands and millions`() {
        assertEquals("0", formatSegmentValue(0.0))
        assertEquals("42", formatSegmentValue(42.0))
        assertEquals("42.5", formatSegmentValue(42.5))
        assertEquals("999", formatSegmentValue(999.0))
        assertEquals("1.0K", formatSegmentValue(1_000.0))
        assertEquals("1.2K", formatSegmentValue(1_234.0))
        assertEquals("999.9K", formatSegmentValue(999_949.0))
        assertEquals("1.0M", formatSegmentValue(999_950.0))
        assertEquals("1.2M", formatSegmentValue(1_234_567.0))
    }

    @Test
    fun `four segments follow bilby order with following and coin values`() {
        val segments = accountSegmentModels(following = 128, coins = 42.5)

        assertEquals(4, segments.size)
        assertEquals(
            listOf(
                AccountSegmentKey.Followings,
                AccountSegmentKey.Coins,
                AccountSegmentKey.Messages,
                AccountSegmentKey.Settings,
            ),
            segments.map { it.key },
        )
        assertEquals(listOf("关注", "硬币", "消息", "设置"), segments.map { it.label })
        assertEquals(listOf("128", "42.5", null, null), segments.map { it.value })
        assertEquals(
            listOf("关注 128", "硬币 42.5", "消息", "设置"),
            segments.map { it.contentDescription },
        )
    }

    @Test
    fun `missing following and coin values keep labels without numbers`() {
        val segments = accountSegmentModels(following = null, coins = null)

        assertEquals(listOf(null, null, null, null), segments.map { it.value })
        assertEquals(listOf("关注", "硬币", "消息", "设置"), segments.map { it.contentDescription })
    }

    @Test
    fun `segment corners use 16dp outer and 4dp inner radius`() {
        assertEquals(16.dp to 4.dp, segmentCornerDp(index = 0, count = 4))
        assertEquals(4.dp to 4.dp, segmentCornerDp(index = 1, count = 4))
        assertEquals(4.dp to 4.dp, segmentCornerDp(index = 2, count = 4))
        assertEquals(4.dp to 16.dp, segmentCornerDp(index = 3, count = 4))
    }

    @Test
    fun `segment layout tokens match bilby`() {
        assertEquals(16.dp, AccountSegmentOuterCorner)
        assertEquals(4.dp, AccountSegmentInnerCorner)
        assertEquals(2.dp, AccountSegmentGap)
        assertEquals(18.dp, AccountSegmentIconSize)
        assertEquals(16.dp, AccountSegmentCoinSize)
        assertEquals(48.dp, AccountSegmentMinHeight)
    }

    @Test
    fun `segments stack below 480dp and collapse below 240dp`() {
        assertFalse(shouldStackAccountSegments(0.dp))
        assertTrue(shouldStackAccountSegments(1.dp))
        assertTrue(shouldStackAccountSegments(479.dp))
        assertFalse(shouldStackAccountSegments(480.dp))
        assertFalse(shouldStackAccountSegments(600.dp))

        assertFalse(shouldCollapseAccountSegments(0.dp))
        assertTrue(shouldCollapseAccountSegments(1.dp))
        assertTrue(shouldCollapseAccountSegments(239.dp))
        assertFalse(shouldCollapseAccountSegments(240.dp))
    }

    // ---- 宽度与卡片尺寸 ----

    @Test
    fun `wide layout starts at expanded width class`() {
        assertFalse(profileIsWideLayout(BilumeWidthClass.Compact))
        assertFalse(profileIsWideLayout(BilumeWidthClass.Medium))
        assertTrue(profileIsWideLayout(BilumeWidthClass.Expanded))
        assertTrue(profileIsWideLayout(BilumeWidthClass.Large))
        assertTrue(profileIsWideLayout(BilumeWidthClass.XL))
    }

    @Test
    fun `carousel cards use 196x122 compact and 216x135 wide`() {
        assertEquals(196.dp, profileShelfWidth(wide = false))
        assertEquals(122.dp, profileShelfHeight(wide = false))
        assertEquals(216.dp, profileShelfWidth(wide = true))
        assertEquals(135.dp, profileShelfHeight(wide = true))
        assertEquals(8.dp, ProfileCardSpacing)
        assertEquals(16.dp, ProfileCardHorizontalPadding)
        assertEquals(3.dp, ProfileProgressBarHeight)
        assertEquals(0.38f, ProfileDisabledAlpha)
        assertEquals(3, ProfileCarouselSkeletonCount)
        assertEquals(0.35f, ProfileCarouselSkeletonLastRatio)
    }

    // ---- 货架顺序与空态 ----

    @Test
    fun `four shelves keep bilby order titles and empty copy`() {
        assertEquals(
            listOf(
                ProfileShelfKind.History,
                ProfileShelfKind.WatchLater,
                ProfileShelfKind.Favorites,
                ProfileShelfKind.Offline,
            ),
            ProfileShelfOrder,
        )
        assertEquals(
            listOf("历史记录", "稍后再看", "收藏夹", "离线缓存"),
            ProfileShelfOrder.map { it.title },
        )
        assertEquals("还没有历史记录", ProfileShelfKind.History.emptyText)
        assertEquals("稍后再看是空的", ProfileShelfKind.WatchLater.emptyText)
        assertEquals("还没有收藏夹", ProfileShelfKind.Favorites.emptyText)
        assertEquals("还没有离线缓存", ProfileShelfKind.Offline.emptyText)
    }

    @Test
    fun `shelf phase prefers loading skeleton then error then empty then content`() {
        assertIs<ProfileShelfPhase.Loading>(
            ProfilePreviewState<String>(loading = true, items = emptyList()).toShelfPhase(),
        )
        assertIs<ProfileShelfPhase.Failed>(
            ProfilePreviewState<String>(loading = false, error = sampleError(), items = emptyList())
                .toShelfPhase(),
        )
        assertIs<ProfileShelfPhase.Failed>(
            ProfilePreviewState<String>(loading = false, error = sampleError(), items = listOf("a"))
                .toShelfPhase(),
        )
        assertIs<ProfileShelfPhase.Empty>(
            ProfilePreviewState<String>(loading = false, items = emptyList()).toShelfPhase(),
        )
        assertIs<ProfileShelfPhase.Content>(
            ProfilePreviewState<String>(loading = true, items = listOf("a")).toShelfPhase(),
        )
    }

    @Test
    fun `header refresh spinner shows only when a shelf refreshes with items`() {
        val base = ProfileUiState(
            history = ProfilePreviewState(loading = false),
            toView = ProfilePreviewState(loading = false),
            favFolders = ProfilePreviewState(loading = false),
        )
        assertFalse(profileHeaderRefreshing(base))
        assertFalse(
            profileHeaderRefreshing(base.copy(history = ProfilePreviewState(loading = true))),
        )
        assertTrue(
            profileHeaderRefreshing(
                base.copy(
                    history = ProfilePreviewState(loading = true, items = listOf(sampleHistory("BV1"))),
                ),
            ),
        )
        assertTrue(
            profileHeaderRefreshing(
                base.copy(
                    toView = ProfilePreviewState(loading = true, items = listOf(sampleWatchLater("BV2"))),
                ),
            ),
        )
        assertTrue(
            profileHeaderRefreshing(
                base.copy(
                    favFolders = ProfilePreviewState(
                        loading = true,
                        items = listOf(ProfileFavoriteFolder(mediaId = "1", title = "默认收藏夹")),
                    ),
                ),
            ),
        )
    }

    // ---- 元信息与字节 ----

    @Test
    fun `favorite folder meta shows count and visibility`() {
        assertEquals("12 个视频  公开", favoriteFolderMeta(12, isPublic = true))
        assertEquals("7 个视频  私密", favoriteFolderMeta(7, isPublic = false))
        assertEquals("0 个视频  公开", favoriteFolderMeta(-1, isPublic = true))
    }

    @Test
    fun `offline bytes skip kilobytes and switch to gigabytes at 1024 MB`() {
        assertEquals("0.0 MB", formatOfflineBytes(0L))
        assertEquals("1.0 MB", formatOfflineBytes(1024L * 1024L))
        assertEquals("12.5 MB", formatOfflineBytes(12L * 1024L * 1024L + 512L * 1024L))
        assertEquals("1023.0 MB", formatOfflineBytes(1023L * 1024L * 1024L))
        assertEquals("1.00 GB", formatOfflineBytes(1024L * 1024L * 1024L))
        assertEquals("1.50 GB", formatOfflineBytes(1536L * 1024L * 1024L))
    }

    @Test
    fun `offline summary joins count and used bytes with two spaces`() {
        assertEquals("3 个视频  12.5 MB", offlineSummary(3, 12L * 1024L * 1024L + 512L * 1024L))
    }

    @Test
    fun `history and watch later progress meta`() {
        assertNull(shelfProgressMeta(progressMs = 0L, durationMs = 0L))
        assertEquals("看到 05:00", shelfProgressMeta(progressMs = 300_000L, durationMs = 600_000L))
        assertEquals("已看完", shelfProgressMeta(progressMs = 600_000L, durationMs = 600_000L))
        assertEquals("已看完", shelfProgressMeta(progressMs = 700_000L, durationMs = 600_000L))
        assertEquals("看到 00:30", shelfProgressMeta(progressMs = 30_000L, durationMs = 0L))
    }

    @Test
    fun `progress fraction is one when finished and bounded when in progress`() {
        assertNull(shelfProgressFraction(progressMs = 0L, durationMs = 600_000L))
        assertNull(shelfProgressFraction(progressMs = 300_000L, durationMs = 0L))
        assertEquals(0.5f, shelfProgressFraction(progressMs = 300_000L, durationMs = 600_000L))
        assertEquals(1f, shelfProgressFraction(progressMs = 600_000L, durationMs = 600_000L))
        assertEquals(1f, shelfProgressFraction(progressMs = 900_000L, durationMs = 600_000L))
    }

    @Test
    fun `duration text is empty when unknown`() {
        assertEquals("", shelfDurationText(0L))
        assertEquals("12:34", shelfDurationText(754_000L))
        assertEquals("1:02:03", shelfDurationText(3_723_000L))
    }

    @Test
    fun `offline card meta joins page title and downloaded bytes`() {
        assertNull(offlineCardMeta(pageTitle = "  ", downloadedBytes = 0L))
        assertEquals("P1 第一集", offlineCardMeta(pageTitle = "P1 第一集", downloadedBytes = 0L))
        assertEquals(
            "P1 第一集  12.5 MB",
            offlineCardMeta(pageTitle = " P1 第一集 ", downloadedBytes = 12L * 1024L * 1024L + 512L * 1024L),
        )
        assertEquals("12.5 MB", offlineCardMeta(pageTitle = "", downloadedBytes = 12L * 1024L * 1024L + 512L * 1024L))
    }

    // ---- 货架条目映射 ----

    @Test
    fun `history item maps to shelf card with cid duration meta and progress`() {
        val item = sampleHistory(
            bvid = "BV1xx",
            title = "看到一半",
            progressMs = 300_000L,
            durationMs = 600_000L,
        ).copy(cid = 42L)

        val card = item.toShelfVideo()

        assertEquals("BV1xx", card.bvid)
        assertEquals(42L, card.cid)
        assertEquals(1, card.page)
        assertEquals("看到一半", card.title)
        assertEquals("10:00", card.durationText)
        assertEquals("看到 05:00", card.meta)
        assertEquals(0.5f, card.progressFraction)
        assertTrue(card.enabled)
        assertEquals(ProfileVideoTarget("BV1xx", 42L, 1), item.toVideoTarget())
    }

    @Test
    fun `watch later item maps without cid and finishes at 1`() {
        val item = sampleWatchLater(
            bvid = "BV2xx",
            progressMs = 600_000L,
            durationMs = 600_000L,
        )

        val card = item.toShelfVideo()
        val target = item.toVideoTarget()

        assertNull(card.cid)
        assertEquals("已看完", card.meta)
        assertEquals(1f, card.progressFraction)
        assertEquals("BV2xx", target.bvid)
        assertNull(target.cid)
        assertEquals(1, target.page)
    }

    @Test
    fun `offline item keeps cid and page in video target`() {
        val item = sampleOffline(id = "off-1", bvid = "BV3xx", cid = 99L, page = 3)

        val card = item.toShelfVideo()
        val target = item.toVideoTarget()

        assertEquals("BV3xx", card.bvid)
        assertEquals(99L, card.cid)
        assertEquals(3, card.page)
        assertEquals("P3 第3集  12.5 MB", card.meta)
        assertNull(card.progressFraction)
        assertEquals(ProfileVideoTarget("BV3xx", 99L, 3), target)
    }

    @Test
    fun `favorite folder mapping keeps count and defaults missing cover and visibility`() {
        val folder = FavoriteFolder(mediaId = "88", title = "学习", count = 5, updatedAtSec = 1L)

        val mapped = folder.toProfileFavoriteFolder()

        assertEquals("88", mapped.mediaId)
        assertEquals("学习", mapped.title)
        assertEquals(5, mapped.count)
        assertEquals("", mapped.coverUrl)
        assertTrue(mapped.isPublic)
    }

    private fun sampleError(): UiMessage = UiMessage(
        title = "网络不可用",
        description = "检查网络连接后重试",
        canRetry = true,
    )

    private fun sampleHistory(
        bvid: String,
        title: String = "视频 $bvid",
        progressMs: Long = 0L,
        durationMs: Long = 0L,
    ): HistoryItem = HistoryItem(
        bvid = bvid,
        cid = 1L,
        title = title,
        coverUrl = "",
        upName = "UP",
        progressMs = progressMs,
        durationMs = durationMs,
    )

    private fun sampleWatchLater(
        bvid: String,
        progressMs: Long = 0L,
        durationMs: Long = 0L,
    ): WatchLaterItem = WatchLaterItem(
        bvid = bvid,
        title = "稍后 $bvid",
        coverUrl = "",
        upName = "UP",
        progressMs = progressMs,
        durationMs = durationMs,
    )

    private fun sampleOffline(
        id: String,
        bvid: String,
        cid: Long,
        page: Int,
    ): ProfileOfflineItem = ProfileOfflineItem(
        id = id,
        bvid = bvid,
        cid = cid,
        page = page,
        title = "缓存视频",
        coverUrl = "",
        upName = "UP",
        pageTitle = "P$page 第${page}集",
        durationMs = 600_000L,
        downloadedBytes = 12L * 1024L * 1024L + 512L * 1024L,
        createdAtMs = 1L,
    )
}
