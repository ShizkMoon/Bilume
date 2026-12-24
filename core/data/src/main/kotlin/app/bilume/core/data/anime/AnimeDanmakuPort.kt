package app.bilume.core.data.anime

import app.bilume.core.common.AppResult
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.model.SearchResult

/**
 * 弹幕匹配与加载端口：封装 B 站视频搜索、cid 查询与弹幕分段加载。
 */
interface AnimeDanmakuPort {
    suspend fun searchVideos(keyword: String): AppResult<SearchResult>

    suspend fun videoCid(bvid: String): AppResult<Long>

    suspend fun loadSegment(cid: Long, segmentIndex: Int): AppResult<DanmakuSegment>
}
