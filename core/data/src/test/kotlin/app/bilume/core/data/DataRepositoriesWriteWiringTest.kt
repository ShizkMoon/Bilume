package app.bilume.core.data

import app.bilume.core.common.AppResult
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.model.Comment
import app.bilume.core.model.CommentKind
import app.bilume.core.network.BiliWriteApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class DataRepositoriesWriteWiringTest {
    private class RecordingWriteApi : BiliWriteApi {
        val calls = mutableListOf<String>()

        override suspend fun like(aid: Long, liked: Boolean): AppResult<Unit> {
            calls += "like:$aid:$liked"
            return AppResult.Success(Unit)
        }

        override suspend fun coin(aid: Long, count: Int, selectLike: Boolean): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun favorite(aid: Long, favorite: Boolean, folderId: Long?): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun modifyRelation(mid: Long, follow: Boolean): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun share(aid: Long): AppResult<Unit> = AppResult.Success(Unit)

        override suspend fun addComment(oid: Long, rootId: Long, parentId: Long, message: String): AppResult<Comment> {
            calls += "send:$oid:$message"
            return AppResult.Success(
                Comment(rpid = 1L, oid = oid, content = message, createdAtSec = 1L, kind = CommentKind.Text),
            )
        }

        override suspend fun likeComment(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun dislikeComment(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit> = AppResult.Success(Unit)
    }

    private fun TestScope.repositories(writeApi: BiliWriteApi): DataRepositories =
        DataRepositoryFactory.create(
            api = fakeBiliApi(emptyMap()),
            writeApi = writeApi,
            database = null,
            cookieStore = null,
            settingsRepository = null,
            scope = this,
            dispatcherProvider = testDispatchers(),
        )

    @Test
    fun `factory wires write api into action and comment repositories`() = runTest {
        val writeApi = RecordingWriteApi()
        val repositories = repositories(writeApi)

        val action = repositories.action.toggleLike(bvid = "BV1", aid = 123L, currentLiked = false, currentLikeCount = 0)
        val comment = repositories.comment.sendComment(oid = 456L, content = " 你好 ")

        assertIs<AppResult.Success<*>>(action)
        assertEquals("你好", assertIs<AppResult.Success<Comment>>(comment).value.content)
        assertEquals(listOf("like:123:true", "send:456:你好"), writeApi.calls)
    }
}
