package app.bilume.baselineprofile

import android.content.res.Resources
import android.os.SystemClock
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2

/**
 * Hardcoded, non-localized contentDescription values declared in app UI code (not string
 * resources), so they stay stable regardless of device locale.
 *
 * - [HomeSearch]: `feature/home/src/main/kotlin/app/bilume/feature/home/HomeScreen.kt:115`
 *   (`SearchPillLabel`)
 * - [Back]: `feature/video/src/main/kotlin/app/bilume/feature/video/PlayerPane.kt:683`
 * - [Pause], [Play]: `feature/video/src/main/kotlin/app/bilume/feature/video/PlayerPane.kt:587,851`
 * - [SendDanmaku]: `feature/video/src/main/kotlin/app/bilume/feature/video/PlayerPane.kt:1011`
 * - [CloseSendDanmaku]: `feature/video/src/main/kotlin/app/bilume/feature/video/DanmakuSheets.kt:536`
 * - [OpenComments]: `feature/video/src/main/kotlin/app/bilume/feature/video/VideoDetailContent.kt:493`
 * - [CloseComments]: `feature/video/src/main/kotlin/app/bilume/feature/video/CommentSheet.kt:193`
 */
internal object AppUiDescriptions {
    const val HomeSearch = "搜索视频、UP 主"
    const val Back = "返回"
    const val Pause = "暂停"
    const val Play = "播放"
    const val SendDanmaku = "发送弹幕"
    const val CloseSendDanmaku = "关闭发送弹幕"
    const val OpenComments = "查看全部评论"
    const val CloseComments = "关闭评论"
}

internal const val HomeReadyTimeoutMs = 15_000L
internal const val FeedContentTimeoutMs = 8_000L
internal const val PageOpenTimeoutMs = 6_000L

internal enum class ScrollOutcome {
    FOUND,
    NOT_FOUND,
    SWIPE_FAILED,
}

/**
 * Polls [find] until it returns a non-null value or [timeoutMs] elapses.
 * Exceptions from UiAutomator propagate; this helper never swallows failures.
 */
private inline fun <T : Any> waitUntil(
    timeoutMs: Long,
    pollMs: Long = 100L,
    find: () -> T?,
): T? {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    while (true) {
        find()?.let { return it }
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0L) return null
        SystemClock.sleep(minOf(pollMs.coerceAtLeast(1L), remaining))
    }
}

internal fun UiDevice.awaitVisibleObject(
    selector: BySelector,
    timeoutMs: Long,
): UiObject2? = waitUntil(timeoutMs) {
    findObjects(selector).firstOrNull { node -> !node.visibleBounds.isEmpty }
}

internal fun UiDevice.awaitVisibleDesc(
    description: String,
    timeoutMs: Long,
): UiObject2? = awaitVisibleObject(By.desc(description), timeoutMs)

/** Returns true only after no visible node with [description] remains. */
internal fun UiDevice.awaitDescGone(
    description: String,
    timeoutMs: Long,
): Boolean = waitUntil(timeoutMs) {
    if (findObjects(By.desc(description)).none { node -> !node.visibleBounds.isEmpty }) {
        true
    } else {
        null
    }
} ?: false

/** Taps the visible center of [this] node; returns false when the node has no visible bounds. */
internal fun UiObject2.clickVisible(): Boolean {
    if (visibleBounds.isEmpty) return false
    click()
    return true
}

internal fun UiDevice.tapVisibleDesc(description: String, timeoutMs: Long): Boolean {
    val node = awaitVisibleDesc(description, timeoutMs) ?: return false
    return node.clickVisible()
}

internal fun UiDevice.pause(milliseconds: Long) {
    SystemClock.sleep(milliseconds)
}

/** Swipes the feed vertically; returns the UiDevice gesture result without swallowing it. */
internal fun UiDevice.swipeFeedUp(): Boolean {
    val width = displayWidth
    val height = displayHeight
    return swipe(
        width / 2,
        (height * 0.72f).toInt(),
        width / 2,
        (height * 0.32f).toInt(),
        24,
    )
}

/**
 * Scrolls the video detail page until [description] is visible.
 * Gesture rejection is reported separately from content that is not present.
 */
internal fun UiDevice.scrollUntilVisibleDesc(
    description: String,
    maxSwipes: Int,
    settleMs: Long = 700L,
    finalWaitMs: Long = 1_500L,
): ScrollOutcome {
    if (awaitVisibleDesc(description, 0L) != null) return ScrollOutcome.FOUND
    repeat(maxSwipes) {
        if (!swipeFeedUp()) return ScrollOutcome.SWIPE_FAILED
        pause(settleMs)
        if (awaitVisibleDesc(description, 0L) != null) return ScrollOutcome.FOUND
    }
    return if (awaitVisibleDesc(description, finalWaitMs) != null) {
        ScrollOutcome.FOUND
    } else {
        ScrollOutcome.NOT_FOUND
    }
}

/**
 * Reveals the player control layer when it has auto-hidden. Taps safe coordinates derived from
 * screen width: the 16:9 player sits below the status bar in portrait and in the left 3/5 pane in
 * two-pane layout, so (0.30W, 0.169W) and (0.25W, 0.25W) are inside the video surface in both.
 * All taps are bounded by the display dimensions; playback buttons themselves are clicked by
 * their contentDescription instead of coordinates.
 */
internal fun UiDevice.revealPlayerControls(timeoutMs: Long = 2_000L): Boolean {
    if (awaitVisibleDesc(AppUiDescriptions.Back, 0L) != null) return true
    val width = displayWidth
    val height = displayHeight
    val candidates = listOf(
        (width * 0.30f).toInt() to (width * 0.169f).toInt(),
        (width * 0.25f).toInt() to (width * 0.25f).toInt(),
    )
    for ((x, y) in candidates) {
        if (x !in 0 until width || y !in 0 until height) continue
        if (!click(x, y)) continue
        if (awaitVisibleDesc(AppUiDescriptions.Back, timeoutMs) != null) return true
    }
    return awaitVisibleDesc(AppUiDescriptions.Back, 0L) != null
}

/**
 * Finds a clickable video card inside a vertical feed list. Uses only accessibility geometry and
 * clickable/scrollable state, never localized text. Horizontal carousels are excluded because
 * their scrollable container is shorter than 40% of the display.
 */
internal fun UiDevice.findVideoCardInVerticalFeed(): UiObject2? {
    val density = Resources.getSystem().displayMetrics.density
    val minWidthPx = (100f * density).toInt()
    val minHeightPx = (80f * density).toInt()
    val width = displayWidth
    val height = displayHeight
    val minListWidth = (width * 0.4f).toInt()
    val minListHeight = (height * 0.4f).toInt()
    val lists = findObjects(By.scrollable(true)).filter { node ->
        val bounds = node.visibleBounds
        !bounds.isEmpty && bounds.width() >= minListWidth && bounds.height() >= minListHeight
    }
    return lists.asSequence()
        .flatMap { list ->
            val listBounds = list.visibleBounds
            list.findObjects(By.clickable(true)).asSequence().mapNotNull { node ->
                val bounds = node.visibleBounds
                if (bounds.isEmpty || bounds.width() < minWidthPx || bounds.height() < minHeightPx) {
                    return@mapNotNull null
                }
                val center = node.visibleCenter
                val centerInList = center.x in listBounds.left..listBounds.right &&
                    center.y in listBounds.top..listBounds.bottom
                val centerOnDisplay = center.x in 0 until width && center.y in 0 until height
                if (centerInList && centerOnDisplay) bounds.top to node else null
            }
        }
        .minByOrNull { (top, _) -> top }
        ?.second
}

/** Waits for feed content before any scroll gesture is sent. */
internal fun UiDevice.awaitVideoCard(timeoutMs: Long): UiObject2? = waitUntil(timeoutMs, 200L) {
    findVideoCardInVerticalFeed()
}
