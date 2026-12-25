package app.bilume.core.offline

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadModelsTest {
    @Test
    fun `display title does not repeat equal page title`() {
        val record = record(title = "有人问为什么不跳全身 请看vcr", pageTitle = "有人问为什么不跳全身 请看vcr", page = 1)
        assertEquals("有人问为什么不跳全身 请看vcr", record.displayTitle)
    }

    @Test
    fun `display title labels distinct part without duplicating prefix`() {
        assertEquals(
            "跨年晚会 · P2 第二幕",
            record(title = "跨年晚会", pageTitle = "第二幕", page = 2).displayTitle,
        )
        assertEquals(
            "跨年晚会 · P2 第二幕",
            record(title = "跨年晚会", pageTitle = "P2 第二幕", page = 2).displayTitle,
        )
        assertEquals(
            "跨年晚会",
            record(title = "跨年晚会", pageTitle = " ", page = 2).displayTitle,
        )
    }

    private fun record(title: String, pageTitle: String, page: Int) = DownloadRecord(
        id = "BV1test:1:80",
        bvid = "BV1test",
        cid = 1L,
        qn = 80,
        title = title,
        coverUrl = "",
        upName = "UP",
        page = page,
        pageTitle = pageTitle,
        durationMs = 1_000L,
        estimatedBytes = 0L,
        downloadedBytes = 0L,
        totalBytes = 0L,
        status = DownloadStatus.Completed,
        errorMessage = null,
        speedBytesPerSec = 0L,
        requestUri = "",
        mimeType = "",
        manifestPath = null,
        createdAtMs = 0L,
        updatedAtMs = 0L,
    )
}
