package app.bilume.core.data.comment

import app.bilume.core.common.AppResult
import app.bilume.core.model.Comment
import app.bilume.core.network.BiliWriteApi

/** 把评论发表与点赞/点踩端点适配为 [CommentWriteApi]。 */
class BiliCommentWriteApi(
    private val writeApi: BiliWriteApi,
) : CommentWriteApi {
    override suspend fun send(
        oid: Long,
        rootId: Long,
        parentId: Long,
        content: String,
    ): AppResult<Comment> = writeApi.addComment(
        oid = oid,
        rootId = rootId,
        parentId = parentId,
        message = content,
    )

    override suspend fun like(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit> =
        writeApi.likeComment(oid = oid, rpid = rpid, liked = liked)

    override suspend fun dislike(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit> =
        writeApi.dislikeComment(oid = oid, rpid = rpid, disliked = disliked)
}
