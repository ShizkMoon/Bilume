package app.bilume.feature.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSystemStatusTest {

    @Test
    fun `clock text is zero padded`() {
        assertEquals("09:05", formatClockTime(hour = 9, minute = 5))
        assertEquals("23:59", formatClockTime(hour = 23, minute = 59))
    }

    @Test
    fun `minute timer waits for the next minute boundary`() {
        assertEquals(90L, millisUntilNextMinute(nowMillis = 59_930L))
        assertEquals(20L + 30_000L, millisUntilNextMinute(nowMillis = 30_000L))
        assertEquals(50L, millisUntilNextMinute(nowMillis = 59_990L))
    }

    @Test
    fun `network labels cover wifi cellular other and offline`() {
        assertEquals("Wi-Fi", networkLabel(PlayerNetworkKind.Wifi))
        assertEquals("移动网络", networkLabel(PlayerNetworkKind.Cellular))
        assertEquals("其他", networkLabel(PlayerNetworkKind.Other))
        assertEquals("离线", networkLabel(PlayerNetworkKind.Offline))
        assertEquals("", networkLabel(PlayerNetworkKind.Unknown))
    }

    @Test
    fun `battery parsing rejects missing cells and rounds percent`() {
        assertNull(parseBatteryStatus(true, -1, 100, 2, 0, chargingStatus = 2))
        assertNull(parseBatteryStatus(true, 50, 0, 2, 0, chargingStatus = 2))
        assertNull(parseBatteryStatus(false, 50, 100, 2, 0, chargingStatus = 2))

        val charging = parseBatteryStatus(true, 50, 200, 2, 0, chargingStatus = 2)
        assertEquals(25, charging?.percent)
        assertTrue(charging?.isCharging == true)

        val plugged = parseBatteryStatus(true, 200, 200, 3, 1, chargingStatus = 2)
        assertEquals(100, plugged?.percent)
        assertTrue(plugged?.isCharging == true)

        val discharging = parseBatteryStatus(true, 42, 100, 3, 0, chargingStatus = 2)
        assertEquals(42, discharging?.percent)
        assertFalse(discharging?.isCharging == true)
    }

    @Test
    fun `battery text shows percent and charging state`() {
        assertEquals("85%", formatBatteryStatus(PlayerBatteryStatus(85, isCharging = false)))
        assertEquals("85% 充电", formatBatteryStatus(PlayerBatteryStatus(85, isCharging = true)))
    }

    @Test
    fun `status text joins available items without separators for unknown values`() {
        val full = PlayerSystemStatus(
            timeText = "12:30",
            network = PlayerNetworkKind.Wifi,
            battery = PlayerBatteryStatus(80, isCharging = false),
        )
        assertEquals("12:30 Wi-Fi 80%", playerSystemStatusText(full))

        val offline = PlayerSystemStatus(
            timeText = "12:30",
            network = PlayerNetworkKind.Offline,
            battery = null,
        )
        assertEquals("12:30 离线", playerSystemStatusText(offline))

        val empty = PlayerSystemStatus(
            timeText = "",
            network = PlayerNetworkKind.Unknown,
            battery = null,
        )
        assertEquals("", playerSystemStatusText(empty))
    }
}
