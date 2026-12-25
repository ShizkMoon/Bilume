package app.bilume.core.data.action

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.Comment
import app.bilume.core.network.BiliWriteApi
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class BiliActionApiTest {
    private class FakeWriteApi : BiliWriteApi {
        val calls = mutableListOf<String>()
        var failLike: AppResult.Failure? = null

        override suspend fun like(aid: Long, liked: Boolean): AppResult<Unit> {
            calls += "like:$aid:$liked"
            return failLike ?: AppResult.Success(Unit)
        }

        override suspend fun coin(aid: Long, count: Int, selectLike: Boolean): AppResult<Unit> {
            calls += "coin:$aid:$count:$selectLike"
            return AppResult.Success(Unit)
        }

        override suspend fun favorite(aid: Long, favorite: Boolean, folderId: Long?): AppResult<Unit> {
            calls += "favorite:$aid:$favorite:$folderId"
            return AppResult.Success(Unit)
        }

        override suspend fun modifyRelation(mid: Long, follow: Boolean): AppResult<Unit> {
            calls += "follow:$mid:$follow"
            return AppResult.Success(Unit)
        }

        override suspend fun share(aid: Long): AppResult<Unit> {
            calls += "share:$aid"
            return AppResult.Success(Unit)
        }

        override suspend fun addComment(oid: Long, rootId: Long, parentId: Long, message: String): AppResult<Comment> =
            AppResult.Failure(AppError.Unknown(null))

        override suspend fun likeComment(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit> =
            AppResult.Success(Unit)

        override suspend fun dislikeComment(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit> =
            AppResult.Success(Unit)
    }

    @Test
    fun `action api forwards every action to write api`() = runTest {
        val writeApi = FakeWriteApi()
        val api = BiliActionApi(writeApi)

        assertEquals(AppResult.Success(Unit), api.like("BV1", 10L, true))
        assertEquals(AppResult.Success(Unit), api.coin("BV1", 10L, 2))
        assertEquals(AppResult.Success(Unit), api.favorite("BV1", 10L, true, 5L))
        assertEquals(AppResult.Success(Unit), api.follow(77L, true))
        assertEquals(AppResult.Success(Unit), api.forward("BV1", 10L, "转发"))

        assertEquals(
            listOf(
                "like:10:true",
                "coin:10:2:false",
                "favorite:10:true:5",
                "follow:77:true",
                "share:10",
            ),
            writeApi.calls,
        )
    }

    @Test
    fun `action api propagates write failure`() = runTest {
        val writeApi = FakeWriteApi()
        writeApi.failLike = AppResult.Failure(AppError.Api(-101, "未登录", ApiErrorKind.Unauthorized))

        val result = BiliActionApi(writeApi).like("BV1", 10L, true)

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
        assertEquals(-101, error.code)
        assertEquals(ApiErrorKind.Unauthorized, error.kind)
    }
}
