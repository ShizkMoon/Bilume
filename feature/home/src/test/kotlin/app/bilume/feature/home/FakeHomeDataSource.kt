package app.bilume.feature.home

import app.bilume.core.common.CursorPager
import app.bilume.core.common.PageResult
import app.bilume.core.data.feed.FeedSnapshot
import app.bilume.core.data.feed.FeedTab
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoCard
import app.bilume.core.model.VideoStat
import app.bilume.core.model.VideoSummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * 可控的首页数据源：分页器使用真实的 [CursorPager]，[loadHandler] 按测试脚本返回或抛错，
 * 覆盖刷新、bvid 去重、预取与失败保留旧数据等真实状态机行为。
 */
internal class FakeHomeFeedSource(
    private val dispatcher: CoroutineDispatcher,
) : HomeFeedSource {

    val snapshots = mutableMapOf<FeedTab, FeedSnapshot>()
    var snapshotFailure: Throwable? = null
    val pagers = mutableMapOf<FeedTab, CursorPager<String, VideoCard>>()
    val loads = mutableListOf<LoadCall>()

    var loadHandler: suspend (FeedTab, String?) -> PageResult<String, VideoCard> = { _, _ ->
        PageResult(end = true)
    }

    override fun createPager(scope: CoroutineScope, tab: FeedTab): CursorPager<String, VideoCard> =
        CursorPager<String, VideoCard>(
            scope = scope,
            keyOf = { it.bvid },
            load = { key ->
                loads += LoadCall(tab = tab, key = key)
                loadHandler(tab, key)
            },
            dispatcher = dispatcher,
        ).also { pagers[tab] = it }

    override suspend fun getSnapshot(tab: FeedTab): FeedSnapshot? {
        snapshotFailure?.let { throw it }
        return snapshots[tab]
    }

    fun loadCount(tab: FeedTab, key: String? = null): Int =
        loads.count { it.tab == tab && (key == null || it.key == key) }

    data class LoadCall(val tab: FeedTab, val key: String?)
}

internal class FakeHomeHistorySource(
    initial: List<HistoryItem> = emptyList(),
) : HomeHistorySource {
    val flow = MutableStateFlow(initial)

    override fun observeHistory(limit: Int): Flow<List<HistoryItem>> = flow
}

internal class FakeHomeSettingsRepository(
    initial: AppPreferences = AppPreferences(),
) : SettingsRepository {
    private val state = MutableStateFlow(initial.sanitized())
    private val mutableClearRequests = MutableSharedFlow<CacheClearTarget>(extraBufferCapacity = 8)

    override val preferences: Flow<AppPreferences> = flow { emitAll(state) }
    override val clearRequests: SharedFlow<CacheClearTarget> = mutableClearRequests

    override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        state.value = transform(state.value).sanitized()
    }

    override suspend fun requestCacheClear(target: CacheClearTarget) {
        mutableClearRequests.emit(target)
    }

    fun publish(preferences: AppPreferences) {
        state.value = preferences.sanitized()
    }
}

internal fun sampleVideo(bvid: String, title: String = "视频 $bvid"): VideoSummary = VideoSummary(
    bvid = bvid,
    aid = bvid.hashCode().toLong(),
    title = title,
    coverUrl = "",
    durationSec = 180L,
    up = UserSummary(name = "UP $bvid"),
    stat = VideoStat(viewCount = 1_000L),
)

internal fun sampleSnapshot(
    vararg bvids: String,
    nextKey: String? = null,
    end: Boolean = false,
    savedAtSec: Long = 1_700_000_000L,
): FeedSnapshot = FeedSnapshot(
    cards = bvids.map { sampleVideo(it) },
    nextKey = nextKey,
    end = end,
    savedAtSec = savedAtSec,
)

internal fun sampleHistory(
    bvid: String,
    progressMs: Long,
    durationMs: Long,
    title: String = "视频 $bvid",
    coverUrl: String = "",
    upName: String = "UP $bvid",
    cid: Long = 1L,
): HistoryItem = HistoryItem(
    bvid = bvid,
    cid = cid,
    title = title,
    coverUrl = coverUrl,
    upName = upName,
    progressMs = progressMs,
    durationMs = durationMs,
    updatedAtSec = 1_700_000_000L,
)
