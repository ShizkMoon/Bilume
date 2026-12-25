package app.bilume.core.network

import app.bilume.core.model.Comment
import app.bilume.core.model.CommentKind
import app.bilume.core.model.CommentTarget
import app.bilume.core.model.DynamicItem
import app.bilume.core.model.DynamicStats
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.FeedItem
import app.bilume.core.model.FeedPage
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.Reply
import app.bilume.core.model.SearchItem
import app.bilume.core.model.SearchResult
import app.bilume.core.model.SearchType
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoPage
import app.bilume.core.model.VideoStat
import app.bilume.core.model.VideoSummary
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val UNSUPPORTED_COMMENT_PLACEHOLDER = "[暂不支持的内容]"

internal fun normalizeUrl(url: String?): String {
    val trimmed = url?.trim().orEmpty()
    if (trimmed.isEmpty()) return ""
    return when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://") -> "https://" + trimmed.removePrefix("http://")
        else -> trimmed
    }
}

internal fun parseDurationSeconds(element: JsonElement?): Long {
    val primitive = element as? JsonPrimitive ?: return 0L
    if (primitive is JsonNull) return 0L
    val text = primitive.content.trim()
    if (text.isEmpty()) return 0L
    if (text.contains(':')) {
        return text.split(':').fold(0L) { acc, part -> acc * 60 + (part.trim().toLongOrNull() ?: 0L) }
    }
    return text.toLongOrNull() ?: text.toDoubleOrNull()?.toLong() ?: 0L
}

internal fun stripHtml(raw: String): String {
    if (raw.isEmpty()) return raw
    val withoutTags = raw.replace(Regex("<[^>]*>"), "")
    return withoutTags
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}

internal fun parseUserSummary(obj: JsonObject?): UserSummary {
    if (obj == null) return UserSummary()
    val vip = obj.obj("vip")
    val vipLabel = vip?.obj("label")?.stringOrNull("text")
        ?: obj.stringOrNull("vip_label")
        ?: obj.stringOrNull("vipLabel")
    val vipStatus = vip?.intOrNull("vipStatus") ?: vip?.intOrNull("status")
    val isVip = (vipStatus != null && vipStatus != 0) || !vipLabel.isNullOrBlank() || obj.boolOrNull("is_vip") == true
    val level = obj.obj("level_info")?.intOrNull("current_level") ?: obj.intOrNull("level") ?: 0
    return UserSummary(
        mid = obj.longOrNull("mid") ?: obj.longOrNull("uid") ?: 0L,
        name = obj.stringOrNull("uname") ?: obj.stringOrNull("name") ?: obj.stringOrNull("author") ?: "",
        avatarUrl = normalizeUrl(obj.stringOrNull("face") ?: obj.stringOrNull("avatar") ?: obj.stringOrNull("upic")),
        level = level,
        isVip = isVip,
        vipLabel = vipLabel?.takeIf { it.isNotBlank() },
        sign = obj.stringOrNull("sign") ?: obj.stringOrNull("usign") ?: obj.stringOrNull("signature") ?: "",
    )
}

internal fun parseVideoStat(obj: JsonObject?): VideoStat {
    if (obj == null) return VideoStat()
    return VideoStat(
        viewCount = obj.longOrNull("view") ?: obj.longOrNull("play") ?: 0L,
        danmakuCount = obj.longOrNull("danmaku") ?: obj.longOrNull("video_review") ?: 0L,
        likeCount = obj.long("like"),
        coinCount = obj.long("coin"),
        favoriteCount = obj.longOrNull("favorite") ?: obj.longOrNull("favorites") ?: 0L,
        shareCount = obj.long("share"),
        replyCount = obj.longOrNull("reply") ?: obj.longOrNull("comment") ?: 0L,
    )
}

internal fun parseVideoSummary(obj: JsonObject): VideoSummary {
    val duration = parseDurationSeconds(obj["duration"]).takeIf { it != 0L }
        ?: parseDurationSeconds(obj["length"])
    return VideoSummary(
        bvid = obj.string("bvid"),
        aid = obj.longOrNull("aid") ?: obj.longOrNull("id") ?: 0L,
        cid = obj.long("cid"),
        title = stripHtml(obj.string("title")),
        coverUrl = normalizeUrl(obj.stringOrNull("pic") ?: obj.stringOrNull("cover") ?: obj.stringOrNull("pic_url")),
        durationSec = duration,
        up = parseUserSummary(obj.obj("owner") ?: obj.obj("upper")),
        stat = parseVideoStat(obj.obj("stat") ?: obj),
        publishedAtSec = obj.longOrNull("pubdate") ?: obj.longOrNull("ctime") ?: obj.longOrNull("created") ?: 0L,
        description = obj.string("desc").ifEmpty { obj.string("description") },
        progressMs = 0L,
    )
}

private fun parseRcmdReason(obj: JsonObject): String? {
    val raw = obj["rcmd_reason"]
    val text = raw.asStringOrNull() ?: obj.obj("rcmd_reason")?.stringOrNull("content")
        ?: obj.stringOrNull("reason")
    return text?.takeIf { it.isNotBlank() }
}

internal fun parseFeedItem(obj: JsonObject): FeedItem {
    val goto = obj.stringOrNull("goto") ?: obj.stringOrNull("type")
    val bvid = obj.stringOrNull("bvid").orEmpty()
    val isVideo = goto == "av" || goto == "video" ||
        (goto.isNullOrBlank() && (bvid.isNotBlank() || obj.obj("owner") != null || obj.obj("stat") != null))
    return if (isVideo) {
        FeedItem.Video(video = parseVideoSummary(obj), reason = parseRcmdReason(obj))
    } else {
        val rawId = obj.stringOrNull("id") ?: obj.longOrNull("id")?.toString()
            ?: obj.stringOrNull("uri") ?: obj.stringOrNull("card_goto") ?: ""
        FeedItem.Unknown(type = goto ?: "unknown", rawId = rawId)
    }
}

internal fun parseFeedPage(data: JsonObject?, popular: Boolean): FeedPage {
    val root = data ?: JsonObject(emptyMap())
    val rawItems = if (popular) {
        root.objects("list")
    } else {
        root.objects("item").ifEmpty { root.objects("items") }
    }
    val items = rawItems.map(::parseFeedItem)
    val nextKey = (root.stringOrNull("next_key") ?: root.stringOrNull("nextKey") ?: root.stringOrNull("key"))
        ?.takeIf { it.isNotBlank() }
    val end = if (popular) {
        root.boolOrNull("no_more") ?: items.isEmpty()
    } else {
        root.boolOrNull("has_more")?.not() ?: (nextKey == null || items.isEmpty())
    }
    return FeedPage(items = items, nextKey = nextKey, end = end)
}

internal fun parseVideoDetail(data: JsonObject): VideoDetail {
    val pages = data.objects("pages").map { page ->
        VideoPage(
            cid = page.long("cid"),
            page = page.int("page", 1),
            title = page.string("part"),
            durationSec = page.long("duration"),
        )
    }
    return VideoDetail(
        bvid = data.string("bvid"),
        aid = data.long("aid"),
        cid = data.long("cid"),
        title = stripHtml(data.string("title")),
        coverUrl = normalizeUrl(data.stringOrNull("pic")),
        description = data.string("desc"),
        durationSec = data.long("duration"),
        publishedAtSec = data.long("pubdate"),
        up = parseUserSummary(data.obj("owner")),
        stat = parseVideoStat(data.obj("stat")),
        pages = pages,
        related = emptyList(),
        categoryName = data.stringOrNull("tname") ?: data.stringOrNull("tname_v2") ?: "",
    )
}

internal fun parseVideoRelated(data: JsonElement?, currentBvid: String? = null): List<VideoSummary> {
    val items = data.asArrayOrNull() ?: return emptyList()
    val current = currentBvid?.trim().orEmpty()
    val seen = HashSet<String>()
    val related = ArrayList<VideoSummary>(items.size)
    for (element in items) {
        val obj = element as? JsonObject ?: continue
        val summary = parseVideoSummary(obj)
        val bvid = summary.bvid.trim()
        if (bvid.isEmpty() || bvid == current || !seen.add(bvid)) continue
        related += if (bvid == summary.bvid) summary else summary.copy(bvid = bvid)
    }
    return related
}

internal fun parseSearchSuggest(data: JsonObject?): List<String> {
    val tags = data?.arrayOrNull("tag")
        ?: data?.obj("result")?.arrayOrNull("tag")
        ?: return emptyList()
    val seen = HashSet<String>()
    val suggestions = ArrayList<String>(tags.size)
    for (element in tags) {
        val obj = element as? JsonObject ?: continue
        val raw = obj.stringOrNull("value")?.takeIf { it.isNotBlank() }
            ?: obj.stringOrNull("term")
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || !seen.add(value)) continue
        suggestions += value
    }
    return suggestions
}

internal fun parseComment(obj: JsonObject, oidFallback: Long, pinned: Boolean = false): Comment {
    val rpid = obj.long("rpid")
    val contentObj = obj.obj("content")
    val message = contentObj?.stringOrNull("message")
    val isText = rpid != 0L && message != null
    val rawType = obj.stringOrNull("type") ?: obj.stringOrNull("card_type") ?: obj.stringOrNull("template_type")
    val replies = obj.objects("replies").map { parseReply(it, rootFallback = rpid) }
    val isPinnedByControl = obj.obj("reply_control")?.boolOrNull("is_up_top") ?: false
    val action = obj.intOrNull("action")
    val liked = when (action) {
        1 -> true
        2 -> false
        else -> obj.boolOrNull("liked") ?: false
    }
    return Comment(
        rpid = rpid,
        oid = obj.longOrNull("oid") ?: oidFallback,
        rootId = obj.long("root"),
        parentId = obj.long("parent"),
        author = parseUserSummary(obj.obj("member")),
        content = if (isText) message.orEmpty() else UNSUPPORTED_COMMENT_PLACEHOLDER,
        likeCount = obj.int("like"),
        liked = liked,
        replyCount = obj.intOrNull("rcount") ?: obj.intOrNull("reply_count") ?: 0,
        replies = replies,
        isPinned = pinned || isPinnedByControl,
        createdAtSec = obj.long("ctime"),
        kind = if (isText) CommentKind.Text else CommentKind.Unknown,
        rawType = if (isText) null else (rawType ?: "unknown"),
        disliked = action == 2,
        images = parseContentImages(contentObj),
        emotes = parseContentEmotes(contentObj),
    )
}

internal fun parseReply(obj: JsonObject, rootFallback: Long): Reply {
    val contentObj = obj.obj("content")
    val rawMessage = contentObj?.stringOrNull("message") ?: ""
    val mention = parseReplyMention(rawMessage)
    val action = obj.intOrNull("action")
    val liked = when (action) {
        1 -> true
        2 -> false
        else -> obj.boolOrNull("liked") ?: false
    }
    return Reply(
        rpid = obj.long("rpid"),
        rootId = obj.longOrNull("root")?.takeIf { it != 0L } ?: rootFallback,
        parentId = obj.long("parent"),
        author = parseUserSummary(obj.obj("member")),
        content = mention?.first ?: rawMessage,
        likeCount = obj.int("like"),
        liked = liked,
        createdAtSec = obj.long("ctime"),
        replyToName = obj.stringOrNull("reply_to_name")?.takeIf { it.isNotBlank() } ?: mention?.second,
        disliked = action == 2,
        images = parseContentImages(contentObj),
        emotes = parseContentEmotes(contentObj),
    )
}

private val REPLY_MENTION = Regex("""^\s*回复\s*@([^\s:：]+)\s*[:：]\s*""")

/** 服务端不单独给楼中楼回复对象；发送方把“回复 @某某 :”拼在正文开头，这里拆出目标昵称。 */
private fun parseReplyMention(message: String): Pair<String, String>? {
    val match = REPLY_MENTION.find(message) ?: return null
    val name = match.groupValues[1].takeIf { it.isNotBlank() } ?: return null
    return message.substring(match.range.last + 1) to name
}

private fun parseContentImages(content: JsonObject?): List<String> =
    content?.objects("pictures").orEmpty().mapNotNull { picture ->
        val url = picture.stringOrNull("img_src") ?: picture.stringOrNull("imgSrc") ?: return@mapNotNull null
        normalizeUrl(url).takeIf { it.isNotBlank() }
    }

private fun parseContentEmotes(content: JsonObject?): Map<String, String> =
    content?.obj("emote").orEmpty().mapNotNull { (name, element) ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val url = obj.stringOrNull("url") ?: obj.stringOrNull("webp_url") ?: return@mapNotNull null
        val normalized = normalizeUrl(url).takeIf { it.isNotBlank() } ?: return@mapNotNull null
        name to normalized
    }.toMap()

internal fun parseCommentPage(data: JsonObject?, oid: Long): CommentPage {
    val root = data ?: JsonObject(emptyMap())
    val pinned = buildList {
        addAll(root.objects("top_replies"))
        root.obj("top")?.obj("upper")?.let { add(it) }
    }.map { parseComment(it, oid, pinned = true) }
    val pinnedIds = pinned.map { it.rpid }.filter { it != 0L }.toSet()
    val normal = root.objects("replies").map { parseComment(it, oid) }
    val comments = pinned + normal.filterNot { it.rpid != 0L && it.rpid in pinnedIds }
    val cursor = root.obj("cursor")
    val isEnd = cursor?.boolOrNull("is_end")
    val nextOffset = cursor?.obj("pagination_reply")?.stringOrNull("next_offset")?.takeIf { it.isNotBlank() }
        ?: cursor?.stringOrNull("next")?.takeIf { it.isNotBlank() }
    val end = isEnd ?: (nextOffset == null)
    return CommentPage(
        comments = comments,
        nextCursor = if (end) null else nextOffset,
        end = end,
    )
}

internal fun parseReplyPage(data: JsonObject?, rootRpid: Long): ReplyPage {
    val root = data ?: JsonObject(emptyMap())
    val replies = root.objects("replies").map { parseReply(it, rootFallback = rootRpid) }
    val pageObj = root.obj("page")
    val num = pageObj?.intOrNull("num") ?: 0
    val size = pageObj?.intOrNull("size") ?: 0
    val count = pageObj?.intOrNull("count") ?: 0
    val end = replies.isEmpty() || (size > 0 && num > 0 && num * size >= count)
    return ReplyPage(
        replies = replies,
        nextCursor = if (end) null else (num.coerceAtLeast(1) + 1).toString(),
        end = end,
        total = count,
    )
}

internal fun parseDynamicPage(data: JsonObject?): DynamicPage {
    val root = data ?: JsonObject(emptyMap())
    val items = root.objects("items").map { parseDynamicItem(it, depth = 0) }
    val offset = root.stringOrNull("offset")?.takeIf { it.isNotBlank() }
    val hasMore = root.boolOrNull("has_more") ?: (offset != null && offset != "0")
    return DynamicPage(items = items, offset = offset, hasMore = hasMore)
}

private fun parseDynamicStats(obj: JsonObject?): DynamicStats {
    val like = obj?.obj("like")
    val forward = obj?.obj("forward")
    val comment = obj?.obj("comment")
    return DynamicStats(
        likeCount = like?.int("count") ?: 0,
        liked = like?.boolOrNull("status") ?: false,
        forwardCount = forward?.int("count") ?: 0,
        forwarded = forward?.boolOrNull("status") ?: false,
        commentCount = comment?.int("count") ?: 0,
    )
}

private fun parseDynamicItem(obj: JsonObject, depth: Int): DynamicItem {
    val id = obj.stringOrNull("id_str") ?: obj.longOrNull("id")?.toString() ?: ""
    val type = obj.string("type")
    val modules = obj.obj("modules")
    val authorObj = modules?.obj("module_author")
    val author = parseUserSummary(authorObj)
    val publishedAtSec = authorObj?.longOrNull("pub_ts") ?: obj.long("pub_ts")
    val stats = parseDynamicStats(modules?.obj("module_stat"))
    val dynamic = modules?.obj("module_dynamic")
    val desc = dynamic?.obj("desc")?.stringOrNull("text") ?: dynamic?.stringOrNull("desc") ?: ""
    val major = dynamic?.obj("major")
    val majorType = major?.stringOrNull("type")
    val rawType = type.ifBlank { majorType ?: "unknown" }
    val basic = obj.obj("basic")
    val basicOid = basic?.stringOrNull("comment_id_str")?.toLongOrNull()
        ?: basic?.longOrNull("comment_id")
        ?: 0L
    val basicType = basic?.intOrNull("comment_type")
        ?: basic?.longOrNull("comment_type")?.toInt()
        ?: basic?.stringOrNull("comment_type")?.toIntOrNull()
    val basicTarget = if (basicOid > 0L) CommentTarget(basicOid, basicType ?: 17) else null
    val fallbackTarget = basicTarget ?: id.toLongOrNull()?.takeIf { it > 0L }?.let { CommentTarget(it, 17) }

    fun unknown(): DynamicItem = DynamicItem.Unknown(
        id = id,
        author = author,
        publishedAtSec = publishedAtSec,
        stats = stats,
        rawType = rawType,
        commentTarget = fallbackTarget,
    )

    if (depth > 3) return unknown()
    return when {
        type == "DYNAMIC_TYPE_AV" || majorType == "MAJOR_TYPE_ARCHIVE" -> {
            val archive = major?.obj("archive") ?: return unknown()
            val video = parseDynamicVideo(archive, author)
            DynamicItem.Video(
                id = id,
                author = author,
                publishedAtSec = publishedAtSec,
                stats = stats,
                content = desc,
                video = video,
                commentTarget = basicTarget
                    ?: video.aid.takeIf { it > 0L }?.let { CommentTarget(it, 1) },
            )
        }
        type == "DYNAMIC_TYPE_DRAW" || majorType == "MAJOR_TYPE_OPUS" -> {
            val draw = major?.obj("draw")
            val opus = major?.obj("opus")
            val drawImages = draw?.objects("items").orEmpty().mapNotNull { item ->
                normalizeUrl(item.stringOrNull("src")).takeIf { it.isNotEmpty() }
            }
            val opusImages = opus?.objects("pics").orEmpty().mapNotNull { pic ->
                normalizeUrl(pic.stringOrNull("url")).takeIf { it.isNotEmpty() }
            }
            DynamicItem.ImageText(
                id = id,
                author = author,
                publishedAtSec = publishedAtSec,
                stats = stats,
                content = opus?.obj("summary")?.stringOrNull("text") ?: desc,
                images = if (drawImages.isNotEmpty()) drawImages else opusImages,
                title = opus?.stringOrNull("title") ?: draw?.stringOrNull("title"),
                commentTarget = fallbackTarget,
            )
        }
        type == "DYNAMIC_TYPE_WORD" -> DynamicItem.Text(
            id = id,
            author = author,
            publishedAtSec = publishedAtSec,
            stats = stats,
            content = desc,
            commentTarget = fallbackTarget,
        )
        type == "DYNAMIC_TYPE_FORWARD" -> {
            val original = (obj["orig"] as? JsonObject)?.let { parseDynamicItem(it, depth + 1) }
            DynamicItem.Forward(
                id = id,
                author = author,
                publishedAtSec = publishedAtSec,
                stats = stats,
                content = desc,
                original = original,
                originalUnavailable = original == null,
                commentTarget = fallbackTarget,
            )
        }
        type == "DYNAMIC_TYPE_ARTICLE" -> {
            val article = major?.obj("article")
            DynamicItem.Article(
                id = id,
                author = author,
                publishedAtSec = publishedAtSec,
                stats = stats,
                title = article?.stringOrNull("title") ?: "",
                summary = article?.stringOrNull("desc") ?: desc,
                coverUrl = article?.strings("covers")?.firstOrNull()?.let(::normalizeUrl)?.takeIf { it.isNotEmpty() },
                url = article?.stringOrNull("jump_url"),
                commentTarget = fallbackTarget,
            )
        }
        else -> unknown()
    }
}

private fun parseDynamicVideo(archive: JsonObject, author: UserSummary): VideoSummary {
    val duration = parseDurationSeconds(archive["duration"]).takeIf { it != 0L }
        ?: parseDurationSeconds(archive["duration_text"])
    return VideoSummary(
        bvid = archive.string("bvid"),
        aid = archive.longOrNull("aid") ?: archive.longOrNull("id") ?: 0L,
        cid = archive.long("cid"),
        title = stripHtml(archive.string("title")),
        coverUrl = normalizeUrl(archive.stringOrNull("cover") ?: archive.stringOrNull("pic")),
        durationSec = duration,
        up = author,
        stat = parseVideoStat(archive.obj("stat")),
        publishedAtSec = archive.longOrNull("pubdate") ?: 0L,
        description = archive.string("desc").ifEmpty { archive.string("description") },
    )
}

internal fun parseSearch(
    data: JsonObject?,
    keyword: String,
    type: SearchType,
    page: Int,
): SearchResult {
    val root = data ?: JsonObject(emptyMap())
    val items: List<SearchItem> = when (type) {
        SearchType.All -> root.objects("result").flatMap { group ->
            val groupType = group.string("result_type")
            val groupItems = group.objects("data")
            when (groupType) {
                "video" -> groupItems.map(::parseSearchVideo)
                "bili_user" -> groupItems.map(::parseSearchUser)
                else -> groupItems.map { item ->
                    SearchItem.Unknown(
                        rawType = groupType,
                        title = stripHtml(item.stringOrNull("title") ?: item.stringOrNull("uname") ?: ""),
                    )
                }.ifEmpty { listOf(SearchItem.Unknown(rawType = groupType)) }
            }
        }
        SearchType.Video -> root.objects("result").map(::parseSearchVideo)
        SearchType.User -> root.objects("result").map(::parseSearchUser)
    }
    val totalPages = root.intOrNull("numPages") ?: root.intOrNull("num_pages") ?: 0
    val total = root.intOrNull("numResults") ?: root.intOrNull("num_results") ?: 0
    val end = if (totalPages > 0) page >= totalPages else items.isEmpty()
    return SearchResult(
        keyword = keyword,
        type = type,
        page = page,
        totalPages = totalPages,
        total = total,
        items = items,
        end = end,
    )
}

private fun parseSearchVideo(item: JsonObject): SearchItem {
    val rawTitle = item.stringOrNull("title") ?: ""
    val cleanTitle = stripHtml(rawTitle)
    val bvid = item.stringOrNull("bvid") ?: ""
    val aid = item.longOrNull("aid") ?: item.longOrNull("id") ?: 0L
    if (bvid.isBlank() && aid == 0L) {
        return SearchItem.Unknown(rawType = "video", title = cleanTitle)
    }
    val video = VideoSummary(
        bvid = bvid,
        aid = aid,
        title = cleanTitle,
        coverUrl = normalizeUrl(item.stringOrNull("pic")),
        durationSec = parseDurationSeconds(item["duration"]),
        up = UserSummary(
            mid = item.long("mid"),
            name = item.string("author"),
            avatarUrl = normalizeUrl(item.stringOrNull("upic")),
        ),
        stat = parseVideoStat(item),
        publishedAtSec = item.long("pubdate"),
        description = item.string("description"),
    )
    return SearchItem.Video(video = video, highlightTitle = rawTitle.takeIf { it != cleanTitle })
}

private fun parseSearchUser(item: JsonObject): SearchItem {
    val mid = item.longOrNull("mid") ?: 0L
    if (mid == 0L) {
        return SearchItem.Unknown(rawType = "bili_user", title = stripHtml(item.string("uname")))
    }
    val user = UserSummary(
        mid = mid,
        name = stripHtml(item.string("uname")),
        avatarUrl = normalizeUrl(item.stringOrNull("upic")),
        level = item.int("level"),
        sign = item.string("usign"),
    )
    return SearchItem.User(user = user, fanCount = item.int("fans"), videoCount = item.int("videos"))
}

internal fun parseUserSpaceInfo(data: JsonObject, midFallback: Long): UserSummary {
    val vip = data.obj("vip")
    val vipLabel = vip?.obj("label")?.stringOrNull("text")
    return UserSummary(
        mid = data.longOrNull("mid") ?: midFallback,
        name = data.string("name"),
        avatarUrl = normalizeUrl(data.stringOrNull("face")),
        level = data.int("level"),
        isVip = (vip?.intOrNull("status") ?: 0) != 0 || !vipLabel.isNullOrBlank(),
        vipLabel = vipLabel?.takeIf { it.isNotBlank() },
        sign = data.string("sign"),
    )
}

internal fun parseUserSpaceVideos(data: JsonObject?, user: UserSummary): List<VideoSummary> {
    val root = data ?: JsonObject(emptyMap())
    return root.obj("list")?.objects("vlist").orEmpty().map { item ->
        val video = parseVideoSummary(item)
        video.copy(
            up = if (video.up.mid != 0L) video.up else user,
            stat = if (video.stat.viewCount != 0L || video.stat.danmakuCount != 0L) video.stat else parseVideoStat(item),
        )
    }
}

internal fun parseFavoriteFolders(data: JsonObject?): List<FavoriteFolder> {
    val root = data ?: JsonObject(emptyMap())
    return root.objects("list").map { item ->
        FavoriteFolder(
            mediaId = item.stringOrNull("media_id")
                ?: item.longOrNull("id")?.toString()
                ?: item.longOrNull("fid")?.toString()
                ?: "",
            title = item.string("title"),
            count = item.intOrNull("media_count") ?: item.intOrNull("cnt") ?: item.int("count"),
            updatedAtSec = item.longOrNull("mtime") ?: item.longOrNull("ctime") ?: 0L,
        )
    }
}

internal fun parseFavoriteItems(data: JsonObject?): FavoriteItemsPage {
    val root = data ?: JsonObject(emptyMap())
    val items = root.objects("medias").map { item ->
        FavoriteItem(
            mediaId = item.longOrNull("id")?.toString() ?: item.string("bvid"),
            bvid = item.string("bvid"),
            title = item.string("title"),
            coverUrl = normalizeUrl(item.stringOrNull("cover")),
            upName = item.obj("upper")?.stringOrNull("name") ?: item.string("author"),
            addedAtSec = item.long("ctime"),
        )
    }
    return FavoriteItemsPage(items = items, hasMore = root.bool("has_more"))
}

internal fun parseHistory(data: JsonObject?): HistoryPage {
    val root = data ?: JsonObject(emptyMap())
    val list = root.objects("list")
    val items = list.mapNotNull { item ->
        val history = item.obj("history")
        val bvid = history?.stringOrNull("bvid") ?: item.stringOrNull("bvid")
        val cid = history?.longOrNull("cid") ?: item.longOrNull("cid") ?: 0L
        if (bvid.isNullOrBlank() && cid == 0L) return@mapNotNull null
        val progressSec = item.longOrNull("progress") ?: 0L
        val durationSec = item.longOrNull("duration") ?: 0L
        val cover = item.stringOrNull("cover")
            ?: item.strings("covers").firstOrNull()
            ?: item.stringOrNull("pic")
        HistoryItem(
            bvid = bvid.orEmpty(),
            cid = cid,
            title = item.string("title"),
            coverUrl = normalizeUrl(cover),
            upName = item.stringOrNull("author_name") ?: "",
            progressMs = progressSec.coerceAtLeast(0L) * 1000L,
            durationMs = durationSec.coerceAtLeast(0L) * 1000L,
            updatedAtSec = item.longOrNull("view_at") ?: 0L,
        )
    }
    val cursor = root.obj("cursor")
    val max = cursor?.longOrNull("max") ?: 0L
    val viewAt = cursor?.longOrNull("view_at") ?: 0L
    val end = items.isEmpty() || max == 0L
    return HistoryPage(
        items = items,
        nextCursor = if (end) null else "$max:$viewAt",
        end = end,
    )
}

internal fun parsePlayUrlData(data: JsonObject): PlayUrl {
    val dashObj = data.obj("dash")
    val dash = dashObj?.let { dashRaw ->
        DashInfo(
            durationMs = dashRaw.long("duration") * 1000L,
            video = dashRaw.objects("video").map(::parseDashTrack),
            audio = dashRaw.objects("audio").map(::parseDashTrack),
        )
    }
    val durl = data.objects("durl").map { item ->
        DurlInfo(
            url = item.string("url"),
            backupUrls = item.strings("backup_url").ifEmpty { item.strings("backupUrl") },
            lengthMs = item.long("length"),
            order = item.int("order"),
        )
    }
    val supportFormats = data.objects("support_formats").map { item ->
        SupportFormat(
            quality = item.int("quality"),
            format = item.string("format"),
            newDescription = item.string("new_description"),
            displayDesc = item.string("display_desc"),
            needLogin = item.bool("need_login"),
            needVip = item.bool("need_vip"),
            canWatchQnReason = item.intOrNull("can_watch_qn_reason"),
        )
    }
    return PlayUrl(
        quality = data.int("quality"),
        acceptQuality = data.ints("accept_quality"),
        acceptDescription = data.strings("accept_description"),
        acceptFormat = data.string("accept_format"),
        timelengthMs = data.long("timelength"),
        supportFormats = supportFormats,
        dash = dash,
        durl = durl,
        isPreview = data.boolOrNull("is_preview"),
    )
}

private fun parseDashTrack(track: JsonObject): DashMediaTrack {
    val backup = track.arrayOrNull("backupUrl") ?: track.arrayOrNull("backup_url")
    return DashMediaTrack(
        id = track.int("id"),
        baseUrl = track.stringOrNull("baseUrl") ?: track.stringOrNull("base_url") ?: track.stringOrNull("url") ?: "",
        backupUrls = backup?.mapNotNull { it.asStringOrNull() } ?: emptyList(),
        bandwidth = track.long("bandwidth"),
        mimeType = track.stringOrNull("mimeType") ?: track.stringOrNull("mime_type") ?: "",
        codecs = track.string("codecs"),
        width = track.int("width"),
        height = track.int("height"),
        frameRate = track.stringOrNull("frameRate") ?: track.stringOrNull("frame_rate") ?: "",
        codecid = track.int("codecid"),
        segmentBase = parseSegmentBase(track),
    )
}

private fun parseSegmentBase(track: JsonObject): SegmentBaseInfo {
    val segment = track.obj("segment_base") ?: track.obj("SegmentBase") ?: return SegmentBaseInfo()
    val initialization = segment.stringOrNull("initialization")
        ?: segment.obj("Initialization")?.stringOrNull("range")
    val indexRange = segment.stringOrNull("index_range")
        ?: segment.stringOrNull("indexRange")
        ?: segment.obj("IndexRange")?.stringOrNull("range")
    return SegmentBaseInfo(initializationRange = initialization, indexRange = indexRange)
}

internal fun parsePlayerV2Data(data: JsonObject): PlayerV2Info {
    val subtitles = data.obj("subtitle")?.objects("subtitles").orEmpty().map { item ->
        SubtitleTrack(
            lan = item.string("lan"),
            lanDoc = item.string("lan_doc"),
            subtitleUrl = normalizeUrl(item.stringOrNull("subtitle_url")),
            id = item.long("id"),
        )
    }
    val viewPoints = data.objects("view_points").map { item ->
        val rawImg = item.stringOrNull("imgUrl") ?: item.stringOrNull("img_url")
        val rawLogo = item.stringOrNull("logoUrl") ?: item.stringOrNull("logo_url")
        ViewPoint(
            type = item.int("type"),
            fromSec = item.long("from"),
            toSec = item.long("to"),
            content = item.string("content"),
            imgUrl = rawImg?.let(::normalizeUrl),
            logoUrl = rawLogo?.let(::normalizeUrl),
        )
    }
    return PlayerV2Info(subtitles = subtitles, viewPoints = viewPoints)
}

internal fun parseNavState(obj: JsonObject, keys: WbiKeys?): NavState {
    val vipLabel = obj.stringOrNull("vip_label")
        ?: obj.obj("vip_label")?.stringOrNull("text")
        ?: obj.obj("vip")?.obj("label")?.stringOrNull("text")
    val vipStatus = obj.intOrNull("vipStatus") ?: obj.obj("vip")?.intOrNull("vipStatus") ?: obj.obj("vip")?.intOrNull("status")
    val level = obj.obj("level_info")?.intOrNull("current_level") ?: obj.intOrNull("level") ?: 0
    return NavState(
        isLogin = obj.bool("isLogin"),
        mid = obj.long("mid"),
        uname = obj.string("uname"),
        face = normalizeUrl(obj.stringOrNull("face")),
        level = level,
        isVip = (vipStatus ?: 0) != 0 || !vipLabel.isNullOrBlank(),
        vipLabel = vipLabel?.takeIf { it.isNotBlank() },
        wbiKeys = keys,
    )
}

internal fun parseWbiKeys(data: JsonObject, nowMs: Long): WbiKeys? {
    val wbiImg = data.obj("wbi_img") ?: return null
    val imgKey = wbiImg.stringOrNull("img_url")?.let(::extractWbiKey) ?: return null
    val subKey = wbiImg.stringOrNull("sub_url")?.let(::extractWbiKey) ?: return null
    return WbiKeys(imgKey = imgKey, subKey = subKey, fetchedAtEpochMs = nowMs)
}

internal fun parseQrPoll(data: JsonObject?): QrPoll {
    val root = data
    val code = root?.intOrNull("code")
    val status = when (code) {
        0 -> QrPollStatus.Success
        86_101 -> QrPollStatus.NotScanned
        86_090 -> QrPollStatus.Scanned
        86_038 -> QrPollStatus.Expired
        else -> QrPollStatus.Unknown
    }
    return QrPoll(
        status = status,
        code = code ?: 0,
        message = root?.string("message") ?: "",
        url = root?.stringOrNull("url")?.takeIf { it.isNotBlank() },
        refreshToken = root?.stringOrNull("refresh_token")?.takeIf { it.isNotBlank() },
        timestamp = root?.longOrNull("timestamp"),
    )
}

internal fun parseLoginResult(data: JsonObject?): LoginResult {
    val root = data ?: JsonObject(emptyMap())
    val tokenInfo = root.obj("token_info")
    return LoginResult(
        status = root.int("status"),
        message = root.stringOrNull("message"),
        url = root.stringOrNull("url")?.takeIf { it.isNotBlank() },
        refreshToken = root.stringOrNull("refresh_token")?.takeIf { it.isNotBlank() }
            ?: tokenInfo?.stringOrNull("refresh_token")?.takeIf { it.isNotBlank() },
        timestamp = root.longOrNull("timestamp"),
        accessToken = tokenInfo?.stringOrNull("access_token")?.takeIf { it.isNotBlank() }
            ?: root.stringOrNull("access_token")?.takeIf { it.isNotBlank() },
    )
}

internal fun parseCaptchaInfo(data: JsonObject?): CaptchaInfo {
    val root = data ?: JsonObject(emptyMap())
    val geetest = root.obj("geetest")
    return CaptchaInfo(
        type = root.string("type"),
        token = root.string("token"),
        geetest = GeetestCaptcha(
            gt = geetest?.stringOrNull("gt") ?: root.string("gt"),
            challenge = geetest?.stringOrNull("challenge") ?: root.string("challenge"),
        ),
    )
}

internal fun parseSmsCountries(data: JsonObject?): SmsCountries {
    val root = data ?: JsonObject(emptyMap())
    fun parseCountry(item: JsonObject): SmsCountry = SmsCountry(
        id = item.int("id"),
        cname = item.string("cname"),
        countryId = item.stringOrNull("country_id")?.takeIf { it.isNotBlank() } ?: item.int("country_id").toString(),
    )
    return SmsCountries(
        common = root.objects("common").map(::parseCountry),
        others = root.objects("others").map(::parseCountry),
    )
}

internal fun parseGeetestClientConfig(jsonp: String, gt: String, challenge: String): GeetestClientConfig {
    val trimmed = jsonp.trim().removePrefix("\uFEFF")
    val body = trimmed.trimEnd(';').trim()
    val inner = when {
        body.startsWith("(") && body.endsWith(")") -> body.substring(1, body.length - 1).trim()
        // gettype.php 失败时返回裸 JSON（如 {"status":"error"}），仍按同一规则校验状态。
        body.startsWith("{") && body.endsWith("}") -> body
        else -> throw IllegalArgumentException("极验配置不是 JSONP 包装")
    }
    val root = try {
        BiliJson.parseToJsonElement(inner) as? JsonObject
    } catch (_: Throwable) {
        null
    } ?: throw IllegalArgumentException("极验配置不是 JSON 对象")
    require(root.stringOrNull("status") == "success") { "极验配置状态无效" }
    val data = root.obj("data") ?: throw IllegalArgumentException("极验配置缺少 data")
    require(data.stringOrNull("fullpage")?.isNotBlank() == true) { "极验配置缺少 fullpage" }
    val merged = LinkedHashMap<String, JsonElement>(data)
    merged["gt"] = JsonPrimitive(gt)
    merged["challenge"] = JsonPrimitive(challenge)
    merged["offline"] = JsonPrimitive(false)
    merged["new_captcha"] = JsonPrimitive(true)
    merged["product"] = JsonPrimitive("bind")
    merged["width"] = JsonPrimitive("100%")
    merged["https"] = JsonPrimitive(true)
    merged["protocol"] = JsonPrimitive("https://")
    return GeetestClientConfig(configJson = JsonObject(merged).toString())
}

internal fun parsePasswordKey(data: JsonObject?): PasswordKey {
    val root = data ?: JsonObject(emptyMap())
    return PasswordKey(hash = root.string("hash"), key = root.string("key"))
}

internal fun parseRiskCaptcha(data: JsonObject?): RiskCaptcha {
    val root = data ?: JsonObject(emptyMap())
    return RiskCaptcha(
        recaptchaType = root.string("recaptcha_type"),
        recaptchaToken = root.string("recaptcha_token"),
        gt = root.string("gee_gt"),
        challenge = root.string("gee_challenge"),
    )
}

internal fun parseRiskTelVerify(data: JsonObject?): RiskTelVerify {
    val root = data ?: JsonObject(emptyMap())
    return RiskTelVerify(code = root.stringOrNull("code") ?: root.longOrNull("code")?.toString() ?: "")
}

internal fun parseCookieRefreshInfo(data: JsonObject?): CookieRefreshInfo {
    val root = data ?: JsonObject(emptyMap())
    return CookieRefreshInfo(
        refresh = root.bool("refresh"),
        timestamp = root.longOrNull("timestamp"),
        refreshCsrf = root.stringOrNull("refresh_csrf")?.takeIf { it.isNotBlank() },
        refreshToken = root.stringOrNull("refresh_token")?.takeIf { it.isNotBlank() },
    )
}
