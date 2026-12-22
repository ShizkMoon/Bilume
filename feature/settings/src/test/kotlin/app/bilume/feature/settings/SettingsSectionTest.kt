package app.bilume.feature.settings

import app.bilume.core.designsystem.BilumeIcons
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.junit.Test

class SettingsSectionTest {

    @Test
    fun `section titles keep existing copy`() {
        assertEquals(
            listOf("外观", "播放", "弹幕", "内容与隐私", "存储", "关于"),
            SettingsSection.entries.map { it.title },
        )
    }

    @Test
    fun `section headers use distinct existing icons`() {
        assertSame(BilumeIcons.Tune, SettingsSection.Appearance.icon)
        assertSame(BilumeIcons.PlayArrow, SettingsSection.Playback.icon)
        assertSame(BilumeIcons.Subtitles, SettingsSection.Danmaku.icon)
        assertSame(BilumeIcons.Lock, SettingsSection.Content.icon)
        assertSame(BilumeIcons.Download, SettingsSection.Storage.icon)
        assertSame(BilumeIcons.Info, SettingsSection.About.icon)

        val icons = SettingsSection.entries.map { it.icon }
        assertEquals(icons.size, icons.distinct().size)
    }
}
