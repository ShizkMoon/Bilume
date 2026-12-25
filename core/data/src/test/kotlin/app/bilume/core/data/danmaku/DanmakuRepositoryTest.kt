package app.bilume.core.data.danmaku

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.data.support.TestDispatcherProvider
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuMode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.coroutines.CoroutineContext

private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
    var current = value
    while (true) {
        if ((current and 0x7FL.inv()) == 0L) {
            out.write(current.toInt())
            return
        }
        out.write(((current and 0x7F) or 0x80).toInt())
        current = current ushr 7
    }
}

private fun writeField(out: ByteArrayOutputStream, fieldNumber: Int, value: Long) {
    writeVarint(out, ((fieldNumber shl 3) or 0).toLong())
    writeVarint(out, value)
}

private fun writeStringField(out: ByteArrayOutputStream, fieldNumber: Int, value: String) {
    val bytes = value.toByteArray(Charsets.UTF_8)
    writeVarint(out, ((fieldNumber shl 3) or 2).toLong())
    writeVarint(out, bytes.size.toLong())
    out.write(bytes)
}

private fun encodeSegment(items: List<Triple<Long, Int, String>>): ByteArray {
    val out = ByteArrayOutputStream()
    for ((id, progressMs, content) in items) {
        val entry = ByteArrayOutputStream()
        writeField(entry, 1, id)
        writeField(entry, 2, progressMs.toLong())
        writeField(entry, 3, 1L)
        writeStringField(entry, 7, content)
        val bytes = entry.toByteArray()
        writeVarint(out, (1 shl 3) or 2)
        writeVarint(out, bytes.size.toLong())
        out.write(bytes)
    }
    return out.toByteArray()
}

class DanmakuRepositoryTest {
    @Test
    fun loadSegment_cachesDecodedItems_andUsesOneBasedApiIndex() = runTest {
        val dispatchers = testDispatchers()
        val calls = ArrayList<Pair<Long, Int>>()
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val cid = args[0] as Long
                    val segIndex = args[1] as Int
                    calls += cid to segIndex
                    AppResult.Success(
                        encodeSegment(
                            listOf(
                                Triple(1L, 1_000, "seg-$segIndex"),
                                Triple(2L, 500, "earlier"),
                            ),
                        ),
                    )
                },
            ),
        )
        val repository = DanmakuRepository(api = api, scope = backgroundScope, dispatcherProvider = dispatchers)

        val first = repository.loadSegment(cid = 99L, segmentIndex = 0)
        val second = repository.loadSegment(cid = 99L, segmentIndex = 0)

        val segment = (first as AppResult.Success).value
        assertEquals(99L, segment.cid)
        assertEquals(0, segment.segmentIndex)
        assertEquals(listOf("earlier", "seg-1"), segment.items.map { it.content })
        assertEquals(DanmakuMode.Scroll, segment.items.first().mode)
        assertTrue(second is AppResult.Success)
        assertEquals(listOf(99L to 1), calls)
        assertEquals(2, repository.cachedItemCount(99L))
        assertNotNull(repository.cached(99L, 0))
    }

    @Test
    fun loadSegment_failureIsNotCached_andForceRefetches() = runTest {
        val dispatchers = testDispatchers()
        var calls = 0
        var fail = true
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to {
                    calls++
                    if (fail) {
                        AppResult.Failure(AppError.NetworkUnavailable)
                    } else {
                        AppResult.Success(encodeSegment(listOf(Triple(1L, 100, "ok"))))
                    }
                },
            ),
        )
        val repository = DanmakuRepository(api = api, scope = backgroundScope, dispatcherProvider = dispatchers)

        val failed = repository.loadSegment(7L, 0)
        assertTrue(failed is AppResult.Failure)
        assertNull(repository.cached(7L, 0))

        fail = false
        assertTrue(repository.loadSegment(7L, 0) is AppResult.Success)
        assertEquals(2, calls)

        assertTrue(repository.loadSegment(7L, 0) is AppResult.Success)
        assertEquals(2, calls)

        assertTrue(repository.loadSegment(7L, 0, force = true) is AppResult.Success)
        assertEquals(3, calls)
    }

    @Test
    fun cache_lruKeepsAtMostEightSegmentsPerCid() = runTest {
        val dispatchers = testDispatchers()
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val segIndex = args[1] as Int
                    AppResult.Success(encodeSegment(listOf(Triple(segIndex.toLong(), segIndex * 1000, "s$segIndex"))))
                },
            ),
        )
        val repository = DanmakuRepository(api = api, scope = backgroundScope, dispatcherProvider = dispatchers)

        for (index in 0..8) {
            assertTrue(repository.loadSegment(5L, index) is AppResult.Success)
        }
        advanceUntilIdle()

        assertEquals(8, repository.cachedSegments(5L).size)
        assertNull(repository.cached(5L, 0))
        assertNotNull(repository.cached(5L, 8))
        repository.clear(5L)
        assertTrue(repository.cachedSegments(5L).isEmpty())
    }

    @Test
    fun cache_expiresSegmentsAfterTtl_andRefetches() = runTest {
        val dispatchers = testDispatchers()
        var nowMs = 10_000L
        var calls = 0
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to {
                    calls++
                    AppResult.Success(
                        encodeSegment(listOf(Triple(calls.toLong(), 100, "v$calls"))),
                    )
                },
            ),
        )
        val repository = DanmakuRepository(
            api = api,
            scope = backgroundScope,
            dispatcherProvider = dispatchers,
            clockMs = { nowMs },
            segmentTtlMs = 500L,
        )

        assertTrue(repository.loadSegment(1L, 0) is AppResult.Success)
        assertEquals(1, calls)
        nowMs = 10_499L
        assertNotNull(repository.cached(1L, 0))
        assertTrue(repository.loadSegment(1L, 0) is AppResult.Success)
        assertEquals(1, calls)

        nowMs = 10_500L
        assertNull(repository.cached(1L, 0))
        val renewed = repository.loadSegment(1L, 0)
        assertTrue(renewed is AppResult.Success)
        assertEquals(2, calls)
        assertEquals(listOf("v2"), repository.cachedSegments(1L)[0]?.map { it.content })
    }

    @Test
    fun cache_evictsGlobalLeastRecentlyUsedBeyondTotalLimit() = runTest {
        val dispatchers = testDispatchers()
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val cid = args[0] as Long
                    val segIndex = args[1] as Int
                    AppResult.Success(
                        encodeSegment(listOf(Triple(cid * 100 + segIndex, 100, "c$cid-s$segIndex"))),
                    )
                },
            ),
        )
        val repository = DanmakuRepository(
            api = api,
            scope = backgroundScope,
            dispatcherProvider = dispatchers,
            maxTotalSegments = 4,
        )

        for (cid in 1L..4L) {
            assertTrue(repository.loadSegment(cid, 0) is AppResult.Success)
        }
        assertNotNull(repository.cached(1L, 0))
        assertTrue(repository.loadSegment(5L, 0) is AppResult.Success)

        assertNotNull(repository.cached(1L, 0))
        assertNull(repository.cached(2L, 0))
        assertNotNull(repository.cached(3L, 0))
        assertNotNull(repository.cached(4L, 0))
        assertNotNull(repository.cached(5L, 0))
        assertEquals(1, repository.cachedSegments(5L).size)
    }

    @Test
    fun loadSegment_coalescesConcurrentRequestsForSameKey() = runTest {
        val dispatchers = TestDispatcherProvider(StandardTestDispatcher(testScheduler))
        var calls = 0
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to {
                    calls++
                    AppResult.Success(encodeSegment(listOf(Triple(1L, 100, "shared"))))
                },
            ),
        )
        val repository = DanmakuRepository(
            api = api,
            scope = backgroundScope,
            dispatcherProvider = dispatchers,
        )

        val requests = (1..4).map {
            backgroundScope.async { repository.loadSegment(42L, 0) }
        }
        advanceUntilIdle()

        val results = requests.awaitAll()
        assertTrue(results.all { it is AppResult.Success })
        assertEquals(1, calls)
    }

    @Test
    fun prefetch_loadsNextSegmentOnlyNearSegmentEnd() = runTest {
        val dispatchers = testDispatchers()
        val requested = ArrayList<Int>()
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val segIndex = args[1] as Int
                    requested += segIndex
                    AppResult.Success(encodeSegment(emptyList()))
                },
            ),
        )
        val repository = DanmakuRepository(api = api, scope = backgroundScope, dispatcherProvider = dispatchers)

        repository.prefetch(cid = 1L, positionMs = 0L, durationMs = 1_200_000L)
        assertEquals(listOf(1), requested)

        repository.prefetch(cid = 1L, positionMs = 300_000L, durationMs = 1_200_000L)
        assertEquals(listOf(1, 2), requested)
    }

    @Test
    fun loadedProgressMs_onlyIncludesVisibleModes() = runTest {
        val dispatchers = testDispatchers()
        val bytes = ByteArrayOutputStream().apply {
            fun addEntry(id: Long, progress: Int, mode: Int) {
                val entry = ByteArrayOutputStream()
                writeField(entry, 1, id)
                writeField(entry, 2, progress.toLong())
                writeField(entry, 3, mode.toLong())
                writeStringField(entry, 7, "m$mode")
                val raw = entry.toByteArray()
                writeVarint(this, (1 shl 3) or 2)
                writeVarint(this, raw.size.toLong())
                write(raw)
            }
            addEntry(1L, 100, 1)
            addEntry(2L, 200, 4)
            addEntry(3L, 300, 5)
            addEntry(4L, 400, 6)
            addEntry(5L, 500, 7)
        }.toByteArray()
        val api = fakeBiliApi(mapOf("danmakuSegment" to { AppResult.Success(bytes) }))
        val repository = DanmakuRepository(api = api, scope = backgroundScope, dispatcherProvider = dispatchers)

        repository.loadSegment(3L, 0)

        assertEquals(listOf(100L, 200L, 300L, 400L), repository.loadedProgressMs(3L))
    }

    @Test
    fun `estimated byte limit evicts least recently used segments`() = runTest {
        val dispatchers = testDispatchers()
        val longContent = "a".repeat(1_000)
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val segIndex = args[1] as Int
                    AppResult.Success(encodeSegment(listOf(Triple(segIndex.toLong() + 1, 100, "$segIndex:$longContent"))))
                },
            ),
        )
        val repository = DanmakuRepository(
            api = api,
            scope = backgroundScope,
            dispatcherProvider = dispatchers,
            maxTotalBytes = 3_000L,
        )

        assertTrue(repository.loadSegment(7L, 0) is AppResult.Success)
        assertNotNull(repository.cached(7L, 0))
        assertTrue(repository.loadSegment(7L, 1) is AppResult.Success)

        // 单条约 2.2KB：两条超过 3000 字节，最旧的段 0 被淘汰。
        assertNull(repository.cached(7L, 0))
        assertNotNull(repository.cached(7L, 1))
        assertEquals(1, repository.cachedItemCount(7L))
    }

    @Test
    fun `total item limit evicts oldest segment across cids`() = runTest {
        val dispatchers = testDispatchers()
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val cid = args[0] as Long
                    AppResult.Success(encodeSegment(listOf(Triple(cid, 100, "item-$cid"))))
                },
            ),
        )
        val repository = DanmakuRepository(
            api = api,
            scope = backgroundScope,
            dispatcherProvider = dispatchers,
            maxTotalItems = 1,
        )

        assertTrue(repository.loadSegment(1L, 0) is AppResult.Success)
        assertTrue(repository.loadSegment(2L, 0) is AppResult.Success)

        assertNull(repository.cached(1L, 0))
        assertNotNull(repository.cached(2L, 0))
    }

    @Test
    fun cachedFlow_emitsCacheOnIoDispatcherAndPushesUpdatesForSameCid() = runTest {
        val recordingIo = RecordingDispatcher(StandardTestDispatcher(testScheduler))
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = recordingIo
            override val default: CoroutineDispatcher = StandardTestDispatcher(testScheduler)
        }
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val cid = args[0] as Long
                    val apiIndex = args[1] as Int
                    AppResult.Success(
                        encodeSegment(listOf(Triple(cid * 100 + apiIndex, 100, "c$cid-s$apiIndex"))),
                    )
                },
            ),
        )
        val repository = DanmakuRepository(api = api, scope = backgroundScope, dispatcherProvider = dispatchers)
        assertTrue(repository.loadSegment(1L, 0) is AppResult.Success)
        assertTrue(repository.loadSegment(2L, 0) is AppResult.Success)
        advanceUntilIdle()
        recordingIo.reset()

        val emissionsDeferred = async {
            repository.cachedFlow(1L).take(2).toList()
        }
        advanceUntilIdle()

        assertTrue(recordingIo.dispatchCount > 0)

        assertTrue(repository.loadSegment(1L, 1) is AppResult.Success)
        advanceUntilIdle()
        val emissions = emissionsDeferred.await()

        assertEquals(2, emissions.size)
        assertEquals(listOf("c1-s1"), emissions[0][0]?.map { it.content })
        val latest = emissions.last()
        assertEquals(setOf(0, 1), latest.keys)
        assertEquals(listOf("c1-s1"), latest[0]?.map { it.content })
        assertEquals(listOf("c1-s2"), latest[1]?.map { it.content })
    }

    @Test
    fun cachedSegments_ttlExpiryOnlyRemovesExpiredCidAndKeepsOtherCid() = runTest {
        val dispatchers = testDispatchers()
        var nowMs = 1_000L
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val cid = args[0] as Long
                    val apiIndex = args[1] as Int
                    AppResult.Success(
                        encodeSegment(listOf(Triple(cid * 100 + apiIndex, 100, "c$cid-s$apiIndex"))),
                    )
                },
            ),
        )
        val repository = DanmakuRepository(
            api = api,
            scope = backgroundScope,
            dispatcherProvider = dispatchers,
            clockMs = { nowMs },
            segmentTtlMs = 500L,
        )
        assertTrue(repository.loadSegment(1L, 0) is AppResult.Success)
        nowMs = 1_400L
        assertTrue(repository.loadSegment(2L, 0) is AppResult.Success)
        nowMs = 1_500L

        assertTrue(repository.cachedSegments(1L).isEmpty())
        assertNull(repository.cached(1L, 0))
        assertEquals(listOf("c2-s1"), repository.cachedSegments(2L)[0]?.map { it.content })
        assertEquals(1, repository.cachedItemCount(2L))

        nowMs = 1_900L
        assertTrue(repository.cachedSegments(2L).isEmpty())
    }

    @Test
    fun cache_perCidLruEvictsOldestOfThatCidWithoutTouchingOtherCid() = runTest {
        val dispatchers = testDispatchers()
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val cid = args[0] as Long
                    val apiIndex = args[1] as Int
                    AppResult.Success(
                        encodeSegment(listOf(Triple(cid * 100 + apiIndex, 100, "c$cid-s$apiIndex"))),
                    )
                },
            ),
        )
        val repository = DanmakuRepository(
            api = api,
            scope = backgroundScope,
            dispatcherProvider = dispatchers,
            maxSegmentsPerCid = 2,
            maxTotalSegments = 10,
        )
        assertTrue(repository.loadSegment(1L, 0) is AppResult.Success)
        assertTrue(repository.loadSegment(1L, 1) is AppResult.Success)
        assertTrue(repository.loadSegment(2L, 0) is AppResult.Success)
        assertNotNull(repository.cached(1L, 0))
        assertTrue(repository.loadSegment(1L, 2) is AppResult.Success)

        assertNull(repository.cached(1L, 1))
        assertNotNull(repository.cached(1L, 0))
        assertNotNull(repository.cached(1L, 2))
        assertNotNull(repository.cached(2L, 0))
        assertEquals(setOf(0, 2), repository.cachedSegments(1L).keys)
    }

    @Test
    fun cache_indexRemainsConsistentUnderConcurrentLoadsAndSnapshots() = runBlocking {
        val api = fakeBiliApi(
            mapOf(
                "danmakuSegment" to { args ->
                    val cid = args[0] as Long
                    val apiIndex = args[1] as Int
                    AppResult.Success(
                        encodeSegment(listOf(Triple(cid * 100 + apiIndex, 100, "c$cid-s$apiIndex"))),
                    )
                },
            ),
        )
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = Dispatchers.Default
            override val default: CoroutineDispatcher = Dispatchers.Default
        }
        val repository = DanmakuRepository(
            api = api,
            scope = this,
            dispatcherProvider = dispatchers,
            maxSegmentsPerCid = 4,
            maxTotalSegments = 12,
        )
        val jobs = (1..16).map { cidValue ->
            launch(Dispatchers.Default) {
                val cid = cidValue.toLong()
                for (segmentIndex in 0..5) {
                    require(repository.loadSegment(cid, segmentIndex) is AppResult.Success)
                    repository.cachedSegments(cid)
                    repository.loadedProgressMs(cid)
                    repository.cachedItemCount(cid)
                    repository.cached(cid, segmentIndex)
                }
            }
        }
        jobs.forEach { it.join() }

        var total = 0
        for (cid in 1L..16L) {
            val segments = repository.cachedSegments(cid)
            assertTrue(segments.size <= 4)
            total += segments.size
            assertEquals(segments.values.sumOf { it.size }, repository.cachedItemCount(cid))
        }
        assertTrue(total <= 12)
    }
}

private class RecordingDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
    var dispatchCount: Int = 0
        private set

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        dispatchCount++
        delegate.dispatch(context, block)
    }

    fun reset() {
        dispatchCount = 0
    }
}
