package app.bilume.feature.profile

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bilume.core.common.formatDuration
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.UiMessage
import java.util.Locale

/** Bilby 货架标题中标题与元信息之间的间隔：两个空格。 */
internal const val MetaSeparator: String = "  "

// ---- 版式 ----

/** `>= Expanded`（840dp）时身份区与四段胶囊横向并列；其余宽度上下排列。 */
internal fun profileIsWideLayout(widthClass: BilumeWidthClass): Boolean =
    widthClass >= BilumeWidthClass.Expanded

/** 轮播视频卡宽度：窄屏 196dp，宽屏 216dp。 */
internal fun profileShelfWidth(wide: Boolean): Dp = if (wide) 216.dp else 196.dp

/** 轮播视频卡高度：窄屏 122dp，宽屏 135dp。 */
internal fun profileShelfHeight(wide: Boolean): Dp = if (wide) 135.dp else 122.dp

internal val ProfileCardHorizontalPadding: Dp = 16.dp
internal val ProfileCardSpacing: Dp = 8.dp
internal val ProfileProgressBarHeight: Dp = 3.dp
internal const val ProfileDisabledAlpha: Float = 0.38f
internal const val ProfileCarouselSkeletonCount: Int = 3
internal const val ProfileCarouselSkeletonLastRatio: Float = 0.35f

// ---- 快捷胶囊 ----

internal val AccountSegmentOuterCorner: Dp = 16.dp
internal val AccountSegmentInnerCorner: Dp = 4.dp
internal val AccountSegmentGap: Dp = 2.dp
internal val AccountSegmentIconSize: Dp = 18.dp
internal val AccountSegmentCoinSize: Dp = 16.dp
internal val AccountSegmentMinHeight: Dp = 48.dp

/** 可用宽度低于此值时四段胶囊改为上下两行（图标与数值在上，标签在下）。 */
internal val AccountActionsStackedBreakpoint: Dp = 480.dp

/** 可用宽度低于此值时四段胶囊收进“更多操作”菜单。 */
internal val AccountActionsCollapseBreakpoint: Dp = 240.dp

internal fun shouldStackAccountSegments(actionsWidth: Dp): Boolean =
    actionsWidth > 0.dp && actionsWidth < AccountActionsStackedBreakpoint

internal fun shouldCollapseAccountSegments(actionsWidth: Dp): Boolean =
    actionsWidth > 0.dp && actionsWidth < AccountActionsCollapseBreakpoint

/** 每段圆角：首段与末段外侧 16dp，其余边 4dp。 */
internal fun segmentCornerDp(index: Int, count: Int): Pair<Dp, Dp> {
    val start = if (index == 0) AccountSegmentOuterCorner else AccountSegmentInnerCorner
    val end = if (index == count - 1) AccountSegmentOuterCorner else AccountSegmentInnerCorner
    return start to end
}

internal enum class AccountSegmentKey {
    Followings,
    Coins,
    Messages,
    Settings,
}

@Immutable
internal data class AccountSegmentModel(
    val key: AccountSegmentKey,
    val label: String,
    val value: String?,
    val contentDescription: String,
)

/**
 * 四段快捷胶囊的文案与数值：关注、硬币、消息、设置。
 *
 * 关注数与硬币余额为 null 时不显示数值，只保留标签；与 Bilby 的 `AccountActions` 一致。
 */
internal fun accountSegmentModels(following: Int?, coins: Double?): List<AccountSegmentModel> =
    listOf(
        segment(
            key = AccountSegmentKey.Followings,
            label = "关注",
            value = following?.let { formatSegmentValue(it.toDouble()) },
        ),
        segment(
            key = AccountSegmentKey.Coins,
            label = "硬币",
            value = coins?.let(::formatSegmentValue),
        ),
        segment(key = AccountSegmentKey.Messages, label = "消息", value = null),
        segment(key = AccountSegmentKey.Settings, label = "设置", value = null),
    )

private fun segment(key: AccountSegmentKey, label: String, value: String?): AccountSegmentModel =
    AccountSegmentModel(
        key = key,
        label = label,
        value = value,
        contentDescription = if (value != null) "$label $value" else label,
    )

/** 数字缩写：`>= 999950` 用 M，`>= 1000` 用 K，整数原样，其余保留一位小数。 */
internal fun formatSegmentValue(value: Double): String = when {
    value >= 999_950 -> String.format(Locale.US, "%.1fM", value / 1_000_000)
    value >= 1_000 -> String.format(Locale.US, "%.1fK", value / 1_000)
    value % 1.0 == 0.0 -> value.toLong().toString()
    else -> String.format(Locale.US, "%.1f", value)
}

// ---- 货架 ----

/** 四个货架在页面中的顺序、标题与空态文案（Bilby 顺序）。 */
internal enum class ProfileShelfKind(val title: String, val emptyText: String) {
    History("历史记录", "还没有历史记录"),
    WatchLater("稍后再看", "稍后再看是空的"),
    Favorites("收藏夹", "还没有收藏夹"),
    Offline("离线缓存", "还没有离线缓存"),
}

internal val ProfileShelfOrder: List<ProfileShelfKind> = ProfileShelfKind.entries

/** 货架内容阶段：与 Bilby 的 `SectionBody` 判定顺序一致，错误优先于已有数据。 */
internal sealed interface ProfileShelfPhase {
    data object Loading : ProfileShelfPhase
    data class Failed(val message: UiMessage) : ProfileShelfPhase
    data object Empty : ProfileShelfPhase
    data object Content : ProfileShelfPhase
}

internal fun <T> ProfilePreviewState<T>.toShelfPhase(): ProfileShelfPhase = when {
    loading && items.isEmpty() -> ProfileShelfPhase.Loading
    error != null -> ProfileShelfPhase.Failed(error)
    items.isEmpty() -> ProfileShelfPhase.Empty
    else -> ProfileShelfPhase.Content
}

/** 顶栏刷新指示：任一货架在已有数据上刷新时显示转圈。 */
internal fun profileHeaderRefreshing(state: ProfileUiState): Boolean =
    (state.history.loading && state.history.items.isNotEmpty()) ||
        (state.toView.loading && state.toView.items.isNotEmpty()) ||
        (state.favFolders.loading && state.favFolders.items.isNotEmpty())

/** 收藏夹卡元信息：“12 个视频  公开”。 */
internal fun favoriteFolderMeta(count: Int, isPublic: Boolean): String =
    "${count.coerceAtLeast(0)} 个视频$MetaSeparator${if (isPublic) "公开" else "私密"}"

/** 字节数：没有 KB 档，不足 1GB 显示 MB，达到 1GB 显示 GB。 */
internal fun formatOfflineBytes(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / 1024.0 / 1024.0
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}

/** 离线货架标题元信息：“3 个视频  12.5 MB”。 */
internal fun offlineSummary(count: Int, usedBytes: Long): String =
    "${count.coerceAtLeast(0)} 个视频$MetaSeparator${formatOfflineBytes(usedBytes)}"

/** 视频卡时长文案；时长未知时为空串，不画时长角标。 */
internal fun shelfDurationText(durationMs: Long): String =
    if (durationMs > 0L) formatDuration(durationMs / 1000L) else ""

/** 视频卡底部进度文案：已看完或“看到 mm:ss”；无进度时为 null。 */
internal fun shelfProgressMeta(progressMs: Long, durationMs: Long): String? = when {
    durationMs > 0L && progressMs >= durationMs -> "已看完"
    progressMs > 0L -> "看到 ${formatDuration(progressMs / 1000L)}"
    else -> null
}

/** 视频卡底部进度比例：已看完为 1，有进度且时长已知时为比例，否则不画进度条。 */
internal fun shelfProgressFraction(progressMs: Long, durationMs: Long): Float? = when {
    durationMs > 0L && progressMs >= durationMs -> 1f
    durationMs > 0L && progressMs > 0L ->
        (progressMs.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)

    else -> null
}

/** 离线视频卡底部元信息：分 P 标题与已下载字节数。 */
internal fun offlineCardMeta(pageTitle: String, downloadedBytes: Long): String? {
    val parts = listOfNotNull(
        pageTitle.trim().takeIf { it.isNotEmpty() },
        formatOfflineBytes(downloadedBytes).takeIf { downloadedBytes > 0L },
    )
    return parts.takeIf { it.isNotEmpty() }?.joinToString(MetaSeparator)
}

/** 轮播视频卡的展示模型，由历史、稍后再看、离线条目各自映射得到。 */
@Immutable
internal data class ProfileShelfVideo(
    val bvid: String,
    val cid: Long?,
    val page: Int,
    val title: String,
    val coverUrl: String,
    val durationText: String,
    val meta: String?,
    val progressFraction: Float?,
    val enabled: Boolean = true,
    val typeBadge: String = "",
)

internal fun HistoryItem.toShelfVideo(): ProfileShelfVideo = ProfileShelfVideo(
    bvid = bvid,
    cid = cid.takeIf { it > 0L },
    page = 1,
    title = title,
    coverUrl = coverUrl,
    durationText = shelfDurationText(durationMs),
    meta = shelfProgressMeta(progressMs, durationMs),
    progressFraction = shelfProgressFraction(progressMs, durationMs),
)

internal fun WatchLaterItem.toShelfVideo(): ProfileShelfVideo = ProfileShelfVideo(
    bvid = bvid,
    cid = null,
    page = 1,
    title = title,
    coverUrl = coverUrl,
    durationText = shelfDurationText(durationMs),
    meta = shelfProgressMeta(progressMs, durationMs),
    progressFraction = shelfProgressFraction(progressMs, durationMs),
)

internal fun ProfileOfflineItem.toShelfVideo(): ProfileShelfVideo = ProfileShelfVideo(
    bvid = bvid,
    cid = cid.takeIf { it > 0L },
    page = page.coerceAtLeast(1),
    title = title,
    coverUrl = coverUrl,
    durationText = shelfDurationText(durationMs),
    meta = offlineCardMeta(pageTitle, downloadedBytes),
    progressFraction = null,
)
