package app.bilume.feature.profile

import app.bilume.core.common.AppError
import app.bilume.core.offline.DownloadRecord
import app.bilume.core.offline.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineDownloadsStateTest {

    private fun record(status: DownloadStatus) = DownloadRecord(
        id = "id-$status",
        bvid = "BV1",
        cid = 1L,
        qn = 80,
        title = "标题",
        coverUrl = "",
        upName = "UP",
        page = 1,
        pageTitle = "第一集",
        durationMs = 1_000L,
        estimatedBytes = 1_000L,
        downloadedBytes = 0L,
        totalBytes = 1_000L,
        status = status,
        errorMessage = null,
        speedBytesPerSec = 0L,
        requestUri = "https://example.invalid/v.mp4",
        mimeType = "video/mp4",
        manifestPath = null,
        createdAtMs = 0L,
        updatedAtMs = 0L,
    )

    @Test
    fun `filters partition download records by status`() {
        assertTrue(OfflineDownloadFilter.All.matches(record(DownloadStatus.Failed)))
        assertTrue(OfflineDownloadFilter.Active.matches(record(DownloadStatus.Queued)))
        assertTrue(OfflineDownloadFilter.Active.matches(record(DownloadStatus.Downloading)))
        assertTrue(OfflineDownloadFilter.Active.matches(record(DownloadStatus.Paused)))
        assertFalse(OfflineDownloadFilter.Active.matches(record(DownloadStatus.Completed)))
        assertTrue(OfflineDownloadFilter.Completed.matches(record(DownloadStatus.Completed)))
        assertFalse(OfflineDownloadFilter.Completed.matches(record(DownloadStatus.Failed)))
        assertTrue(OfflineDownloadFilter.Failed.matches(record(DownloadStatus.Failed)))
        assertEquals("全部", OfflineDownloadFilter.All.label)
        assertEquals("下载中", OfflineDownloadFilter.Active.label)
        assertEquals("已完成", OfflineDownloadFilter.Completed.label)
        assertEquals("失败", OfflineDownloadFilter.Failed.label)
    }

    @Test
    fun `action error text surfaces cause message or fallback`() {
        assertEquals(
            "存储空间不足",
            actionErrorText(AppError.Unknown(IllegalStateException("存储空间不足"))),
        )
        assertEquals("操作失败，请重试", actionErrorText(AppError.Unknown(null)))
    }
}
