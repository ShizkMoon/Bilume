package app.bilume.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreModelTest {

    @Test
    fun `video summary is immutable through copy`() {
        val original = VideoSummary(
            bvid = "BV1xx",
            title = "原始标题",
            up = UserSummary(mid = 100L, name = "UP"),
            stat = VideoStat(viewCount = 10_000L),
        )
        val updated = original.copy(title = "新标题")

        assertEquals("原始标题", original.title)
        assertEquals("新标题", updated.title)
        assertEquals(original, original.copy())

        val card: VideoCard = VideoSummary(bvid = "BV1")
        assertEquals("BV1", card.bvid)
    }

    @Test
    fun `feed unknown item has stable placeholder id`() {
        val unknown = FeedItem.Unknown(type = "banner", rawId = "42")
        assertEquals("unknown:banner:42", unknown.id)

        val video = FeedItem.Video(video = VideoSummary(bvid = "BV1"), reason = "推荐")
        assertEquals("BV1", video.id)
        assertEquals("推荐", video.reason)
    }

    @Test
    fun `dynamic unknown and forward preserve nested placeholder`() {
        val unknown = DynamicItem.Unknown(id = "d1", rawType = "new_type")
        val forward = DynamicItem.Forward(
            id = "d2",
            content = "转发内容",
            original = unknown,
        )

        val nested = forward.original as DynamicItem.Unknown
        assertEquals("new_type", nested.rawType)
        assertTrue(nested.author.name.isEmpty())

        val imageText = DynamicItem.ImageText(id = "d3", content = "图文", images = listOf("a", "b"))
        assertEquals(2, imageText.images.size)
        assertTrue(imageText.title == null)
    }

    @Test
    fun `pgc models tolerate missing fields`() {
        val season = PgcSeason()
        assertEquals(0L, season.seasonId)
        assertEquals(PgcRights(), season.rights)
        assertNull(season.rating)
        assertTrue(season.episodes.isEmpty())
        assertTrue(season.sections.isEmpty())

        val episode = PgcEpisode(epId = 7L, cid = 8L, aid = 9L)
        assertEquals(7L, episode.epId)
        assertNull(episode.bvid)
        assertNull(episode.badge)
        assertEquals(0, episode.status)

        val section = PgcSection(type = 1, title = "正片", episodes = listOf(episode))
        assertEquals(listOf(episode), section.episodes)
    }

    @Test
    fun `message enums cover draft sending sent failed and unknown kind`() {
        assertEquals(
            listOf("Draft", "Sending", "Sent", "Failed"),
            MessageState.entries.map { it.name },
        )
        assertEquals(
            listOf(
                "Text",
                "Image",
                "Sticker",
                "VideoCard",
                "DynamicCard",
                "ArticleCard",
                "LinkCard",
                "Notice",
                "Hint",
                "Card",
                "Unknown",
            ),
            MessageKind.entries.map { it.name },
        )

        val pending = Message(localId = "local-1", state = MessageState.Sending)
        assertEquals(MessageKind.Unknown, pending.kind)
        assertEquals("local-1", pending.localId)
        assertFalse(pending.state == MessageState.Sent)

        val draft = MessageDraft(sessionId = "s1", text = "草稿")
        assertEquals("草稿", draft.text)
        assertNull(draft.replyToMsgId)
    }

    @Test
    fun `search types and empty result defaults`() {
        assertEquals(listOf("All", "Video", "User"), SearchType.entries.map { it.name })

        val result = SearchResult()
        assertEquals(SearchType.All, result.type)
        assertEquals(1, result.page)
        assertTrue(result.items.isEmpty())
        assertFalse(result.end)

        val userItem = SearchItem.User(UserSummary(mid = 1L, name = "用户"))
        assertEquals("用户", userItem.user.name)
    }

    @Test
    fun `history progress fraction clamps and handles unknown duration`() {
        assertEquals(0.5f, HistoryItem(progressMs = 500, durationMs = 1000).progressFraction)
        assertEquals(1f, HistoryItem(progressMs = 2000, durationMs = 1000).progressFraction)
        assertEquals(0f, HistoryItem(progressMs = -50, durationMs = 1000).progressFraction)
        assertEquals(0f, HistoryItem(progressMs = 500, durationMs = 0).progressFraction)
    }

    @Test
    fun `comments default not pinned without reply preview`() {
        val comment = Comment(rpid = 1L)
        assertFalse(comment.isPinned)
        assertFalse(comment.liked)
        assertTrue(comment.replies.isEmpty())
        assertEquals(0, comment.replyCount)

        val reply = Reply(rpid = 2L, replyToName = "某人")
        assertEquals("某人", reply.replyToName)

        val unknown = Comment(kind = CommentKind.Unknown, content = "不支持的类型", rawType = "note")
        assertEquals(CommentKind.Unknown, unknown.kind)
        assertEquals("note", unknown.rawType)
    }

    @Test
    fun `conversation and library items default safely`() {
        val conversation = Conversation()
        assertEquals(0, conversation.unreadCount)
        assertEquals(0L, conversation.lastTimeSec)

        val favorite = FavoriteItem(mediaId = "m1", bvid = "BV1")
        assertEquals("m1", favorite.mediaId)

        val watchLater = WatchLaterItem(bvid = "BV2", progressMs = 1000)
        assertEquals("BV2", watchLater.bvid)
        assertEquals(1000L, watchLater.progressMs)

        val space = UserSpace()
        assertFalse(space.isFollowing)
        assertTrue(space.videos.isEmpty())
    }
}
