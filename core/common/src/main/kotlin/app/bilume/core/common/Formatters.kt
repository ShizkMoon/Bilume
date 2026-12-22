package app.bilume.core.common

import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3600L
private const val SECONDS_PER_DAY = 86_400L
private const val DAYS_PER_WEEK = 7L

private const val COUNT_TEN_THOUSAND = 10_000L
private const val COUNT_HUNDRED_MILLION = 100_000_000L

private val YEAR_MONTH_DAY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
private val MONTH_DAY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd", Locale.ROOT)
private val DATE_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
private val TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

/**
 * 秒数格式化为 `mm:ss` 或 `h:mm:ss`。
 *
 * 负数按 0 处理；小时不补零，分钟与秒固定两位。
 */
fun formatDuration(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0L)
    val hours = seconds / SECONDS_PER_HOUR
    val minutes = (seconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val secs = seconds % SECONDS_PER_MINUTE
    return if (hours > 0L) {
        "$hours:${twoDigits(minutes)}:${twoDigits(secs)}"
    } else {
        "${twoDigits(minutes)}:${twoDigits(secs)}"
    }
}

private fun twoDigits(value: Long): String = if (value < 10L) "0$value" else value.toString()

/**
 * 播放量、弹幕数、点赞数等计数格式化为原始值、`万` 或 `亿`，保留一位小数。
 *
 * 万与亿边界按精确值切换；四舍五入后万值达到 10000.0 时进位为亿。
 * 负数按 0 处理；超大值不溢出。
 */
fun formatCount(count: Long): String {
    if (count <= 0L) return "0"
    if (count < COUNT_TEN_THOUSAND) return count.toString()
    if (count < COUNT_HUNDRED_MILLION) {
        val tenths = divideRounded(count, 1_000L)
        if (tenths >= 100_000L) return formatYi(count)
        return "${tenths / 10L}.${tenths % 10L}万"
    }
    return formatYi(count)
}

private fun formatYi(count: Long): String {
    val tenths = divideRounded(count, 10_000_000L)
    return "${tenths / 10L}.${tenths % 10L}亿"
}

/**
 * 无溢出的四舍五入整除：等价于 `(value + divisor / 2) / divisor`，对 [Long.MAX_VALUE] 安全。
 */
private fun divideRounded(value: Long, divisor: Long): Long {
    val half = divisor / 2L
    val quotient = value / divisor
    val remainder = value % divisor
    return quotient + if (remainder >= half) 1L else 0L
}

/**
 * 相对时间：刚刚、N 分钟前、N 小时前、N 天前；超过 7 天显示日期（同年 `MM-dd`，跨年 `yyyy-MM-dd`）。
 *
 * 未来时间按“刚刚”处理；负数时间戳按真实日期处理；极端年份超出 java.time 范围时返回 `—`。
 */
fun formatRelativeTime(
    epochSec: Long,
    nowSec: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (epochSec >= nowSec) return "刚刚"
    val diff = if (epochSec < 0L && nowSec > Long.MAX_VALUE + epochSec) {
        Long.MAX_VALUE
    } else {
        nowSec - epochSec
    }
    return when {
        diff < SECONDS_PER_MINUTE -> "刚刚"
        diff < SECONDS_PER_HOUR -> "${diff / SECONDS_PER_MINUTE}分钟前"
        diff < SECONDS_PER_DAY -> "${diff / SECONDS_PER_HOUR}小时前"
        diff < SECONDS_PER_DAY * DAYS_PER_WEEK -> "${diff / SECONDS_PER_DAY}天前"
        else -> {
            val date = localDate(epochSec, zone) ?: return "—"
            val nowDate = localDate(nowSec, zone) ?: return "—"
            if (date.year == nowDate.year) {
                date.format(MONTH_DAY_FORMATTER)
            } else {
                date.format(YEAR_MONTH_DAY_FORMATTER)
            }
        }
    }
}

/**
 * 日期 `yyyy-MM-dd`；时间戳超出 java.time 可表示范围时返回 `—`。
 */
fun formatDate(epochSec: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    localDate(epochSec, zone)?.format(YEAR_MONTH_DAY_FORMATTER) ?: "—"

/**
 * 日期时间 `yyyy-MM-dd HH:mm`；时间戳超出 java.time 可表示范围时返回 `—`。
 */
fun formatDateTime(epochSec: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val dateTime = try {
        Instant.ofEpochSecond(epochSec).atZone(zone)
    } catch (_: DateTimeException) {
        return "—"
    }
    return dateTime.format(DATE_TIME_FORMATTER)
}

/**
 * 时间 `HH:mm`；时间戳超出 java.time 可表示范围时返回 `—`。
 */
fun formatTime(epochSec: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val dateTime = try {
        Instant.ofEpochSecond(epochSec).atZone(zone)
    } catch (_: DateTimeException) {
        return "—"
    }
    return dateTime.format(TIME_FORMATTER)
}

private fun localDate(epochSec: Long, zone: ZoneId) = try {
    Instant.ofEpochSecond(epochSec).atZone(zone).toLocalDate()
} catch (_: DateTimeException) {
    null
}
