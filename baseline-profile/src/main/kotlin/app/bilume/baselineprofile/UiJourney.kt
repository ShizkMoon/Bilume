package app.bilume.baselineprofile

import android.content.res.Resources
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.platform.app.InstrumentationRegistry
import java.util.regex.Pattern
import kotlin.math.roundToInt

/**
 * Hardcoded, non-localized labels declared in the current MD3E UI (not string resources), so
 * they stay stable regardless of device locale.
 */
internal object AppUiText {
    const val HomeSearch = "搜索视频、UP 主"
    const val FeedEnd = "没有更多了"
    const val NavigationHome = "首页"
    const val NavigationProfile = "我的"
    const val VideoTabInfo = "简介"
    const val VideoTabComments = "评论"
    const val VideoTabRelated = "推荐"
    const val SettingsAppearance = "外观"
    const val DanmakuSettingsTitle = "弹幕设置"
    const val PlaybackNotificationTitle = "开启播放通知"
    const val PlaybackNotificationDecline = "暂不"
}

/**
 * Hardcoded, non-localized contentDescription values declared in the current app UI.
 */
internal object AppUiDescriptions {
    const val Player = "播放器"
    const val Back = "返回"
    const val Pause = "暂停"
    const val Play = "播放"
    const val More = "更多"
    const val Progress = "播放进度"
    const val CloseDanmakuSettings = "关闭弹幕设置"
    const val CommentSortHot = "按热门 排序"
    const val CommentSortLatest = "按最新 排序"
    const val SettingsAction = "设置"
    const val DownloadsAction = "离线下载"
}

internal const val HomeReadyTimeoutMs = 15_000L
internal const val FeedContentTimeoutMs = 12_000L
internal const val PageOpenTimeoutMs = 8_000L

private const val PollIntervalMs = 100L
private const val PromptDismissPollMs = 50L
private const val PlayerStateVerifyTimeoutMs = 4_000L
private const val PauseVerifyTimeoutMs = 2_500L
private const val SeekQueryTimeoutMs = 2_000L
private const val SeekVerifyTimeoutMs = 3_000L
private const val DoubleTapTapDurationMs = 30L
private const val DoubleTapGapMs = 60L
private const val DoubleTapHistoryOffsetMs = 200L
private const val DoubleTapSettleMs = 350L

internal const val PlayerControlsHiddenTimeoutMs = 30_000L
internal const val PlaybackPauseTimeoutMs = 45_000L

private const val PlaybackStatePollMs = 300L
private const val PauseControlRetryMs = 1_000L
private const val ControlsRevealRetryMs = 1_000L
private const val CommentScrollSettleMs = 450L
private const val DanmakuScrollSettleMs = 350L

private const val SessionPackageMarker = "package=app.bilume"
private val SessionStatePattern = Regex("state=PlaybackState \\{state=([A-Z_]+)")

private const val PlayerControlsInsetDp = 32f
private const val PlayerBottomBarInsetDp = 27.5f
private const val PlayerSurfacePointXFraction = 0.50f
private const val PlayerSurfacePointYFraction = 0.68f

private val NonEmptyTextPattern: Pattern = Pattern.compile(".+")
private val PlaybackPositionPattern: Pattern = Pattern.compile(
    "^\\d{1,2}:\\d{2}(?::\\d{2})?(?:/(?:\\d{1,2}:\\d{2}(?::\\d{2})?|--:--))?$",
)

/**
 * Finds the visible text node with exactly [text].
 */
internal fun UiDevice.findVisibleText(text: String): UiObject2? =
    findObjects(By.text(text)).firstOrNull { node -> !node.visibleBounds.isEmpty }

/**
 * Finds the visible node with exactly [description].
 */
internal fun UiDevice.findVisibleDesc(description: String): UiObject2? =
    findObjects(By.desc(description)).firstOrNull { node -> !node.visibleBounds.isEmpty }

/**
 * Taps [this] node at its visible center; returns false when the node has no visible bounds.
 */
internal fun UiObject2.clickVisible(): Boolean {
    val bounds = try {
        visibleBounds
    } catch (_: StaleObjectException) {
        return false
    }
    if (bounds.isEmpty) return false
    return try {
        click()
        true
    } catch (_: StaleObjectException) {
        false
    }
}

/**
 * Dismisses the one-time playback notification rationale dialog if it is currently visible.
 * Waits for the dialog window to leave the hierarchy so a retry cannot tap through to the
 * screen behind it.
 */
internal fun UiDevice.dismissPlaybackNotificationPrompt(
    timeoutMs: Long = 5_000L,
): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    while (true) {
        val promptVisible = try {
            findVisibleText(AppUiText.PlaybackNotificationTitle) != null
        } catch (_: StaleObjectException) {
            null
        }
        if (promptVisible == false) return true
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0L) return false
        if (promptVisible == true) {
            val clicked = try {
                findVisibleText(AppUiText.PlaybackNotificationDecline)?.clickVisible() == true
            } catch (_: StaleObjectException) {
                false
            }
            if (clicked) {
                val dismissed = waitForCondition(minOf(PromptDismissPollMs + 2_000L, remaining)) {
                    findVisibleText(AppUiText.PlaybackNotificationTitle) == null &&
                        findVisibleText(AppUiText.PlaybackNotificationDecline) == null
                }
                if (dismissed) return true
            }
        }
        val sleepRemaining = deadline - SystemClock.uptimeMillis()
        if (sleepRemaining <= 0L) return false
        SystemClock.sleep(minOf(PromptDismissPollMs, sleepRemaining))
    }
}

/**
 * Polls [find] until it returns a non-null value or [timeoutMs] elapses. A stale node read is
 * retried on the next poll. Callers dismiss the playback notification prompt explicitly before
 * player interactions so polling loops issue one accessibility query per condition.
 */
private fun <T : Any> UiDevice.waitForValue(
    timeoutMs: Long,
    pollMs: Long = PollIntervalMs,
    find: () -> T?,
): T? {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    while (true) {
        val value = try {
            find()
        } catch (_: StaleObjectException) {
            null
        }
        value?.let { return it }
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0L) return null
        SystemClock.sleep(minOf(pollMs.coerceAtLeast(1L), remaining))
    }
}

private fun UiDevice.waitForCondition(
    timeoutMs: Long,
    pollMs: Long = PollIntervalMs,
    condition: () -> Boolean,
): Boolean = waitForValue(timeoutMs, pollMs) { if (condition()) true else null } ?: false

internal fun UiDevice.awaitVisibleText(
    text: String,
    timeoutMs: Long,
): UiObject2? = waitForValue(timeoutMs) { findVisibleText(text) }

internal fun UiDevice.awaitVisibleDesc(
    description: String,
    timeoutMs: Long,
): UiObject2? = waitForValue(timeoutMs) { findVisibleDesc(description) }

/** Returns true only after no visible node with [description] remains. */
internal fun UiDevice.awaitDescGone(
    description: String,
    timeoutMs: Long,
): Boolean = waitForCondition(timeoutMs) { findVisibleDesc(description) == null }

/**
 * Polls [expected] while repeatedly tapping [description] until the expected condition holds.
 * A tap is retried when a node read is stale or the target was not yet clickable.
 */
internal fun UiDevice.tapDescUntil(
    description: String,
    timeoutMs: Long,
    expected: UiDevice.() -> Boolean,
): Boolean = tapVisibleUntil(timeoutMs, { findVisibleDesc(description) }, expected)

/**
 * Polls [expected] while repeatedly tapping the visible text [text] until the expected condition
 * holds. Used for bottom navigation and tab labels.
 */
internal fun UiDevice.tapTextUntil(
    text: String,
    timeoutMs: Long,
    expected: UiDevice.() -> Boolean,
): Boolean = tapVisibleUntil(timeoutMs, { findVisibleText(text) }, expected)

private fun UiDevice.tapVisibleUntil(
    timeoutMs: Long,
    findTarget: () -> UiObject2?,
    expected: UiDevice.() -> Boolean,
): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    var nextClickAt = 0L
    while (true) {
        if (try {
                expected(this)
            } catch (_: StaleObjectException) {
                false
            }
        ) {
            return true
        }
        val now = SystemClock.uptimeMillis()
        if (now >= deadline) return false
        if (now >= nextClickAt) {
            val clicked = try {
                val target = findTarget()
                target != null && target.clickVisible()
            } catch (_: StaleObjectException) {
                false
            }
            nextClickAt = now + if (clicked) 1_000L else 250L
        }
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0L) {
            return try {
                expected(this)
            } catch (_: StaleObjectException) {
                false
            }
        }
        SystemClock.sleep(minOf(PollIntervalMs, remaining.coerceAtLeast(1L)))
    }
}

/**
 * Swipes the feed vertically; returns the UiDevice gesture result without swallowing it.
 */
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

/**
 * Waits for feed content and returns the top card's stable fingerprint for scroll checks.
 */
internal fun UiDevice.awaitVideoCardFingerprint(timeoutMs: Long): String? =
    waitForValue(timeoutMs, pollMs = 200L) {
        findVideoCardInVerticalFeed()?.let(::cardFingerprint)
    }

/**
 * Fingerprints a feed card by its visible text content, falling back to geometry if the card
 * exposes no text nodes. Used to verify that a swipe actually advanced the feed.
 */
internal fun cardFingerprint(card: UiObject2): String {
    val childTexts = card.findObjects(By.text(NonEmptyTextPattern))
        .mapNotNull { node -> node.text?.trim()?.takeIf { it.isNotEmpty() } }
    val selfText = card.text?.trim()?.takeIf { it.isNotEmpty() }
    val parts = buildList {
        selfText?.let(::add)
        addAll(childTexts)
    }.distinct()
    return parts.joinToString("|").ifEmpty { card.visibleBounds.toShortString() }
}

/**
 * Waits until the topmost feed card differs from [previousFingerprint] or the feed shows its
 * end marker. Returns the new fingerprint, or [previousFingerprint] when the feed has ended.
 */
internal fun UiDevice.awaitFeedScrollOutcome(
    previousFingerprint: String,
    timeoutMs: Long,
): String? = waitForValue(timeoutMs, pollMs = 200L) {
    val endReached = try {
        findVisibleText(AppUiText.FeedEnd) != null
    } catch (_: StaleObjectException) {
        false
    }
    if (endReached) return@waitForValue previousFingerprint
    findVideoCardInVerticalFeed()?.let(::cardFingerprint)?.takeIf { it != previousFingerprint }
}

/**
 * Taps the top vertical feed card until [detailText] becomes visible or the one-time playback
 * notification prompt covers the detail page (the prompt itself proves the detail page opened).
 * After a click, the next click is deferred so a page transition can finish before the card
 * lookup runs again.
 */
internal fun UiDevice.openVideoCardUntil(detailText: String, timeoutMs: Long): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    var nextClickAt = 0L
    while (true) {
        val detailVisible = try {
            findVisibleText(detailText) != null
        } catch (_: StaleObjectException) {
            null
        }
        if (detailVisible == true) return true
        val promptVisible = try {
            findVisibleText(AppUiText.PlaybackNotificationTitle) != null
        } catch (_: StaleObjectException) {
            null
        }
        if (promptVisible == true) return true
        val now = SystemClock.uptimeMillis()
        if (now >= deadline) return false
        if (detailVisible == false && promptVisible == false && now >= nextClickAt) {
            val clicked = try {
                findVideoCardInVerticalFeed()?.clickVisible() == true
            } catch (_: StaleObjectException) {
                false
            }
            nextClickAt = now + if (clicked) 2_000L else 250L
        }
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0L) return false
        SystemClock.sleep(minOf(PollIntervalMs, remaining.coerceAtLeast(1L)))
    }
}

internal data class PlayerControlsGeometry(
    val surfaceX: Int,
    val surfaceY: Int,
    val toggleX: Int,
    val toggleY: Int,
)

/** Waits for the player container bounds; the container stays visible while controls auto-hide. */
internal fun UiDevice.awaitPlayerBounds(timeoutMs: Long): Rect? =
    waitForValue(timeoutMs, pollMs = 200L) {
        findVisibleDesc(AppUiDescriptions.Player)?.visibleBounds?.takeIf { !it.isEmpty }
    }

/**
 * Computes the direct touch targets of the current player chrome from the player bounds:
 * the center surface point used for a double tap and for revealing the chrome, the bottom bar
 * play/pause toggle and the top bar more button.
 */
internal fun playerControlsGeometry(player: Rect): PlayerControlsGeometry {
    val density = Resources.getSystem().displayMetrics.density
    val inset = (PlayerControlsInsetDp * density).roundToInt()
    val bottomInset = (PlayerBottomBarInsetDp * density).roundToInt()
    return PlayerControlsGeometry(
        surfaceX = player.left + (player.width() * PlayerSurfacePointXFraction).roundToInt(),
        surfaceY = player.top + (player.height() * PlayerSurfacePointYFraction).roundToInt(),
        toggleX = player.left + inset,
        toggleY = player.bottom - bottomInset,
    )
}

/** Waits until the player control layer is not visible (the state after auto-hide). */
internal fun UiDevice.awaitPlayerControlsHidden(timeoutMs: Long): Boolean =
    waitForCondition(timeoutMs) { findVisibleDesc(AppUiDescriptions.Back) == null }

/**
 * Picks the bottom-most visible toggle for [description]. The player exposes two nodes with the
 * same label (center overlay and bottom bar); the bottom bar control is the reliable one.
 */
private fun UiDevice.findPlayerToggle(description: String): UiObject2? = try {
    findObjects(By.desc(description))
        .filter { node -> !node.visibleBounds.isEmpty }
        .maxByOrNull { node -> node.visibleBounds.centerY() }
} catch (_: StaleObjectException) {
    null
}

/** Waits for the bottom bar toggle with [description]; controls must already be visible. */
internal fun UiDevice.awaitPlayerToggleDesc(
    description: String,
    timeoutMs: Long,
): UiObject2? = waitForValue(timeoutMs) { findPlayerToggle(description) }

/**
 * Injects two quick touch taps at the player's surface point. The point is outside all visible
 * controls, so the player gesture detector receives both taps and toggles play/pause without
 * depending on whether the auto-hiding chrome is currently visible.
 */
private val SetDisplayIdMethod: java.lang.reflect.Method? = try {
    MotionEvent::class.java.getDeclaredMethod("setDisplayId", Int::class.javaPrimitiveType)
        .apply { isAccessible = true }
} catch (_: ReflectiveOperationException) {
    null
}

private fun touchScreenEvent(
    downTime: Long,
    eventTime: Long,
    action: Int,
    x: Float,
    y: Float,
): MotionEvent {
    val properties = MotionEvent.PointerProperties().apply {
        id = 0
        toolType = MotionEvent.TOOL_TYPE_FINGER
    }
    val coordinates = MotionEvent.PointerCoords().apply {
        pressure = 1f
        size = 1f
        this.x = x
        this.y = y
    }
    val event = MotionEvent.obtain(
        downTime,
        eventTime,
        action,
        1,
        arrayOf(properties),
        arrayOf(coordinates),
        0,
        0,
        1f,
        1f,
        0,
        0,
        InputDevice.SOURCE_TOUCHSCREEN,
        0,
    )
    try {
        SetDisplayIdMethod?.invoke(event, 0)
    } catch (_: ReflectiveOperationException) {
        // The default display id is used when the hidden setter is unavailable.
    }
    return event
}

private fun UiDevice.doubleTapPlayerSurface(geometry: PlayerControlsGeometry): Boolean {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    val x = geometry.surfaceX.toFloat()
    val y = geometry.surfaceY.toFloat()
    val base = SystemClock.uptimeMillis() - DoubleTapHistoryOffsetMs
    val events = listOf(
        touchScreenEvent(base, base, MotionEvent.ACTION_DOWN, x, y),
        touchScreenEvent(base, base + DoubleTapTapDurationMs, MotionEvent.ACTION_UP, x, y),
        touchScreenEvent(
            base + DoubleTapTapDurationMs + DoubleTapGapMs,
            base + DoubleTapTapDurationMs + DoubleTapGapMs,
            MotionEvent.ACTION_DOWN,
            x,
            y,
        ),
        touchScreenEvent(
            base + DoubleTapTapDurationMs + DoubleTapGapMs,
            base + DoubleTapTapDurationMs * 2 + DoubleTapGapMs,
            MotionEvent.ACTION_UP,
            x,
            y,
        ),
    )
    var injected = true
    for (event in events) {
        if (!automation.injectInputEvent(event, false)) injected = false
        event.recycle()
    }
    if (!injected) return false
    SystemClock.sleep(DoubleTapSettleMs)
    return true
}

/**
 * Pauses playback with the player's double-tap surface gesture, then reveals the paused chrome
 * and waits until the pause control turns into play. The chrome stays visible while paused, so
 * this verification is independent of the 3-second auto-hide window.
 */
internal fun UiDevice.pausePlaybackAndAwaitPaused(
    geometry: PlayerControlsGeometry,
    timeoutMs: Long,
): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    while (true) {
        val hiddenRemaining = deadline - SystemClock.uptimeMillis()
        if (hiddenRemaining <= 0L) return false
        if (!awaitPlayerControlsHidden(minOf(hiddenRemaining, PlayerControlsHiddenTimeoutMs))) {
            return false
        }
        if (!doubleTapPlayerSurface(geometry)) return false
        val clickRemaining = deadline - SystemClock.uptimeMillis()
        if (clickRemaining <= 0L) return false
        if (!click(geometry.surfaceX, geometry.surfaceY)) {
            SystemClock.sleep(minOf(PollIntervalMs, clickRemaining))
            continue
        }
        val verifyRemaining = deadline - SystemClock.uptimeMillis()
        if (verifyRemaining <= 0L) return false
        val paused = awaitPlayerToggleDesc(
            AppUiDescriptions.Play,
            minOf(PauseVerifyTimeoutMs, verifyRemaining),
        )
        if (paused != null) return true
    }
}

internal enum class PlaybackSessionState {
    Playing,
    Paused,
    Buffering,
    Other,
}

/**
 * Reads the playback state reported by the app's MediaSession through a read-only shell dump.
 * The session is only used to confirm the result of player controls; it never drives playback.
 */
internal fun UiDevice.readPlaybackSessionState(): PlaybackSessionState {
    val dump = try {
        executeShellCommand("dumpsys media_session")
    } catch (_: Exception) {
        return PlaybackSessionState.Other
    }
    val lines = dump.lines()
    val stackStart = lines.indexOfFirst { line -> line.contains("Sessions Stack") }
    if (stackStart < 0) return PlaybackSessionState.Other
    var index = stackStart + 1
    while (index < lines.size) {
        val line = lines[index]
        if (!line.startsWith("    ") || line.startsWith("      ")) {
            if (line.isNotBlank() && !line.startsWith(" ")) break
            index++
            continue
        }
        val block = mutableListOf(line)
        index++
        while (index < lines.size && lines[index].startsWith("      ")) {
            block.add(lines[index])
            index++
        }
        if (block.none { entry -> entry.contains(SessionPackageMarker) || entry.contains("app.bilume/") }) {
            continue
        }
        val match = block.firstNotNullOfOrNull { entry -> SessionStatePattern.find(entry) } ?: continue
        return when (match.groupValues[1]) {
            "PLAYING" -> PlaybackSessionState.Playing
            "PAUSED" -> PlaybackSessionState.Paused
            "BUFFERING" -> PlaybackSessionState.Buffering
            else -> PlaybackSessionState.Other
        }
    }
    return PlaybackSessionState.Other
}

/**
 * Pauses playback through the visible pause control and waits until the session reports PAUSED.
 * While the player is BUFFERING the loop keeps polling and never flips the ambiguous play/pause
 * toggle a second time, so a queued pause cannot be undone by a retry.
 */
internal fun UiDevice.pausePlaybackAndConfirmPaused(
    geometry: PlayerControlsGeometry,
    timeoutMs: Long,
): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    var lastPauseClickAt = 0L
    var lastRevealAt = 0L
    while (true) {
        val now = SystemClock.uptimeMillis()
        val remaining = deadline - now
        if (remaining <= 0L) return readPlaybackSessionState() == PlaybackSessionState.Paused
        val promptVisible = try {
            findVisibleText(AppUiText.PlaybackNotificationTitle) != null
        } catch (_: StaleObjectException) {
            null
        }
        if (promptVisible == true) {
            dismissPlaybackNotificationPrompt(minOf(PromptDismissTimeoutMs, remaining))
            lastRevealAt = 0L
            continue
        }
        val sessionState = readPlaybackSessionState()
        if (sessionState == PlaybackSessionState.Paused) return true
        val pauseControl = findPlayerToggle(AppUiDescriptions.Pause)
        val playControl = findPlayerToggle(AppUiDescriptions.Play)
        when (sessionState) {
            PlaybackSessionState.Playing -> {
                if (pauseControl != null) {
                    if (now - lastPauseClickAt >= PauseControlRetryMs && pauseControl.clickVisible()) {
                        lastPauseClickAt = SystemClock.uptimeMillis()
                    }
                } else if (playControl == null && now - lastRevealAt >= ControlsRevealRetryMs) {
                    if (click(geometry.surfaceX, geometry.surfaceY)) {
                        lastRevealAt = SystemClock.uptimeMillis()
                    }
                }
            }
            PlaybackSessionState.Buffering -> Unit
            PlaybackSessionState.Other -> {
                if (pauseControl != null && now - lastPauseClickAt >= PauseControlRetryMs) {
                    if (pauseControl.clickVisible()) lastPauseClickAt = SystemClock.uptimeMillis()
                } else if (pauseControl == null && playControl == null &&
                    now - lastRevealAt >= ControlsRevealRetryMs
                ) {
                    if (click(geometry.surfaceX, geometry.surfaceY)) {
                        lastRevealAt = SystemClock.uptimeMillis()
                    }
                }
            }
        }
        val sleepMs = minOf(PlaybackStatePollMs, deadline - SystemClock.uptimeMillis())
        if (sleepMs <= 0L) return readPlaybackSessionState() == PlaybackSessionState.Paused
        SystemClock.sleep(sleepMs)
    }
}

/** Opens the player more menu and waits for its danmaku settings entry. */
internal fun UiDevice.openPlayerMoreMenu(
    geometry: PlayerControlsGeometry,
    timeoutMs: Long,
): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    var nextActionAt = 0L
    while (true) {
        if (try {
                findVisibleText(AppUiText.DanmakuSettingsTitle) != null
            } catch (_: StaleObjectException) {
                false
            }
        ) {
            return true
        }
        val now = SystemClock.uptimeMillis()
        if (now >= deadline) return false
        val promptVisible = try {
            findVisibleText(AppUiText.PlaybackNotificationTitle) != null
        } catch (_: StaleObjectException) {
            null
        }
        if (promptVisible == true) {
            dismissPlaybackNotificationPrompt(minOf(PromptDismissTimeoutMs, deadline - now))
            nextActionAt = 0L
            continue
        }
        if (now >= nextActionAt) {
            val more = try {
                findVisibleDesc(AppUiDescriptions.More)
            } catch (_: StaleObjectException) {
                null
            }
            if (more != null) {
                nextActionAt = now + if (more.clickVisible()) 800L else 250L
            } else {
                click(geometry.surfaceX, geometry.surfaceY)
                nextActionAt = now + ControlsRevealRetryMs
            }
        }
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0L) return false
        SystemClock.sleep(minOf(PollIntervalMs, remaining))
    }
}

/** Returns true once playback is running again: chrome hidden or its pause control visible. */
internal fun UiDevice.awaitPlaybackPlaying(timeoutMs: Long): Boolean =
    waitForCondition(timeoutMs) {
        findVisibleDesc(AppUiDescriptions.Back) == null ||
            findPlayerToggle(AppUiDescriptions.Pause) != null
    }

/** Taps play while paused with visible chrome and verifies that playback is running again. */
internal fun UiDevice.resumePlaybackAndAwaitPlaying(
    geometry: PlayerControlsGeometry,
    timeoutMs: Long,
): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    while (true) {
        val clickRemaining = deadline - SystemClock.uptimeMillis()
        if (clickRemaining <= 0L) return false
        if (!click(geometry.toggleX, geometry.toggleY)) {
            SystemClock.sleep(minOf(PollIntervalMs, clickRemaining))
            continue
        }
        val verifyRemaining = deadline - SystemClock.uptimeMillis()
        if (verifyRemaining <= 0L) return false
        if (awaitPlaybackPlaying(minOf(PlayerStateVerifyTimeoutMs, verifyRemaining))) {
            return true
        }
    }
}

private fun UiDevice.visiblePlaybackTimes(): List<String> = try {
    findObjects(By.text(PlaybackPositionPattern))
        .filter { node -> !node.visibleBounds.isEmpty }
        .mapNotNull { node -> node.text?.takeIf { it.isNotBlank() } }
        .sorted()
} catch (_: StaleObjectException) {
    emptyList()
}

/**
 * Drags the progress bar while playback is paused and verifies that the visible time label
 * changes. Returns false when the bar or time label is unavailable or the position stays fixed.
 */
internal fun UiDevice.seekPlaybackProgress(timeoutMs: Long = 8_000L): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    while (true) {
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0L) return false
        val bounds = waitForValue(minOf(SeekQueryTimeoutMs, remaining), pollMs = 200L) {
            findVisibleDesc(AppUiDescriptions.Progress)?.visibleBounds?.takeIf { !it.isEmpty }
        } ?: continue
        val before = waitForValue(minOf(SeekQueryTimeoutMs, remaining), pollMs = 200L) {
            visiblePlaybackTimes().takeIf { it.isNotEmpty() }
        } ?: continue
        val y = bounds.centerY()
        val startX = bounds.left + (bounds.width() * 0.25f).toInt()
        val endX = bounds.left + (bounds.width() * 0.75f).toInt()
        if (startX !in 0 until displayWidth || endX !in 0 until displayWidth ||
            y !in 0 until displayHeight
        ) {
            return false
        }
        if (!swipe(startX, y, endX, y, 20)) {
            val sleepRemaining = deadline - SystemClock.uptimeMillis()
            if (sleepRemaining <= 0L) return false
            SystemClock.sleep(minOf(PollIntervalMs, sleepRemaining))
            continue
        }
        val verifyRemaining = deadline - SystemClock.uptimeMillis()
        if (verifyRemaining <= 0L) return false
        if (waitForCondition(minOf(SeekVerifyTimeoutMs, verifyRemaining), pollMs = 200L) {
                val after = visiblePlaybackTimes()
                after.isNotEmpty() && after != before
            }
        ) {
            return true
        }
    }
}

/** Returns true when a visible text node [label] belongs to a selected tab. */
private fun UiDevice.isTabSelected(label: String): Boolean = try {
    findObjects(By.text(label)).any { node ->
        !node.visibleBounds.isEmpty && node.hasSelectedAncestor()
    }
} catch (_: StaleObjectException) {
    false
}

private fun UiObject2.hasSelectedAncestor(): Boolean {
    var node: UiObject2? = this
    repeat(5) {
        val current = node ?: return false
        if (current.isSelected) return true
        node = current.parent
    }
    return false
}

/**
 * Selects the video detail tab with [label] and waits until its selected state is reported.
 * Dismisses the one-time playback notification prompt whenever it covers the tab row.
 */
internal fun UiDevice.selectVideoTab(label: String, timeoutMs: Long): Boolean {
    val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceAtLeast(0L)
    var nextClickAt = 0L
    while (true) {
        val selected = try {
            isTabSelected(label)
        } catch (_: StaleObjectException) {
            false
        }
        if (selected) return true
        val now = SystemClock.uptimeMillis()
        if (now >= deadline) return false
        val promptVisible = try {
            findVisibleText(AppUiText.PlaybackNotificationTitle) != null
        } catch (_: StaleObjectException) {
            null
        }
        if (promptVisible == true) {
            dismissPlaybackNotificationPrompt(minOf(PromptDismissTimeoutMs, deadline - now))
            nextClickAt = 0L
            continue
        }
        if (now >= nextClickAt) {
            val clicked = try {
                findVisibleText(label)?.clickVisible() == true
            } catch (_: StaleObjectException) {
                false
            }
            nextClickAt = now + if (clicked) 1_000L else 250L
        }
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0L) return false
        SystemClock.sleep(minOf(PollIntervalMs, remaining))
    }
}

/** Scrolls the embedded comments page below the player area. */
internal fun UiDevice.scrollComments(): Boolean {
    val x = displayWidth / 2
    val height = displayHeight
    val startY = (height * 0.78f).toInt()
    val endY = (height * 0.42f).toInt()
    if (startY <= endY || endY <= 0) return false
    repeat(3) {
        if (!swipe(x, startY, x, endY, 30)) return false
        SystemClock.sleep(CommentScrollSettleMs)
    }
    return true
}

/** Scrolls the expanded danmaku settings sheet without touching the sliders' horizontal axis. */
internal fun UiDevice.scrollDanmakuSettings(): Boolean {
    val x = (displayWidth * 0.90f).toInt()
    val height = displayHeight
    val startY = (height * 0.76f).toInt()
    val endY = (height * 0.40f).toInt()
    if (startY <= endY || endY <= 0) return false
    repeat(2) {
        if (!swipe(x, startY, x, endY, 30)) return false
        SystemClock.sleep(DanmakuScrollSettleMs)
    }
    return true
}

/** Waits until the comments tab sort controls are visible. */
internal fun UiDevice.awaitCommentControls(timeoutMs: Long): Boolean =
    waitForValue(timeoutMs) {
        findVisibleDesc(AppUiDescriptions.CommentSortHot)
            ?: findVisibleDesc(AppUiDescriptions.CommentSortLatest)
    } != null

/** Waits until the comments tab sort controls leave the visible page. */
internal fun UiDevice.awaitCommentControlsGone(timeoutMs: Long): Boolean =
    waitForCondition(timeoutMs) {
        findVisibleDesc(AppUiDescriptions.CommentSortHot) == null &&
            findVisibleDesc(AppUiDescriptions.CommentSortLatest) == null
    }
