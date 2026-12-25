package app.bilume.feature.video

import app.bilume.core.designsystem.PlaybackKeyAction
import app.bilume.core.designsystem.PlaybackKeyCode
import app.bilume.core.designsystem.playbackKeyAction
import androidx.compose.ui.input.key.Key
import app.bilume.core.designsystem.toBilumePlaybackKeyCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardShortcutHelpTest {

    @Test
    fun `help lists 6 to 8 readable rows with non blank keys and actions`() {
        val rows = keyboardShortcutHelpRows()
        assertTrue("expected 6..8 rows, got ${rows.size}", rows.size in 6..8)
        assertTrue(rows.all { it.keys.isNotBlank() && it.action.isNotBlank() })
    }

    @Test
    fun `help derives every row from the playback key mapping`() {
        val rows = keyboardShortcutHelpRows()
        val expected = listOf(
            "空格 / K" to "播放 / 暂停",
            "A / ←" to "后退 5 秒",
            "D / →" to "前进 5 秒",
            "J" to "后退 10 秒",
            "L" to "前进 10 秒",
            "F" to "全屏 / 退出全屏",
            "R" to "从头重播",
            "0–9" to "跳转到 0%–90%",
        )
        assertEquals(expected.map { KeyboardShortcutHelpRow(it.first, it.second) }, rows)
    }

    @Test
    fun `digit row covers every digit key mapped by the policy`() {
        val digitCodes = PlaybackKeyCode.entries.filter { code ->
            playbackKeyAction(code) is PlaybackKeyAction.SeekPercent
        }
        assertEquals(10, digitCodes.size)
        val digitRow = keyboardShortcutHelpRows().last()
        assertEquals("0–9", digitRow.keys)
        assertEquals("跳转到 0%–90%", digitRow.action)
    }
}
