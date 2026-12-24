package app.bilume.feature.bangumi

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.toAppError
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubject
import app.bilume.core.ui.toUiMessage
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import kotlinx.coroutines.CancellationException
import java.util.Locale

/** 把仓库错误转成一句中文用户文案，不泄漏异常类名或原始堆栈。 */
internal fun AppError.toAnimeMessage(): String {
    val message = toUiMessage()
    return if (message.description.isBlank() || message.description == message.title) {
        message.title
    } else {
        "${message.title}，${message.description}"
    }
}

/** 调用仓库并把意外抛出的异常收敛为 [AppResult.Failure]。 */
internal suspend fun <T> safeAnimeCall(block: suspend () -> AppResult<T>): AppResult<T> = try {
    block()
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (throwable: Throwable) {
    AppResult.Failure(throwable.toAppError())
}

/** 番剧展示标题：中文名优先，其次原名。 */
internal fun AnimeSubject.displayTitle(): String =
    nameCn.trim().ifBlank { name.trim() }.ifBlank { "未命名番剧" }

/** 番剧原名，用于在中文名下方提示。 */
internal fun AnimeSubject.originalName(): String = name.trim()

/** 评分格式化为一位小数，例如 8.7。 */
internal fun formatAnimeRating(rating: Double?): String? =
    rating?.let { String.format(Locale.US, "%.1f", it) }

/** 1..7 对应的中文星期标签。 */
internal fun animeWeekdayLabel(weekday: Int): String = when (weekday) {
    1 -> "周一"
    2 -> "周二"
    3 -> "周三"
    4 -> "周四"
    5 -> "周五"
    6 -> "周六"
    7 -> "周日"
    else -> ""
}

/** 去掉整数值多余的小数部分，例如 12.0 -> "12"、1.5 -> "1.5"。 */
internal fun formatAnimeSort(sort: Double): String = when {
    sort % 1.0 == 0.0 -> sort.toLong().toString()
    else -> sort.toString()
}

/** 生成剧集标签：整数或小数的正数 sort 用“第 N 话”，否则回退到剧集标题。 */
internal fun animeEpisodeLabel(episode: AnimeEpisode): String {
    val sort = episode.sort
    if (sort > 0.0) return "第${formatAnimeSort(sort)}话"
    return episode.titleCn.trim()
        .ifBlank { episode.title.trim() }
        .ifBlank { "第${formatAnimeSort(sort)}话" }
}

/** 剧集列表左侧编号方块：整数 sort 显示数字，非正数显示 SP。 */
internal fun animeEpisodeBadge(episode: AnimeEpisode): String {
    val sort = episode.sort
    return when {
        sort > 0.0 -> formatAnimeSort(sort)
        else -> "SP"
    }
}

private val LEADING_EPISODE_NUMBER = Regex("^第\\s*\\d+(?:\\.\\d+)?\\s*话\\s*[·:：\\-]?\\s*")

/** 剧集行标题：中文标题优先；若标题自带“第 N 话”前缀，去掉前缀避免与编号方块重复。 */
internal fun animeEpisodeDisplayTitle(episode: AnimeEpisode): String {
    val raw = episode.titleCn.trim().ifBlank { episode.title.trim() }
    if (raw.isEmpty()) return "第${animeEpisodeBadge(episode)}话"
    val stripped = raw.replaceFirst(LEADING_EPISODE_NUMBER, "").trim()
    return stripped.ifBlank { raw }
}

/**
 * 番剧封面：Coil 加载，surfaceContainerLow 占位，失败或空地址时显示占位图标。
 */
@Composable
internal fun AnimeCover(
    url: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
) {
    var failed by remember(url) { mutableStateOf(url.isBlank()) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentAlignment = Alignment.Center,
    ) {
        if (!failed) {
            AsyncImage(
                model = url,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Error) failed = true
                },
            )
        } else {
            BilumeIcon(
                icon = BilumeIcons.OndemandVideo,
                contentDescription = contentDescription,
                size = 24.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
