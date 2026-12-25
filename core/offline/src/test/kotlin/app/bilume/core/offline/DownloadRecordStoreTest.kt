package app.bilume.core.offline

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadRecordStoreTest {

    private fun metadata(id: String, title: String = "测试视频") = DownloadMetadata(
        id = id,
        bvid = "BV1xx411c7mD",
        cid = 1001L,
        qn = 80,
        title = title,
        coverUrl = "https://i.example/cover.jpg",
        upName = "测试UP",
        page = 1,
        pageTitle = "第一P",
        durationMs = 120_000L,
        estimatedBytes = 9_000_000L,
        requestUri = "file:///data/manifest.mpd",
        mimeType = "application/dash+xml",
        manifestPath = "/data/manifest.mpd",
        createdAtMs = 1_700_000_000_000L,
    )

    @Test
    fun `round trip upsert and remove preserve metadata`() {
        val file = File.createTempFile("downloads", ".json").apply { delete() }
        val store = DownloadRecordStore(file)

        assertTrue(store.write(listOf(metadata("a"), metadata("b", "第二个"))))
        val read = store.read()
        assertEquals(listOf("a", "b"), read.map { it.id })
        assertEquals("第二个", read[1].title)
        assertEquals("/data/manifest.mpd", read[0].manifestPath)
        assertFalse(File(file.parentFile, "${file.name}.tmp").exists())

        assertTrue(store.upsert(metadata("a", "更新标题")))
        assertEquals("更新标题", store.read().first { it.id == "a" }.title)

        assertTrue(store.remove("a"))
        assertEquals(listOf("b"), store.read().map { it.id })
    }

    @Test
    fun `corrupt file reads as empty and can be rewritten`() {
        val file = File.createTempFile("downloads-corrupt", ".json")
        file.writeText("{not-json")
        val store = DownloadRecordStore(file)

        assertTrue(store.read().isEmpty())
        assertTrue(store.upsert(metadata("x")))
        assertEquals(listOf("x"), store.read().map { it.id })
        file.delete()
    }
}
