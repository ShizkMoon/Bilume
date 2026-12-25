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
    fun `clear video cache copy preserves offline downloads`() {
        val supporting = CacheClearTarget.VideoCache.supporting().orEmpty()
        assertTrue(supporting.contains("离线视频不受影响"))
        assertTrue(CacheClearTarget.VideoCache.confirmText().contains("离线视频不受影响"))
    }

    @Test
    fun `storage and cdn copy describe real cache controls`() {
        assertTrue(CDN_OPTIMIZATION_SUPPORTING.contains("测速"))
        assertTrue(CDN_OPTIMIZATION_SUPPORTING.contains("蜂窝网络不主动探测"))
        assertTrue(IMAGE_CACHE_LIMIT_SUPPORTING.contains("全局图片缓存"))
        assertTrue(VIDEO_CACHE_LIMIT_SUPPORTING.contains("在线播放临时缓存"))
        assertTrue(VIDEO_CACHE_LIMIT_SUPPORTING.contains("离线下载内容单独保存"))
        assertTrue(DOWNLOAD_WIFI_ONLY_SUPPORTING.contains("Wi-Fi"))
    }
}
