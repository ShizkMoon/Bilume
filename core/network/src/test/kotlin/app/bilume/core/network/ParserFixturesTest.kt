package app.bilume.core.network

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.CommentKind
import app.bilume.core.model.DynamicItem
import app.bilume.core.model.FeedItem
import app.bilume.core.model.SearchItem
import app.bilume.core.model.SearchType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParserFixturesTest {
    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "缺少 fixture: $name" }
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    private fun payload(name: String): JsonObject {
        val envelope = when (val parsed = BiliEnvelopeParser.parse(fixture(name), name)) {
            is AppResult.Success -> parsed.value
            is AppResult.Failure -> error("fixture 解析失败: ${parsed.error}")
        }
        assertEquals(0, envelope.code, "fixture 业务码应为 0")
        return assertNotNull(envelope.payloadObject, "fixture 缺少 data/result 对象")
    }

    @Test
    fun `envelope parser tolerates unknown fields and rejects malformed bodies`() {
        val envelope = (BiliEnvelopeParser.parse(
            """{"code":0,"message":"0","ttl":1,"data":{"x":1},"extra":{"y":[1,2]}}""",
            "test",
        ) as AppResult.Success).value
        assertEquals(0, envelope.code)
        assertEquals("0", envelope.message)
        assertNotNull(envelope.payloadObject)

        val resultEnvelope = (BiliEnvelopeParser.parse(
            """{"code":0,"message":"success","result":{"season_id":1}}""",
            "test",
        ) as AppResult.Success).value
        assertNull(resultEnvelope.data)
        assertEquals(1L, resultEnvelope.payloadObject?.long("season_id"))

        assertIs<AppError.Parse>((BiliEnvelopeParser.parse("", "empty") as AppResult.Failure).error)
        assertIs<AppError.Parse>((BiliEnvelopeParser.parse("[1,2]", "array") as AppResult.Failure).error)
        assertIs<AppError.Parse>((BiliEnvelopeParser.parse("not-json", "broken") as AppResult.Failure).error)
        assertIs<AppError.Parse>((BiliEnvelopeParser.parse("""{"message":"no code"}""", "nocode") as AppResult.Failure).error)
    }

    @Test
    fun `feed recommend parses video cards and keeps unknown cards as placeholder`() {
        val page = parseFeedPage(payload("feed_recommend.json"), popular = false)
        assertEquals("next-key-001", page.nextKey)
        assertFalse(page.end)
        assertEquals(3, page.items.size)

        val first = assertIs<FeedItem.Video>(page.items[0])
        assertEquals("BV1TEST000001", first.video.bvid)
        assertEquals(1001L, first.video.aid)
        assertEquals(10001001L, first.video.cid)
        assertEquals("测试视频 & 演示", first.video.title)
        assertEquals("https://i0.hdslb.com/bfs/archive/cover1.jpg", first.video.coverUrl)
        assertEquals(125L, first.video.durationSec)
        assertEquals(1_700_000_000L, first.video.publishedAtSec)
        assertEquals("合成简介", first.video.description)
        assertEquals(900000002L, first.video.up.mid)
        assertEquals("UP主甲", first.video.up.name)
        assertEquals("https://i0.hdslb.com/bfs/face/up1.jpg", first.video.up.avatarUrl)
        assertEquals(12_000L, first.video.stat.viewCount)
        assertEquals(300L, first.video.stat.likeCount)
        assertEquals(40L, first.video.stat.danmakuCount)
        assertEquals(12L, first.video.stat.replyCount)
        assertEquals(20L, first.video.stat.favoriteCount)
        assertEquals(5L, first.video.stat.coinCount)
        assertEquals(2L, first.video.stat.shareCount)
        assertEquals("合成推荐理由", first.reason)

        val unknown = assertIs<FeedItem.Unknown>(page.items[1])
        assertEquals("ad", unknown.type)
        assertEquals("2002", unknown.rawId)
        assertEquals("unknown:ad:2002", unknown.id)

        val third = assertIs<FeedItem.Video>(page.items[2])
        assertEquals("BV1TEST000003", third.video.bvid)
        assertEquals(185L, third.video.durationSec)
        assertEquals("无统计视频", third.video.title)
        assertEquals(42L, third.video.stat.viewCount)
        assertEquals(7L, third.video.stat.likeCount)
        assertNull(third.reason)
    }

    @Test
    fun `video view parses pages owner vip and stats`() {
        val detail = parseVideoDetail(payload("video_view.json"))
        assertEquals("BV1TEST000001", detail.bvid)
        assertEquals(900001L, detail.aid)
        assertEquals(10001001L, detail.cid)
        assertEquals("测试视频 & 演示", detail.title)
        assertEquals("https://i0.hdslb.com/bfs/archive/cover1.jpg", detail.coverUrl)
        assertEquals(3725L, detail.durationSec)
        assertEquals(1_700_000_000L, detail.publishedAtSec)
        assertEquals("科技", detail.categoryName)
        assertEquals(900000002L, detail.up.mid)
        assertEquals("UP主甲", detail.up.name)
        assertTrue(detail.up.isVip)
        assertEquals("年度大会员", detail.up.vipLabel)
        assertEquals(12_000L, detail.stat.viewCount)
        assertEquals(12L, detail.stat.replyCount)
        assertEquals(2, detail.pages.size)
        assertEquals(10001001L, detail.pages[0].cid)
        assertEquals(1, detail.pages[0].page)
        assertEquals("第一部分", detail.pages[0].title)
        assertEquals(1800L, detail.pages[0].durationSec)
        assertEquals(10001002L, detail.pages[1].cid)
        assertEquals(1925L, detail.pages[1].durationSec)
    }

    @Test
    fun `video related parses array and filters empty duplicate and current`() {
        val envelope = when (val parsed = BiliEnvelopeParser.parse(fixture("video_related.json"), "video_related.json")) {
            is AppResult.Success -> parsed.value
            is AppResult.Failure -> error("fixture 解析失败: ${parsed.error}")
        }
        assertEquals(0, envelope.code)
        assertNull(envelope.payloadObject)

        val related = parseVideoRelated(envelope.data, currentBvid = "BV1p2j26LE66")
        assertEquals(listOf("BV1AB411c7XX", "BV1CD411c7YY"), related.map { it.bvid })
        val first = related[0]
        assertEquals(116799186146823L, first.aid)
        assertEquals(39343230250L, first.cid)
        assertEquals("相关推荐 & 演示", first.title)
        assertEquals("https://i0.hdslb.com/bfs/archive/related1.jpg", first.coverUrl)
        assertEquals(32L, first.durationSec)
        assertEquals(1_766_670_100L, first.publishedAtSec)
        assertEquals(304580068L, first.up.mid)
        assertEquals("UP主乙", first.up.name)
        assertEquals(98765432101L, first.stat.viewCount)
        assertEquals(1200L, first.stat.danmakuCount)
        assertEquals(56789L, first.stat.likeCount)
        val minimal = related[1]
        assertEquals(116799186146824L, minimal.aid)
        assertEquals(95L, minimal.durationSec)
        assertEquals("https://i2.hdslb.com/bfs/archive/related2.jpg", minimal.coverUrl)
        assertEquals(0L, minimal.up.mid)
        assertEquals("", minimal.up.name)
        assertEquals(0L, minimal.stat.viewCount)

        assertTrue(parseVideoRelated(null, "BV1p2j26LE66").isEmpty())
        assertTrue(parseVideoRelated(JsonObject(emptyMap()), "BV1p2j26LE66").isEmpty())
    }

    @Test
    fun `search suggest parses value fallback to term and ignores html name`() {
        val suggestions = parseSearchSuggest(payload("search_suggest.json"))
        assertEquals(
            listOf("洛天依", "洛天依 演唱会", "洛天依 歌曲", "洛天依 翻唱"),
            suggestions,
        )
        assertFalse(suggestions.any { it.contains('<') || it.contains("suggest_high_light") })
        assertTrue(parseSearchSuggest(null).isEmpty())
        assertTrue(parseSearchSuggest(JsonObject(emptyMap())).isEmpty())
    }

    @Test
    fun `comments keep pinned order unknown placeholders and preview replies`() {
        val page = parseCommentPage(payload("comments.json"), oid = 900001L)
        assertEquals("cursor-2", page.nextCursor)
        assertFalse(page.end)
        assertEquals(5, page.comments.size)
        assertEquals(listOf(5001L, 5002L, 5003L, 5004L, 0L), page.comments.map { it.rpid })

        val pinned = page.comments[0]
        assertTrue(pinned.isPinned)
        assertEquals("置顶评论", pinned.content)
        assertEquals(900001L, pinned.oid)
        assertEquals(99, pinned.likeCount)
        assertEquals(CommentKind.Text, pinned.kind)
        assertEquals("https://i0.hdslb.com/bfs/face/c1.jpg", pinned.author.avatarUrl)

        val upPinned = page.comments[1]
        assertTrue(upPinned.isPinned)
        assertEquals("UP 置顶", upPinned.content)
        assertEquals("UP主甲", upPinned.author.name)

        val normal = page.comments[2]
        assertFalse(normal.isPinned)
        assertEquals("普通评论", normal.content)
        assertEquals(2, normal.replyCount)
        assertEquals(4, normal.author.level)
        assertEquals(2, normal.replies.size)
        assertEquals(6001L, normal.replies[0].rpid)
        assertEquals(5003L, normal.replies[0].rootId)
        assertEquals("普通用户", normal.replies[0].replyToName)
        assertEquals(5003L, normal.replies[1].rootId)
        assertNull(normal.replies[1].replyToName)

        val unknown = page.comments[3]
        assertEquals(CommentKind.Unknown, unknown.kind)
        assertEquals("[暂不支持的内容]", unknown.content)
        assertEquals("11", unknown.rawType)

        val zeroRpid = page.comments[4]
        assertEquals(CommentKind.Unknown, zeroRpid.kind)
        assertEquals("[暂不支持的内容]", zeroRpid.content)
        assertEquals("99", zeroRpid.rawType)
    }

    @Test
    fun `replies use page numbers and compute next cursor`() {
        val page = parseReplyPage(payload("replies.json"), rootRpid = 5003L)
        assertEquals(2, page.replies.size)
        assertEquals("回复一", page.replies[0].content)
        assertEquals(5003L, page.replies[0].rootId)
        assertEquals("2", page.nextCursor)
        assertFalse(page.end)

        val endPage = parseReplyPage(null, rootRpid = 5003L)
        assertTrue(endPage.end)
        assertNull(endPage.nextCursor)
    }

    @Test
    fun `dynamic feed dispatches heterogeneous modules and preserves unknown`() {
        val page = parseDynamicPage(payload("dynamic_feed.json"))
        assertEquals("offset-2", page.offset)
        assertTrue(page.hasMore)
        assertEquals(6, page.items.size)
        assertEquals(
            listOf(
                DynamicItem.Video::class,
                DynamicItem.ImageText::class,
                DynamicItem.Text::class,
                DynamicItem.Forward::class,
                DynamicItem.Unknown::class,
                DynamicItem.Forward::class,
            ),
            page.items.map { it::class },
        )

        val video = page.items[0] as DynamicItem.Video
        assertEquals("dyn-1", video.id)
        assertEquals("UP主甲", video.author.name)
        assertEquals(1_700_001_000L, video.publishedAtSec)
        assertEquals(10, video.stats.likeCount)
        assertTrue(video.stats.liked)
        assertEquals(2, video.stats.forwardCount)
        assertEquals(3, video.stats.commentCount)
        assertEquals("动态简介", video.content)
        assertEquals("BV1TEST000001", video.video.bvid)
        assertEquals("投稿视频", video.video.title)
        assertEquals(312L, video.video.durationSec)
        assertEquals("https://i0.hdslb.com/bfs/archive/cover1.jpg", video.video.coverUrl)

        val imageText = page.items[1] as DynamicItem.ImageText
        assertEquals("UP主乙", imageText.author.name)
        assertEquals(listOf("https://i0.hdslb.com/pic/a.jpg", "https://i0.hdslb.com/pic/b.jpg"), imageText.images)
        assertEquals(4, imageText.stats.likeCount)

        val text = page.items[2] as DynamicItem.Text
        assertEquals("纯文字动态", text.content)
        assertEquals("文字用户", text.author.name)

        val forward = page.items[3] as DynamicItem.Forward
        assertEquals("转发语", forward.content)
        assertFalse(forward.originalUnavailable)
        val original = assertIs<DynamicItem.Text>(forward.original)
        assertEquals("原动态正文", original.content)
        assertEquals("原作者", original.author.name)

        val unknown = page.items[4] as DynamicItem.Unknown
        assertEquals("dyn-5", unknown.id)
        assertEquals("DYNAMIC_TYPE_LIVE_RCMD", unknown.rawType)
        assertEquals("直播卡片", unknown.author.name)

        val brokenForward = page.items[5] as DynamicItem.Forward
        assertTrue(brokenForward.originalUnavailable)
        assertNull(brokenForward.original)
    }

    @Test
    fun `search all parses mixed groups and unknown groups`() {
        val result = parseSearch(payload("search_all.json"), keyword = "测试", type = SearchType.All, page = 1)
        assertEquals("测试", result.keyword)
        assertEquals(SearchType.All, result.type)
        assertEquals(1, result.page)
        assertEquals(5, result.totalPages)
        assertEquals(98, result.total)
        assertFalse(result.end)
        assertEquals(4, result.items.size)

        val video = assertIs<SearchItem.Video>(result.items[0])
        assertEquals("BV1TEST000001", video.video.bvid)
        assertEquals("搜索视频", video.video.title)
        assertEquals("<em class=\"keyword\">搜索</em>视频", video.highlightTitle)
        assertEquals("https://i0.hdslb.com/bfs/archive/cover1.jpg", video.video.coverUrl)
        assertEquals(312L, video.video.durationSec)
        assertEquals("UP主甲", video.video.up.name)
        assertEquals(900000002L, video.video.up.mid)
        assertEquals(1234L, video.video.stat.viewCount)
        assertEquals(12L, video.video.stat.danmakuCount)
        assertEquals(5L, video.video.stat.favoriteCount)

        val unknownVideo = assertIs<SearchItem.Unknown>(result.items[1])
        assertEquals("video", unknownVideo.rawType)
        assertEquals("推广位", unknownVideo.title)

        val user = assertIs<SearchItem.User>(result.items[2])
        assertEquals(900000002L, user.user.mid)
        assertEquals("UP主甲", user.user.name)
        assertEquals(6, user.user.level)
        assertEquals(500, user.fanCount)
        assertEquals(20, user.videoCount)

        val unknownGroup = assertIs<SearchItem.Unknown>(result.items[3])
        assertEquals("article", unknownGroup.rawType)
        assertEquals("专栏文章", unknownGroup.title)
    }

    @Test
    fun `search video endpoint returns page metadata and end flag`() {
        val data = BiliJson.parseToJsonElement(
            """
            {"page":2,"numPages":2,"numResults":40,"result":[
              {"bvid":"BV1TEST000001","aid":900001,"title":"视频","author":"UP","mid":1,"play":10,"duration":"01:01"}
            ]}
            """.trimIndent(),
        ) as JsonObject
        val result = parseSearch(data, keyword = "k", type = SearchType.Video, page = 2)
        assertTrue(result.end)
        assertEquals(1, result.items.size)
        assertIs<SearchItem.Video>(result.items.single())
    }

    @Test
    fun `playurl parses dash tracks and segment base`() {
        val play = parsePlayUrlData(payload("playurl.json"))
        assertEquals(80, play.quality)
        assertEquals(listOf(80, 64, 32), play.acceptQuality)
        assertEquals(listOf("高清 1080P", "高清 720P", "清晰 480P"), play.acceptDescription)
        assertEquals("hdflv2,flv,flv720", play.acceptFormat)
        assertEquals(3_725_000L, play.timelengthMs)
        assertEquals(false, play.isPreview)
        assertEquals(2, play.supportFormats.size)
        val format = play.supportFormats[0]
        assertEquals(80, format.quality)
        assertEquals("1080P 高清", format.newDescription)
        assertEquals("1080P", format.displayDesc)
        assertTrue(format.needLogin)
        assertFalse(format.needVip)
        assertEquals(1, format.canWatchQnReason)
        assertFalse(play.supportFormats[1].needLogin)

        val dash = assertNotNull(play.dash)
        assertEquals(3_725_000L, dash.durationMs)
        assertEquals(1, dash.video.size)
        val video = dash.video.single()
        assertEquals(80, video.id)
        assertEquals("https://upos-sz-mirrorcos.bilivideo.com/seg/video.m4s", video.baseUrl)
        assertEquals(listOf("https://upos-hz-mirrorakam.akamaized.net/seg/video-bak.m4s"), video.backupUrls)
        assertEquals(2_500_000L, video.bandwidth)
        assertEquals("video/mp4", video.mimeType)
        assertEquals("avc1.640032", video.codecs)
        assertEquals(1920, video.width)
        assertEquals(1080, video.height)
        assertEquals("30.000", video.frameRate)
        assertEquals(7, video.codecid)
        assertEquals(SegmentBaseInfo("0-1000", "1001-2000"), video.segmentBase)

        assertEquals(1, dash.audio.size)
        assertEquals("mp4a.40.2", dash.audio.single().codecs)
        assertEquals(SegmentBaseInfo(), dash.audio.single().segmentBase)
        assertTrue(play.durl.isEmpty())
    }

    @Test
    fun `playurl durl fallback and missing fields tolerate`() {
        val data = BiliJson.parseToJsonElement(
            """
            {"quality":32,"durl":[{"url":"https://upos.example.invalid/1.flv","backup_url":["https://upos.example.invalid/1-bak.flv"],"length":1000,"order":1}],"unknown":true}
            """.trimIndent(),
        ) as JsonObject
        val play = parsePlayUrlData(data)
        assertEquals(32, play.quality)
        assertNull(play.dash)
        assertNull(play.isPreview)
        assertEquals(1, play.durl.size)
        assertEquals("https://upos.example.invalid/1.flv", play.durl[0].url)
        assertEquals(listOf("https://upos.example.invalid/1-bak.flv"), play.durl[0].backupUrls)
        assertEquals(1000L, play.durl[0].lengthMs)
        assertEquals(1, play.durl[0].order)
        assertTrue(play.supportFormats.isEmpty())
    }

    @Test
    fun `player v2 parses subtitles and view points`() {
        val info = parsePlayerV2Data(payload("player_v2.json"))
        assertEquals(1, info.subtitles.size)
        assertEquals("zh-CN", info.subtitles[0].lan)
        assertEquals("中文（简体）", info.subtitles[0].lanDoc)
        assertEquals("https://aisubtitle.hdslb.com/bfs/ai_subtitle/test.json", info.subtitles[0].subtitleUrl)
        assertEquals(111L, info.subtitles[0].id)
        assertEquals(2, info.viewPoints.size)
        assertEquals("开场", info.viewPoints[0].content)
        assertEquals(0L, info.viewPoints[0].fromSec)
        assertEquals(60L, info.viewPoints[0].toSec)
        assertEquals("", info.viewPoints[0].imgUrl)
        assertEquals("正片", info.viewPoints[1].content)
        assertEquals("https://i0.hdslb.com/bfs/vp/1.jpg", info.viewPoints[1].imgUrl)
        assertNull(info.viewPoints[1].logoUrl)

        val empty = parsePlayerV2Data(JsonObject(emptyMap()))
        assertTrue(empty.subtitles.isEmpty())
        assertTrue(empty.viewPoints.isEmpty())
    }

    @Test
    fun `history parses cursor and skips entries without video identity`() {
        val page = parseHistory(payload("history.json"))
        assertEquals("1700009000:1700008000", page.nextCursor)
        assertFalse(page.end)
        assertEquals(2, page.items.size)
        val first = page.items[0]
        assertEquals("BV1TEST000001", first.bvid)
        assertEquals(10001001L, first.cid)
        assertEquals("历史视频一", first.title)
        assertEquals("https://i0.hdslb.com/bfs/archive/cover1.jpg", first.coverUrl)
        assertEquals("UP主甲", first.upName)
        assertEquals(100_000L, first.progressMs)
        assertEquals(500_000L, first.durationMs)
        assertEquals(1_700_008_000L, first.updatedAtSec)

        val second = page.items[1]
        assertEquals("BV1TEST000003", second.bvid)
        assertEquals(0L, second.cid)
        assertEquals(0L, second.progressMs)
        assertEquals(60_000L, second.durationMs)
        assertEquals("https://i0.hdslb.com/bfs/archive/cover3.jpg", second.coverUrl)
    }

    @Test
    fun `history end state when cursor max is zero or list empty`() {
        val data = BiliJson.parseToJsonElement(
            """{"cursor":{"max":0,"view_at":123},"list":[{"title":"t","view_at":1,"history":{"bvid":"BV1TEST000001","cid":1}}]}""",
        ) as JsonObject
        val page = parseHistory(data)
        assertTrue(page.end)
        assertNull(page.nextCursor)
        assertEquals(1, page.items.size)
    }

    @Test
    fun `favorite items and folders parse with URL normalization`() {
        val itemsPage = parseFavoriteItems(payload("fav_items.json"))
        assertTrue(itemsPage.hasMore)
        assertEquals(2, itemsPage.items.size)
        val first = itemsPage.items[0]
        assertEquals("7001", first.mediaId)
        assertEquals("BV1TEST000001", first.bvid)
        assertEquals("收藏视频一", first.title)
        assertEquals("https://i0.hdslb.com/bfs/archive/cover1.jpg", first.coverUrl)
        assertEquals("UP主甲", first.upName)
        assertEquals(1_700_005_000L, first.addedAtSec)
        val second = itemsPage.items[1]
        assertEquals("https://i0.hdslb.com/bfs/archive/cover2.jpg", second.coverUrl)
        assertEquals("UP主乙", second.upName)

        val folders = parseFavoriteFolders(payload("fav_folders.json"))
        assertEquals(2, folders.size)
        assertEquals("7000", folders[0].mediaId)
        assertEquals("默认收藏夹", folders[0].title)
        assertEquals(2, folders[0].count)
        assertEquals(1_700_005_000L, folders[0].updatedAtSec)
        assertEquals("456", folders[1].mediaId)
        assertEquals("合成收藏夹", folders[1].title)
        assertEquals(9, folders[1].count)
        assertEquals(1_700_001_000L, folders[1].updatedAtSec)
    }

    @Test
    fun `null data yields empty tolerant pages instead of throwing`() {
        assertTrue(parseFeedPage(null, popular = false).items.isEmpty())
        assertTrue(parseFeedPage(null, popular = true).end)
        assertTrue(parseCommentPage(null, 1L).comments.isEmpty())
        assertTrue(parseReplyPage(null, 1L).replies.isEmpty())
        assertTrue(parseDynamicPage(null).items.isEmpty())
        assertTrue(parseFavoriteItems(null).items.isEmpty())
        assertTrue(parseFavoriteFolders(null).isEmpty())
        assertTrue(parseHistory(null).items.isEmpty())
        assertTrue(parseSearch(null, "k", SearchType.All, 1).items.isEmpty())
        assertEquals("https://cdn.example.invalid/a.jpg", normalizeUrl("//cdn.example.invalid/a.jpg"))
    }

    @Test
    fun `comment reactions parse action flags and reply mention prefix`() {
        val liked = parseComment(
            Json.parseToJsonElement(
                """{"rpid":1,"root":0,"parent":0,"action":1,"like":3,"content":{"message":"赞了"},"member":{"mid":1,"uname":"甲"},"ctime":1}""",
            ).jsonObject,
            oidFallback = 9L,
        )
        assertTrue(liked.liked)
        assertFalse(liked.disliked)

        val disliked = parseComment(
            Json.parseToJsonElement(
                """{"rpid":2,"root":0,"parent":0,"action":2,"like":4,"content":{"message":"踩了"},"member":{"mid":1,"uname":"甲"},"ctime":1}""",
            ).jsonObject,
            oidFallback = 9L,
        )
        assertFalse(disliked.liked)
        assertTrue(disliked.disliked)

        val reply = parseReply(
            Json.parseToJsonElement(
                """{"rpid":3,"root":1,"parent":2,"like":0,"content":{"message":"回复 @乙 : 内容","pictures":[{"img_src":"//i0.hdslb.com/a.jpg"}],"emote":{"[微笑]":{"url":"//i0.hdslb.com/e.png"}}},"member":{"mid":1,"uname":"甲"},"ctime":1}""",
            ).jsonObject,
            rootFallback = 1L,
        )
        assertEquals("内容", reply.content)
        assertEquals("乙", reply.replyToName)
        assertEquals(listOf("https://i0.hdslb.com/a.jpg"), reply.images)
        assertEquals("https://i0.hdslb.com/e.png", reply.emotes["[微笑]"])
    }

    @Test
    fun `dynamic basic fields drive comment oid and type`() {
        val item = parseDynamicPage(
            Json.parseToJsonElement(
                """{"items":[{"id_str":"123456","type":"DYNAMIC_TYPE_DRAW","basic":{"comment_id_str":"9001","comment_type":12},"modules":{"module_author":{"mid":1,"name":"甲","pub_ts":1700000000},"module_dynamic":{"major":{"type":"MAJOR_TYPE_OPUS","opus":{"title":"文章","summary":{"text":"摘要"}}}}}}]}""",
            ).jsonObject,
        ).items.single()
        val target = assertNotNull(item.commentTarget)
        assertEquals(9001L, target.oid)
        assertEquals(12, target.type)
    }
}
