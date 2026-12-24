package app.bilume.core.data.anime

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.danmaku.DanmakuRepository
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.model.SearchResult
import app.bilume.core.model.SearchType
import app.bilume.core.model.VideoDetail
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.test.assertIs

class RepositoryAnimeDanmakuPortTest {
    @Test
    fun searchVideos_callsBiliSearchWithVideoTypeAndFirstPage() = runTest {
        val captured = ArrayList<Array<Any?>>()
        val api = fakeBiliApi(
            mapOf(
                "search" to { args ->
                    captured += args
                    AppResult.Success(SearchResult(keyword = args[0] as String, type = SearchType.Video))
                },
            ),
        )
        val port = RepositoryAnimeDanmakuPort(
            biliApi = api,
            danmakuRepository = DanmakuRepository(
                api = api,
                scope = backgroundScope,
                dispatcherProvider = testDispatchers(),
            ),
        )

        val result = port.searchVideos("进击的巨人")

        val value = assertIs<AppResult.Success<SearchResult>>(result).value
        assertEquals("进击的巨人", value.keyword)
        assertEquals(1, captured.size)
        assertEquals("进击的巨人", captured.single()[0])
        assertEquals(SearchType.Video, captured.single()[1])
        assertEquals(1, captured.single()[2])
    }

    @Test
    fun videoCid_mapsVideoViewCid_andPassesFailureThrough() = runTest {
        val requested = ArrayList<String>()
        var fail = false
        val api = fakeBiliApi(
            mapOf(
                "videoView" to { args ->
                    val bvid = args[0] as String
                    requested += bvid
                    if (fail) {
                        AppResult.Failure(AppError.Http(404))
                    } else {
                        AppResult.Success(VideoDetail(bvid = bvid, cid = 4321L))
                    }
                },
            ),
        )
        val port = RepositoryAnimeDanmakuPort(
            biliApi = api,
            danmakuRepository = DanmakuRepository(
                api = api,
                scope = backgroundScope,
                dispatcherProvider = testDispatchers(),
            ),
        )

        assertEquals(AppResult.Success(4321L), port.videoCid("BV1xx411c7mD"))

        fail = true
        assertEquals(AppResult.Failure(AppError.Http(404)), port.videoCid("BV1fail"))
        assertEquals(listOf("BV1xx411c7mD", "BV1fail"), requested)
    }
}
