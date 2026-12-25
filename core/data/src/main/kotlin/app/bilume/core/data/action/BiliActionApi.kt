package app.bilume.core.data.action

import app.bilume.core.common.AppResult
import app.bilume.core.network.BiliWriteApi

/** 把 core:network 的写端点适配为界面使用的 [ActionApi]。 */
class BiliActionApi(
    private val writeApi: BiliWriteApi,
) : ActionApi {
    override suspend fun like(bvid: String, aid: Long, liked: Boolean): AppResult<Unit> =
        writeApi.like(aid = aid, liked = liked)

    override suspend fun coin(bvid: String, aid: Long, count: Int): AppResult<Unit> =
        writeApi.coin(aid = aid, count = count, selectLike = false)

    override suspend fun favorite(
        bvid: String,
        aid: Long,
        favorite: Boolean,
        folderId: Long?,
    ): AppResult<Unit> = writeApi.favorite(aid = aid, favorite = favorite, folderId = folderId)

    override suspend fun follow(mid: Long, follow: Boolean): AppResult<Unit> =
        writeApi.modifyRelation(mid = mid, follow = follow)

    override suspend fun forward(bvid: String, aid: Long, content: String?): AppResult<Unit> =
        writeApi.share(aid = aid)

    override suspend fun likeDynamic(dynamicId: String, liked: Boolean): AppResult<Unit> =
        writeApi.likeDynamic(dynamicId = dynamicId, liked = liked)
}
