package app.bilume.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bilume.core.common.formatCount
import app.bilume.core.common.formatDuration
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeFixedColors
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.bilumeSharedBounds
import app.bilume.core.model.VideoSummary

/**
 * 视频卡片展示数据。
 *
 * 不直接暴露 core:model 的非 @Immutable 模型，避免列表项被 Compose 判为不稳定。
 * 功能模块用 [toVideoCardData] 从 [VideoSummary] 映射。
 */
@Immutable
data class VideoCardData(
    val id: String,
    val title: String,
    val coverUrl: String,
    val upName: String = "",
    val playCount: Long = 0L,
    val durationSec: Long = 0L,
)

/** 把 [VideoSummary] 映射为稳定的 [VideoCardData]；id 优先 bvid，缺失时退回 aid。 */
fun VideoSummary.toVideoCardData(): VideoCardData = VideoCardData(
    id = bvid.ifBlank { if (aid != 0L) aid.toString() else "" },
    title = title,
    coverUrl = coverUrl,
    upName = up.name,
    playCount = stat.viewCount,
    durationSec = durationSec,
)

/** 视频卡片形态：网格卡或 Compact 行式卡。 */
enum class VideoCardLayout {
    /** 网格：16:10 封面置顶 + 2 行标题 + UP/播放量。 */
    Grid,

    /** Compact 单列行式：左侧 136dp 宽 16:10 封面，右侧 2 行标题 + UP/播放量。 */
    List,
}

/**
 * 视频卡片：16:10 封面、时长胶囊、2 行标题、UP 名与播放量。
 *
 * 封面用 Coil 异步加载，追加 CDN 尺寸后缀；失败时回退原图一次，仍失败显示 tonal 占位图标。
 * 网格形态在 Compact 以外使用，Compact 单列使用 [VideoCardLayout.List]。
 *
 * @param data 稳定的展示数据。
 * @param onClick 点击回调，参数为 [VideoCardData.id]（通常是 bvid）；便于列表共享同一稳定 lambda。
 * @param layout 卡片形态。
 * @param sharedBoundsKey 非空时封面参与跨页共享边界转场，值由 [videoCardBoundsKey] 生成。
 */
@Composable
fun VideoCard(
    data: VideoCardData,
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    layout: VideoCardLayout = VideoCardLayout.Grid,
    sharedBoundsKey: Any? = null,
) {
    // 空 id 无法唯一标识卡片，参与共享边界会把不同卡片绑定到同一转场目标。
    val boundsKey = sharedBoundsKey?.takeIf { data.id.isNotBlank() }
    when (layout) {
        VideoCardLayout.Grid -> VideoCardGrid(
            data = data,
            onClick = onClick,
            modifier = modifier,
            sharedBoundsKey = boundsKey,
        )
        VideoCardLayout.List -> VideoCardList(
            data = data,
            onClick = onClick,
            modifier = modifier,
            sharedBoundsKey = boundsKey,
        )
    }
}

/** 卡片封面与视频舞台共用的共享边界键；空 id 返回 null，禁用共享动画。 */
fun videoCardBoundsKey(videoId: String): String? {
    val trimmed = videoId.trim()
    return if (trimmed.isEmpty()) null else "video-cover:$trimmed"
}

@Composable
private fun VideoCardGrid(
    data: VideoCardData,
    onClick: (String) -> Unit,
    modifier: Modifier,
    sharedBoundsKey: Any?,
) {
    val coverBoundsModifier = if (sharedBoundsKey != null) {
        Modifier.bilumeSharedBounds(sharedBoundsKey)
    } else {
        Modifier
    }
    val handleClick: () -> Unit = remember(data.id, onClick) { { onClick(data.id) } }
    BilumeCard(
        onClick = handleClick,
        modifier = modifier,
        color = Color.Transparent,
        shape = MaterialTheme.shapes.large,
        contentPadding = VideoCardContentPadding,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(VideoCardDimens.CoverAspectRatio),
        ) {
            VideoCover(
                url = data.coverUrl,
                modifier = Modifier.matchParentSize().then(coverBoundsModifier),
                shape = MaterialTheme.shapes.medium,
                targetWidth = VideoCardDimens.GridCoverTargetWidth,
            )
            DurationBadge(
                seconds = data.durationSec,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(VideoCardDimens.BadgeInset),
            )
        }
        Column(modifier = Modifier.padding(top = BilumeSpacing.CompactGap)) {
            Text(
                text = data.title,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(BilumeSpacing.FineGap))
            VideoCardMeta(data = data)
        }
    }
}

@Composable
private fun VideoCardList(
    data: VideoCardData,
    onClick: (String) -> Unit,
    modifier: Modifier,
    sharedBoundsKey: Any?,
) {
    val coverBoundsModifier = if (sharedBoundsKey != null) {
        Modifier.bilumeSharedBounds(sharedBoundsKey)
    } else {
        Modifier
    }
    val handleClick: () -> Unit = remember(data.id, onClick) { { onClick(data.id) } }
    BilumeCard(
        onClick = handleClick,
        modifier = modifier.fillMaxWidth(),
        color = Color.Transparent,
        shape = MaterialTheme.shapes.large,
        contentPadding = VideoCardContentPadding,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(VideoCardDimens.ListThumbnailWidth)
                    .aspectRatio(VideoCardDimens.CoverAspectRatio),
            ) {
                VideoCover(
                    url = data.coverUrl,
                    modifier = Modifier.matchParentSize().then(coverBoundsModifier),
                    shape = MaterialTheme.shapes.medium,
                    targetWidth = VideoCardDimens.ListThumbnailWidth,
                )
                DurationBadge(
                    seconds = data.durationSec,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(VideoCardDimens.BadgeInset),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = data.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(BilumeSpacing.FineGap))
                VideoCardMeta(data = data)
            }
        }
    }
}

@Composable
private fun VideoCardMeta(data: VideoCardData, modifier: Modifier = Modifier) {
    val upName = data.upName.trim()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
    ) {
        if (upName.isNotEmpty()) {
            Text(
                text = upName,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "${formatCount(data.playCount)}播放",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * 媒体时长角标：半透明黑底白字，显示 `mm:ss` 或 `h:mm:ss`。
 *
 * 固定在封面右下角使用；[seconds] 小于等于 0 时不渲染。
 *
 * @param seconds 媒体时长（秒）。
 * @param modifier 应用到角标容器。
 */
@Composable
fun DurationBadge(seconds: Long, modifier: Modifier = Modifier) {
    if (seconds <= 0L) return
    SemanticBadge(
        text = formatDuration(seconds),
        modifier = modifier,
        containerColor = DurationBadgeScrim,
        contentColor = Color.White,
    )
}

/** 媒体时长角标使用固定半透明黑底白字，不随主题或动态色变化。 */
private val DurationBadgeScrim = BilumeFixedColors.DurationBadgeScrim

/**
 * 封面：tonal 占位 + Coil 加载，失败回退原图一次后显示警告占位。
 *
 * 封面是装饰性的，标题文本已提供名称，因此 contentDescription 固定为 null。
 * [url] 为空或非法时只显示 tonal 占位，不发起图片请求。
 *
 * @param url 原始封面地址；调用方负责给出 [modifier] 的尺寸或约束。
 * @param modifier 应用到封面容器。
 * @param shape 封面裁剪形状，默认 `MaterialTheme.shapes.medium`。
 * @param targetWidth 用于选择 CDN 降采样档位的目标宽度，按 16:10 换算；实际解码尺寸由 Coil
 * 按布局约束自适应，不依赖测量阶段的宽度回读。
 */
@Composable
fun VideoCover(
    url: String,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    targetWidth: Dp = VideoCardDimens.DefaultCoverTargetWidth,
) {
    var loadFailed by remember(url) { mutableStateOf(false) }
    val density = LocalDensity.current
    val targetWidthPx = with(density) { targetWidth.roundToPx() }.coerceAtLeast(1)
    val sizedUrl = remember(url, targetWidthPx) { BiliImageUrl.cover(url, targetWidthPx) }
    val bucketWidth = remember(targetWidthPx) { BiliImageUrl.coverBucket(targetWidthPx) }
    val bucketHeight = remember(bucketWidth) { BiliImageUrl.coverHeight(bucketWidth) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        BilumeIcon(
            icon = if (loadFailed) BilumeIcons.Warning else BilumeIcons.OndemandVideo,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BiliImage(
            url = url,
            sizedUrl = sizedUrl,
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            widthPx = bucketWidth,
            heightPx = bucketHeight,
            onLoadFailed = { loadFailed = it },
        )
    }
}

private val VideoCardContentPadding = PaddingValues(0.dp)

/** 卡片封面的目标宽度（dp），用于 CDN 尺寸桶与预取计划。 */
fun videoCardCoverWidth(layout: VideoCardLayout): Dp = when (layout) {
    VideoCardLayout.Grid -> VideoCardDimens.GridCoverTargetWidth
    VideoCardLayout.List -> VideoCardDimens.ListThumbnailWidth
}

/** 视频卡片尺寸常量，骨架与卡片共用，避免两处漂移。 */
internal object VideoCardDimens {
    const val CoverAspectRatio: Float = 16f / 10f
    val ListThumbnailWidth: Dp = 136.dp
    val BadgeInset: Dp = 6.dp
    val GridCoverTargetWidth: Dp = 240.dp
    val DefaultCoverTargetWidth: Dp = 128.dp
}
