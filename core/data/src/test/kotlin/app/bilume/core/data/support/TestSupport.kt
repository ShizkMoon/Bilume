package app.bilume.core.data.support

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.DandanplayConfig
import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.model.FeedItem
import app.bilume.core.model.FeedPage
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoStat
import app.bilume.core.model.VideoSummary
import app.bilume.core.network.BiliApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import java.lang.reflect.Proxy

class TestDispatcherProvider(dispatcher: CoroutineDispatcher) : DispatcherProvider {
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
}

fun TestScope.testDispatchers(): TestDispatcherProvider =
    TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler))

/**
 * 用动态代理实现 [BiliApi]，只需为测试涉及的方法提供处理器；未处理器方法返回类型化失败。
 * 处理器直接返回 [AppResult]，适用于无真实挂起的 fake。
 */
@Suppress("UNCHECKED_CAST")
fun fakeBiliApi(handlers: Map<String, (Array<Any?>) -> Any?>): BiliApi {
    val api = BiliApi::class.java
    return Proxy.newProxyInstance(api.classLoader, arrayOf(api)) { _, method, args ->
        val handler = handlers[method.name]
        if (handler != null) {
            handler(args ?: emptyArray())
        } else {
            AppResult.Failure(
                AppError.Unknown(UnsupportedOperationException("未预期的 BiliApi 调用: ${method.name}")),
            )
        }
    } as BiliApi
}

class FakeSettingsRepository(initial: AppPreferences = AppPreferences()) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val preferences: Flow<AppPreferences> = state
    private val requests = MutableSharedFlow<CacheClearTarget>(extraBufferCapacity = 8)
    override val clearRequests: SharedFlow<CacheClearTarget> = requests
    private val embyConfigState = MutableStateFlow<EmbyConfig?>(null)
    private val dandanplayConfigState = MutableStateFlow<DandanplayConfig?>(null)
    var failSourceConfigSave: Boolean = false

    override val embyConfig: Flow<EmbyConfig?> = embyConfigState
    override val dandanplayConfig: Flow<DandanplayConfig?> = dandanplayConfigState

    override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        state.value = transform(state.value)
    }

    override suspend fun requestCacheClear(target: CacheClearTarget) {
        requests.emit(target)
    }

    override suspend fun saveEmbyConfig(config: EmbyConfig?): Boolean {
        if (failSourceConfigSave) return false
        embyConfigState.value = config
        return true
    }

    override suspend fun saveDandanplayConfig(config: DandanplayConfig?): Boolean {
        if (failSourceConfigSave) return false
        dandanplayConfigState.value = config
        return true
    }
}

fun testVideo(
    bvid: String,
    aid: Long = 1000L,
    cid: Long = 2000L,
    title: String = "视频 $bvid",
    upName: String = "UP",
): VideoSummary = VideoSummary(
    bvid = bvid,
    aid = aid,
    cid = cid,
    title = title,
    coverUrl = "https://i0.hdslb.com/$bvid.jpg",
    durationSec = 120L,
    up = UserSummary(mid = 42L, name = upName, avatarUrl = "https://i0.hdslb.com/avatar.jpg"),
    stat = VideoStat(viewCount = 10L, danmakuCount = 2L, likeCount = 3L, favoriteCount = 4L),
    publishedAtSec = 1_700_000_000L,
)

fun feedPage(
    items: List<FeedItem>,
    nextKey: String? = null,
    end: Boolean = false,
): FeedPage = FeedPage(items = items, nextKey = nextKey, end = end)

fun videoItem(video: VideoSummary): FeedItem = FeedItem.Video(video)
