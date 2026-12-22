package app.bilume.core.data.timeline

import app.bilume.core.common.AppError
import app.bilume.core.data.support.FakeSettingsRepository
import app.bilume.core.database.dao.TimelineMarkDao
import app.bilume.core.database.entity.TimelineMarkEntity
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.TimelinePreferences
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.player.TimelineMarkSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeTimelineMarkDao : TimelineMarkDao {
    val rows = ArrayList<TimelineMarkEntity>()

    override fun observeAll(bvid: String): Flow<List<TimelineMarkEntity>> =
        flowOf(rows.filter { it.bvid == bvid }.sortedWith(compareBy({ it.startMs }, { it.endMs })))

    override fun observeFresh(bvid: String, minFetchedAtSec: Long): Flow<List<TimelineMarkEntity>> =
        flowOf(rows.filter { it.bvid == bvid && it.fetchedAtSec >= minFetchedAtSec })

    override suspend fun getAll(bvid: String): List<TimelineMarkEntity> =
        rows.filter { it.bvid == bvid }.sortedWith(compareBy({ it.startMs }, { it.endMs }))

    override suspend fun latestFetchedAtSec(bvid: String): Long? =
        rows.filter { it.bvid == bvid }.maxOfOrNull { it.fetchedAtSec }

    override suspend fun upsert(marks: List<TimelineMarkEntity>) {
        rows.addAll(marks)
    }

    override suspend fun clear(bvid: String): Int {
        val before = rows.size
        rows.removeAll { it.bvid == bvid }
        return before - rows.size
    }

    override suspend fun replaceForBvid(bvid: String, marks: List<TimelineMarkEntity>) {
        clear(bvid)
        upsert(marks)
    }

    override suspend fun pruneFetchedBefore(cutoffSec: Long): Int {
        val before = rows.size
        rows.removeAll { it.fetchedAtSec < cutoffSec }
        return before - rows.size
    }

    override suspend fun pruneExpired(nowSec: Long, ttlSec: Long): Int {
        val before = rows.size
        rows.removeAll { it.fetchedAtSec < nowSec - ttlSec }
        return before - rows.size
    }

    override suspend fun clearAll() = rows.clear()
}

class TimelineMarkRepositoryTest {
    private fun settings(nodeUrl: String, enabled: Boolean = true): FakeSettingsRepository =
        FakeSettingsRepository(
            AppPreferences(
                timeline = TimelinePreferences(
                    marksEnabled = enabled,
                    sponsorBlockNodeUrl = nodeUrl,
                ),
            ),
        )

    @Test
    fun loadMarks_sendsOnlyPrivacySafeHeadersAndHashedPath() = runTest {
        val bvid = "BV1xx411c7mD"
        val dao = FakeTimelineMarkDao()
        val captured = ArrayList<Triple<String, Map<String, String>, Long>>()
        val body = """
            [
              {
                "videoID": "$bvid",
                "segments": [
                  {"segment": [10.0, 20.0], "category": "sponsor", "actionType": "skip", "UUID": "u-1"}
                ]
              }
            ]
        """.trimIndent()
        val transport = SponsorBlockTransport { url, headers, timeoutMs ->
            captured += Triple(url, headers, timeoutMs)
            SponsorBlockResponse(200, body)
        }
        val repository = TimelineMarkRepository(
            timelineMarkDao = dao,
            settingsRepository = settings("https://sb.example/"),
            transport = transport,
            clockSec = { 1_000L },
            appVersion = "2.3.4",
        )
        val request = TimelineMarkRequest(bvid = bvid, durationMs = 120_000L)

        val result = repository.loadMarks(request)

        assertEquals(1, captured.size)
        val (url, headers, timeoutMs) = captured.single()
        assertEquals("https://sb.example/api/skipSegments/${TimelineMarkRepository.hashPrefix(bvid)}", url)
        assertEquals(4, TimelineMarkRepository.hashPrefix(bvid).length)
        assertFalse(url.contains(bvid))
        assertEquals(setOf("User-Agent", "Accept"), headers.keys)
        assertEquals("Bilume/2.3.4", headers["User-Agent"])
        assertEquals("application/json", headers["Accept"])
        assertEquals(2_000L, timeoutMs)
        assertFalse(headers.keys.any { it.equals("Cookie", ignoreCase = true) || it.equals("Referer", ignoreCase = true) })

        assertFalse(result.fromCache)
        assertFalse(result.stale)
        val sponsor = result.marks.single { it.kind == TimelineMarkKind.Sponsor }
        assertEquals(10_000L, sponsor.startMs)
        assertEquals(20_000L, sponsor.endMs)
        assertEquals(TimelineMarkSource.SponsorBlock, sponsor.source)
        assertEquals(1, dao.rows.size)
        assertNotNull(dao.latestFetchedAtSec(bvid))

        val cached = repository.loadMarks(request)
        assertTrue(cached.fromCache)
        assertEquals(1, captured.size)
        assertEquals(result.marks, cached.marks)
    }

    @Test
    fun loadMarks_emptyNodeOrDisabled_neverCallsTransport() = runTest {
        var calls = 0
        val transport = SponsorBlockTransport { _, _, _ ->
            calls++
            SponsorBlockResponse(200, "[]")
        }
        val request = TimelineMarkRequest(
            bvid = "BV1",
            durationMs = 120_000L,
            viewPoints = listOf(TimelineChapter(0L, 30_000L, "开头")),
            customMarks = listOf(
                app.bilume.core.player.TimelineMark(
                    startMs = 60_000L,
                    endMs = 70_000L,
                    kind = TimelineMarkKind.Other,
                    label = "自定义",
                    source = TimelineMarkSource.Custom,
                ),
            ),
        )

        val emptyNode = TimelineMarkRepository(
            settingsRepository = settings(""),
            transport = transport,
        ).loadMarks(request)
        assertEquals(0, calls)
        assertTrue(emptyNode.marks.any { it.source == TimelineMarkSource.ViewPoints })
        assertTrue(emptyNode.marks.any { it.source == TimelineMarkSource.Custom })

        val disabled = TimelineMarkRepository(
            settingsRepository = settings("https://sb.example", enabled = false),
            transport = transport,
        ).loadMarks(request)
        assertEquals(0, calls)
        assertTrue(disabled.marks.none { it.source == TimelineMarkSource.SponsorBlock })
    }

    @Test
    fun loadMarks_failureRetriesOnceAndFallsBackToStaleCache() = runTest {
        val bvid = "BV1stale"
        val dao = FakeTimelineMarkDao()
        dao.upsert(
            listOf(
                TimelineMarkEntity(
                    bvid = bvid,
                    startMs = 10_000L,
                    endMs = 20_000L,
                    kind = TimelineMarkKind.Sponsor.name,
                    label = "旧缓存",
                    source = TimelineMarkSource.SponsorBlock.name,
                    fetchedAtSec = 100L,
                ),
            ),
        )
        var calls = 0
        val transport = SponsorBlockTransport { _, _, _ ->
            calls++
            SponsorBlockResponse(503, "unavailable")
        }
        val repository = TimelineMarkRepository(
            timelineMarkDao = dao,
            settingsRepository = settings("https://sb.example"),
            transport = transport,
            clockSec = { 1_000_000L },
        )

        val result = repository.loadMarks(TimelineMarkRequest(bvid = bvid, durationMs = 120_000L))

        assertEquals(2, calls)
        assertTrue(result.stale)
        assertTrue(result.fromCache)
        assertEquals(AppError.Http(503), result.remoteError)
        val mark = result.marks.single()
        assertEquals(10_000L, mark.startMs)
        assertEquals("旧缓存", mark.label)
    }

    @Test
    fun loadMarks_clientErrorDoesNotRetry() = runTest {
        var calls = 0
        val transport = SponsorBlockTransport { _, _, _ ->
            calls++
            SponsorBlockResponse(404, "not found")
        }
        val repository = TimelineMarkRepository(
            settingsRepository = settings("https://sb.example"),
            transport = transport,
        )

        val result = repository.loadMarks(TimelineMarkRequest(bvid = "BV1", durationMs = 120_000L))

        assertEquals(1, calls)
        assertTrue(result.stale)
        assertEquals(AppError.Http(404), result.remoteError)
    }

    @Test
    fun clearAll_removesCachedMarks() = runTest {
        val dao = FakeTimelineMarkDao()
        dao.upsert(
            listOf(
                TimelineMarkEntity("BV1", 0L, 1000L, "Sponsor", "", "SponsorBlock", 1L),
            ),
        )
        val repository = TimelineMarkRepository(timelineMarkDao = dao)

        repository.clearAll()

        assertTrue(dao.rows.isEmpty())
    }
}
