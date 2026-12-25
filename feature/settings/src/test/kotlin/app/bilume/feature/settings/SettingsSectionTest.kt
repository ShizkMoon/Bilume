package app.bilume.feature.settings

import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.designsystem.BilumeIcons
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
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

    @Test
    fun `clear video cache copy does not claim offline download cache`() {
        val supporting = CacheClearTarget.VideoCache.supporting().orEmpty()
        assertFalse(supporting.contains("已下载"))
        assertTrue(supporting.contains("不提供离线视频下载"))
        assertTrue(CacheClearTarget.VideoCache.confirmText().contains("不提供离线视频下载"))
    }

    @Test
    fun `storage and cdn copy state unsupported behavior honestly`() {
        assertTrue(CDN_OPTIMIZATION_SUPPORTING.contains("不会主动探测 CDN"))
        assertTrue(IMAGE_CACHE_LIMIT_SUPPORTING.contains("尚未接入实际缓存控制"))
        assertTrue(VIDEO_CACHE_LIMIT_SUPPORTING.contains("仅保存"))
        assertTrue(VIDEO_CACHE_LIMIT_SUPPORTING.contains("不提供离线视频下载"))
    }
}
