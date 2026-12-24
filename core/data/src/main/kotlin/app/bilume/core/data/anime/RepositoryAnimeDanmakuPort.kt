package app.bilume.core.data.anime

import app.bilume.core.common.AppResult
import app.bilume.core.common.map
import app.bilume.core.data.danmaku.DanmakuRepository
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.model.SearchResult
import app.bilume.core.model.SearchType
import app.bilume.core.network.BiliApi

/**
 * 基于 B 站搜索与 [DanmakuRepository] 的弹幕端口实现。
 */
class RepositoryAnimeDanmakuPort(
    private val biliApi: BiliApi,
    private val danmakuRepository: DanmakuRepository,
) : AnimeDanmakuPort {
    override suspend fun searchVideos(keyword: String): AppResult<SearchResult> =
        biliApi.search(keyword, SearchType.Video, 1)

    override suspend fun videoCid(bvid: String): AppResult<Long> =
        biliApi.videoView(bvid).map { it.cid }

    override suspend fun loadSegment(cid: Long, segmentIndex: Int): AppResult<DanmakuSegment> =
        danmakuRepository.loadSegment(cid, segmentIndex)
}
