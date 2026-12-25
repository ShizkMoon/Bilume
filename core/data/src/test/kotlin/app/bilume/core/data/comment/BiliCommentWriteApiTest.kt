package app.bilume.core.data.comment

import app.bilume.core.common.AppResult
import app.bilume.core.model.Comment
import app.bilume.core.model.CommentKind
import app.bilume.core.network.BiliWriteApi
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

class BiliCommentWriteApiTest {
    private class FakeWriteApi : BiliWriteApi {
        val calls = mutableListOf<String>()

        override suspend fun like(aid: Long, liked: Boolean): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun coin(aid: Long, count: Int, selectLike: Boolean): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun favorite(aid: Long, favorite: Boolean, folderId: Long?): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun modifyRelation(mid: Long, follow: Boolean): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun share(aid: Long): AppResult<Unit> = AppResult.Success(Unit)

        override suspend fun addComment(oid: Long, rootId: Long, parentId: Long, message: String): AppResult<Comment> {
            calls += "send:$oid:$rootId:$parentId:$message"
            return AppResult.Success(
                Comment(rpid = 9L, oid = oid, rootId = rootId, parentId = parentId, content = message, kind = CommentKind.Text),
            )
        }

        override suspend fun likeComment(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit> {
            calls += "like:$oid:$rpid:$liked"
            return AppResult.Success(Unit)
        }

        override suspend fun dislikeComment(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit> {
            calls += "dislike:$oid:$rpid:$disliked"
            return AppResult.Success(Unit)
        }
    }

    @Test
    fun `comment write api forwards send and reactions`() = runTest {
        val writeApi = FakeWriteApi()
        val api = BiliCommentWriteApi(writeApi)

        val sent = api.send(oid = 100L, rootId = 10L, parentId = 11L, content = "好")

        assertEquals(9L, (sent as AppResult.Success).value.rpid)
        assertEquals(AppResult.Success(Unit), api.like(100L, 9L, true))
        assertEquals(AppResult.Success(Unit), api.dislike(100L, 9L, false))
        assertEquals(
            listOf("send:100:10:11:好", "like:100:9:true", "dislike:100:9:false"),
            writeApi.calls,
        )
    }
}
