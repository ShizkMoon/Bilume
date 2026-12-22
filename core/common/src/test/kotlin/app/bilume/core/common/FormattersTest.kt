package app.bilume.core.common

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

class FormattersTest {

    private val utc: ZoneId = ZoneOffset.UTC

    @Test
    fun `duration formats minutes and hours with negative clamped to zero`() {
        assertEquals("00:00", formatDuration(-1))
        assertEquals("00:00", formatDuration(0))
        assertEquals("00:59", formatDuration(59))
        assertEquals("01:00", formatDuration(60))
        assertEquals("09:59", formatDuration(599))
        assertEquals("59:59", formatDuration(3599))
        assertEquals("1:00:00", formatDuration(3600))
        assertEquals("1:01:01", formatDuration(3661))
        assertEquals("23:59:59", formatDuration(86_399))
        assertEquals("2562047788015215:30:07", formatDuration(Long.MAX_VALUE))
    }

    @Test
    fun `count formats thousands and hundred millions with one decimal`() {
        assertEquals("0", formatCount(0))
        assertEquals("0", formatCount(-5))
        assertEquals("9999", formatCount(9999))
        assertEquals("1.0万", formatCount(10_000))
        assertEquals("1.1万", formatCount(10_500))
        assertEquals("1.2万", formatCount(12_345))
        assertEquals("10.0万", formatCount(99_999))
        assertEquals("9999.4万", formatCount(99_994_499))
        assertEquals("9999.5万", formatCount(99_994_500))
        assertEquals("1.0亿", formatCount(99_999_500))
        assertEquals("1.0亿", formatCount(100_000_000))
        assertEquals("1.2亿", formatCount(123_456_789))
        assertEquals("10.0亿", formatCount(999_999_999))
        assertEquals("92233720368.5亿", formatCount(Long.MAX_VALUE))
    }

    @Test
    fun `relative time covers seconds minutes hours days and dates`() {
        val now = Instant.parse("2024-03-15T12:00:00Z").epochSecond

        assertEquals("刚刚", formatRelativeTime(now, now, utc))
        assertEquals("刚刚", formatRelativeTime(now + 120, now, utc))
        assertEquals("刚刚", formatRelativeTime(now - 59, now, utc))
        assertEquals("1分钟前", formatRelativeTime(now - 60, now, utc))
        assertEquals("59分钟前", formatRelativeTime(now - 3599, now, utc))
        assertEquals("1小时前", formatRelativeTime(now - 3600, now, utc))
        assertEquals("23小时前", formatRelativeTime(now - 86_399, now, utc))
        assertEquals("1天前", formatRelativeTime(now - 86_400, now, utc))
        assertEquals("6天前", formatRelativeTime(now - 6 * 86_400L, now, utc))

        val sevenDaysAgo = Instant.parse("2024-03-08T12:00:00Z").epochSecond
        assertEquals("03-08", formatRelativeTime(sevenDaysAgo, now, utc))

        val lastYear = Instant.parse("2023-12-31T12:00:00Z").epochSecond
        assertEquals("2023-12-31", formatRelativeTime(lastYear, now, utc))
    }

    @Test
    fun `absolute dates handle epoch zero negative and out of range`() {
        assertEquals("1970-01-01", formatDate(0, utc))
        assertEquals("1970-01-01 00:00", formatDateTime(0, utc))
        assertEquals("00:00", formatTime(0, utc))

        assertEquals("1969-12-31", formatDate(-1, utc))
        assertEquals("1969-12-31 23:59", formatDateTime(-1, utc))
        assertEquals("23:59", formatTime(-1, utc))

        assertEquals("—", formatDate(Long.MIN_VALUE, utc))
        assertEquals("—", formatDateTime(Long.MAX_VALUE, utc))
        assertEquals("—", formatTime(Long.MAX_VALUE, utc))
        assertEquals("—", formatRelativeTime(Long.MIN_VALUE, 0, utc))
    }
}
