package app.bilume.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimelineMarkTest {

    @Test
    fun `sponsorblock parser filters by bvid action type category and uuid`() {
        val json = """
            [
              {
                "videoID": "BV1xx411c7mD",
                "segments": [
                  {"UUID":"u1","actionType":"skip","category":"sponsor","description":"赞助","segment":[10.0,25.5],"cid":1},
                  {"UUID":"u2","actionType":"skip","category":"selfpromo","description":"","segment":[30,40]},
                  {"UUID":"u3","actionType":"skip","category":"intro","description":"片头","segment":[0,5]},
                  {"UUID":"u4","actionType":"skip","category":"outro","description":"片尾","segment":[95,130]},
                  {"UUID":"u5","actionType":"skip","category":"filler","description":"水","segment":[-2,3]},
                  {"UUID":"u6","actionType":"skip","category":"interaction","description":"三连","segment":[50,55]},
                  {"UUID":"u7","actionType":"skip","category":"preview","description":"预告","segment":[60,65]},
                  {"UUID":"u8","actionType":"skip","category":"unknown_cat","description":"未知","segment":[70,75]},
                  {"UUID":"u9","actionType":"poi","category":"poi_highlight","description":"高能","segment":[20.5,20.5]},
                  {"UUID":"u10","actionType":"poi","category":"sponsor","description":"POI 广告点","segment":[45,45]},
                  {"UUID":"u11","actionType":"mute","category":"sponsor","description":"静音","segment":[10,15]},
                  {"UUID":"u12","actionType":"full","category":"sponsor","description":"整段","segment":[10,15]},
                  {"UUID":"u1","actionType":"skip","category":"sponsor","description":"重复 UUID","segment":[10,25.5]},
                  {"UUID":"u13","actionType":"skip","category":"sponsor","description":"倒置","segment":[40,30]},
                  {"UUID":"u14","actionType":"skip","category":"sponsor","description":"越界","segment":[200,300]},
                  {"UUID":"u15","actionType":"skip","category":"sponsor","description":"负区间","segment":[-10,-1]}
                ]
              },
              {
                "videoID": "BV1other",
                "segments": [
                  {"UUID":"x1","actionType":"skip","category":"sponsor","description":"别的视频","segment":[1,2]}
                ]
              }
            ]
        """.trimIndent()

        val marks = SponsorBlockParser.parse(json, bvid = "BV1xx411c7mD", durationMs = 100_000L)

        assertEquals(
            listOf(
                TimelineMark(0L, 3_000L, TimelineMarkKind.Filler, "水", TimelineMarkSource.SponsorBlock),
                TimelineMark(0L, 5_000L, TimelineMarkKind.Intro, "片头", TimelineMarkSource.SponsorBlock),
                TimelineMark(10_000L, 25_500L, TimelineMarkKind.Sponsor, "赞助", TimelineMarkSource.SponsorBlock),
                TimelineMark(20_500L, 20_500L, TimelineMarkKind.HighEnergy, "高能", TimelineMarkSource.SponsorBlock),
                TimelineMark(30_000L, 40_000L, TimelineMarkKind.SelfPromo, "selfpromo", TimelineMarkSource.SponsorBlock),
                TimelineMark(45_000L, 45_000L, TimelineMarkKind.Sponsor, "POI 广告点", TimelineMarkSource.SponsorBlock),
                TimelineMark(50_000L, 55_000L, TimelineMarkKind.Interaction, "三连", TimelineMarkSource.SponsorBlock),
                TimelineMark(60_000L, 65_000L, TimelineMarkKind.Preview, "预告", TimelineMarkSource.SponsorBlock),
                TimelineMark(70_000L, 75_000L, TimelineMarkKind.Other, "未知", TimelineMarkSource.SponsorBlock),
                TimelineMark(95_000L, 100_000L, TimelineMarkKind.Outro, "片尾", TimelineMarkSource.SponsorBlock),
            ),
            marks,
        )
    }

    @Test
    fun `sponsorblock parser silently degrades on invalid or empty response`() {
        assertTrue(SponsorBlockParser.parse("", "BV1", 10_000L).isEmpty())
        assertTrue(SponsorBlockParser.parse("not-json", "BV1", 10_000L).isEmpty())
        assertTrue(SponsorBlockParser.parse("[]", "BV1", 10_000L).isEmpty())
        assertTrue(SponsorBlockParser.parse("[{\"videoID\":\"BV2\",\"segments\":[]}]", "BV1", 10_000L).isEmpty())
    }

    @Test
    fun `view points parser converts seconds to ms and clips to duration`() {
        val json = """
            [
              {"type":1,"from":0,"to":12.5,"content":"开场"},
              {"from":12.5,"to":40,"content":"正片"},
              {"from":40,"to":30,"content":"倒置"},
              {"from":90,"to":120,"content":"结尾"},
              {"from":20,"to":25}
            ]
        """.trimIndent()

        val marks = ViewPointsParser.parse(json, durationMs = 100_000L)

        assertEquals(
            listOf(
                TimelineMark(0L, 12_500L, TimelineMarkKind.Chapter, "开场", TimelineMarkSource.ViewPoints),
                TimelineMark(12_500L, 40_000L, TimelineMarkKind.Chapter, "正片", TimelineMarkSource.ViewPoints),
                TimelineMark(20_000L, 25_000L, TimelineMarkKind.Chapter, "", TimelineMarkSource.ViewPoints),
                TimelineMark(90_000L, 100_000L, TimelineMarkKind.Chapter, "结尾", TimelineMarkSource.ViewPoints),
            ),
            marks,
        )
        assertTrue(ViewPointsParser.parse("[]", 100_000L).isEmpty())
        assertTrue(ViewPointsParser.parse("", 100_000L).isEmpty())
        assertTrue(ViewPointsParser.parse("oops", 100_000L).isEmpty())
    }

    @Test
    fun `local danmaku density merges adjacent buckets with max 6 threshold`() {
        // 30s = 6 buckets; bucket 0 has 10, bucket 1 has 8 -> total 18, mean 3, threshold max(6, 6) = 6.
        val progress = List(10) { 100L + it } + List(8) { 5_000L + it }

        val marks = LocalDanmakuDensity.compute(progress, durationMs = 30_000L)

        assertEquals(
            listOf(
                TimelineMark(0L, 10_000L, TimelineMarkKind.HighEnergy, "弹幕高能", TimelineMarkSource.LocalDanmaku),
            ),
            marks,
        )
    }

    @Test
    fun `local danmaku threshold is max of 6 and ceil of mean times 2`() {
        val config = LocalDanmakuDensityConfig()
        assertEquals(6, LocalDanmakuDensity.thresholdFor(1.0, config))
        assertEquals(6, LocalDanmakuDensity.thresholdFor(3.0, config))
        assertEquals(17, LocalDanmakuDensity.thresholdFor(8.3, config))
        assertEquals(19, LocalDanmakuDensity.thresholdFor(9.5, config))
        assertEquals(20, LocalDanmakuDensity.thresholdFor(10.0, config))

        // 10 buckets, bucket 0 has 20, buckets 1..9 have 7 each: total 83, mean 8.3, threshold 17.
        val progress = List(20) { 10L } + List(9) { bucket -> List(7) { bucket * 5_000L + 100L + it } }.flatten()

        val marks = LocalDanmakuDensity.compute(progress, durationMs = 50_000L)

        assertEquals(
            listOf(TimelineMark(0L, 5_000L, TimelineMarkKind.HighEnergy, "弹幕高能", TimelineMarkSource.LocalDanmaku)),
            marks,
        )
    }

    @Test
    fun `local danmaku density keeps at most eight intervals ordered by peak then time`() {
        // 200s = 40 buckets; 10 isolated buckets get counts 11..20, remaining 30 buckets are empty.
        // total 155, mean 3.875, threshold max(6, ceil(7.75)) = 8 -> all ten qualify.
        val progress = (0 until 10).flatMap { index ->
            val bucket = index * 4
            List(11 + index) { bucket * 5_000L + 100L + it }
        }

        val marks = LocalDanmakuDensity.compute(progress, durationMs = 200_000L)

        // Peaks 20..13 (indices 9..2) survive, then sorted by start time.
        assertEquals(8, marks.size)
        assertEquals(
            listOf(40_000L, 60_000L, 80_000L, 100_000L, 120_000L, 140_000L, 160_000L, 180_000L),
            marks.map { it.startMs },
        )
        assertTrue(marks.all { it.endMs - it.startMs == 5_000L })
        assertTrue(marks.all { it.kind == TimelineMarkKind.HighEnergy && it.source == TimelineMarkSource.LocalDanmaku })
    }

    @Test
    fun `local danmaku density handles empty and out of range input`() {
        assertTrue(LocalDanmakuDensity.compute(emptyList(), 30_000L).isEmpty())
        assertTrue(LocalDanmakuDensity.compute(listOf(-5L), 30_000L).isEmpty())
        assertTrue(LocalDanmakuDensity.compute(listOf(500_000L), 30_000L).isEmpty())
    }

    @Test
    fun `merger drops invalid keeps different kinds and applies source priority`() {
        val sponsor = listOf(
            TimelineMark(10_000L, 20_000L, TimelineMarkKind.SelfPromo, "sb", TimelineMarkSource.SponsorBlock),
            TimelineMark(-1L, 5_000L, TimelineMarkKind.Sponsor, "bad", TimelineMarkSource.SponsorBlock),
            TimelineMark(5_000L, 4_000L, TimelineMarkKind.Sponsor, "reversed", TimelineMarkSource.SponsorBlock),
            TimelineMark(60_000L, 60_000L, TimelineMarkKind.HighEnergy, "poi", TimelineMarkSource.SponsorBlock),
        )
        val viewPoints = listOf(
            TimelineMark(14_000L, 24_000L, TimelineMarkKind.SelfPromo, "vp-overlap", TimelineMarkSource.ViewPoints),
            TimelineMark(10_000L, 20_000L, TimelineMarkKind.Chapter, "chapter", TimelineMarkSource.ViewPoints),
        )
        val local = listOf(
            TimelineMark(10_500L, 20_500L, TimelineMarkKind.SelfPromo, "local", TimelineMarkSource.LocalDanmaku),
        )
        val custom = listOf(
            TimelineMark(10_000L, 20_000L, TimelineMarkKind.SelfPromo, "custom", TimelineMarkSource.Custom),
            TimelineMark(30_000L, 31_000L, TimelineMarkKind.Other, "custom-other", TimelineMarkSource.Custom),
        )

        val merged = TimelineMarkMerger.merge(listOf(sponsor, viewPoints, local, custom))

        assertEquals(
            listOf(
                TimelineMark(10_000L, 20_000L, TimelineMarkKind.SelfPromo, "sb", TimelineMarkSource.SponsorBlock),
                TimelineMark(10_000L, 20_000L, TimelineMarkKind.Chapter, "chapter", TimelineMarkSource.ViewPoints),
                TimelineMark(30_000L, 31_000L, TimelineMarkKind.Other, "custom-other", TimelineMarkSource.Custom),
                TimelineMark(60_000L, 60_000L, TimelineMarkKind.HighEnergy, "poi", TimelineMarkSource.SponsorBlock),
            ),
            merged,
        )
    }

    @Test
    fun `merger replaces lower priority mark when higher priority overlaps or starts within one second`() {
        val local = listOf(
            TimelineMark(10_000L, 20_000L, TimelineMarkKind.HighEnergy, "local", TimelineMarkSource.LocalDanmaku),
            TimelineMark(40_000L, 41_000L, TimelineMarkKind.Other, "local-point", TimelineMarkSource.LocalDanmaku),
        )
        val sponsor = listOf(
            TimelineMark(10_500L, 20_500L, TimelineMarkKind.HighEnergy, "sponsor", TimelineMarkSource.SponsorBlock),
            TimelineMark(41_000L, 42_000L, TimelineMarkKind.Other, "sponsor-point", TimelineMarkSource.SponsorBlock),
        )

        val merged = TimelineMarkMerger.merge(local, sponsor)

        assertEquals(
            listOf(
                TimelineMark(10_500L, 20_500L, TimelineMarkKind.HighEnergy, "sponsor", TimelineMarkSource.SponsorBlock),
                TimelineMark(41_000L, 42_000L, TimelineMarkKind.Other, "sponsor-point", TimelineMarkSource.SponsorBlock),
            ),
            merged,
        )
    }

    @Test
    fun `merger keeps marks whose start differs by more than one second and caps at 64`() {
        val boundary = listOf(
            TimelineMark(1_000L, 1_050L, TimelineMarkKind.Other, "a", TimelineMarkSource.Custom),
            TimelineMark(2_001L, 2_051L, TimelineMarkKind.Other, "b", TimelineMarkSource.Custom),
        )
        assertEquals(2, TimelineMarkMerger.merge(boundary).size)

        val many = (0 until 70).map { index ->
            TimelineMark(index * 2_000L, index * 2_000L + 100L, TimelineMarkKind.Other, "m$index", TimelineMarkSource.Custom)
        }
        val merged = TimelineMarkMerger.merge(many)
        assertEquals(TimelineMarkMerger.MAX_MARKS, merged.size)
        assertEquals(63 * 2_000L, merged.last().startMs)
    }

    @Test
    fun `assembler computes local density only when no remote high energy exists`() {
        val denseProgress = List(10) { 100L + it } + List(8) { 5_000L + it }
        val sponsorHighEnergy = listOf(
            TimelineMark(20_000L, 20_000L, TimelineMarkKind.HighEnergy, "高能", TimelineMarkSource.SponsorBlock),
        )

        val withRemote = TimelineMarkAssembler.assemble(
            sponsorMarks = sponsorHighEnergy,
            danmakuProgressMs = denseProgress,
            durationMs = 30_000L,
        )
        assertTrue(withRemote.none { it.source == TimelineMarkSource.LocalDanmaku })
        assertTrue(withRemote.any { it.source == TimelineMarkSource.SponsorBlock && it.kind == TimelineMarkKind.HighEnergy })

        val withoutRemote = TimelineMarkAssembler.assemble(
            sponsorMarks = emptyList(),
            viewPoints = emptyList(),
            danmakuProgressMs = denseProgress,
            durationMs = 30_000L,
        )
        assertEquals(
            listOf(TimelineMark(0L, 10_000L, TimelineMarkKind.HighEnergy, "弹幕高能", TimelineMarkSource.LocalDanmaku)),
            withoutRemote,
        )
    }

    @Test
    fun `auto skip is disabled by default and only considers sponsorblock skip kinds`() {
        val sponsorRange = TimelineMark(10_000L, 20_000L, TimelineMarkKind.Sponsor, "s", TimelineMarkSource.SponsorBlock)
        val state = AutoSkipState()

        assertNull(
            AutoSkipPolicy.decide(
                positionMs = 12_000L,
                marks = listOf(sponsorRange),
                enabledKinds = emptySet(),
                state = state,
                nowMs = 1_000L,
            ),
        )

        // HighEnergy / Chapter / LocalDanmaku / Custom / Other never auto skip.
        val neverSkip = listOf(
            TimelineMark(10_000L, 20_000L, TimelineMarkKind.HighEnergy, "h", TimelineMarkSource.SponsorBlock),
            TimelineMark(10_000L, 20_000L, TimelineMarkKind.Chapter, "c", TimelineMarkSource.ViewPoints),
            TimelineMark(10_000L, 20_000L, TimelineMarkKind.Sponsor, "l", TimelineMarkSource.LocalDanmaku),
            TimelineMark(10_000L, 20_000L, TimelineMarkKind.Sponsor, "u", TimelineMarkSource.Custom),
            TimelineMark(10_000L, 20_000L, TimelineMarkKind.Other, "o", TimelineMarkSource.SponsorBlock),
        )
        assertNull(
            AutoSkipPolicy.decide(
                positionMs = 12_000L,
                marks = neverSkip,
                enabledKinds = AutoSkipPolicy.ELIGIBLE_KINDS + TimelineMarkKind.HighEnergy + TimelineMarkKind.Chapter + TimelineMarkKind.Other,
                state = state,
                nowMs = 1_000L,
            ),
        )
    }

    @Test
    fun `auto skip fires once per mark and enforces three second protection window`() {
        val first = TimelineMark(10_000L, 20_000L, TimelineMarkKind.Sponsor, "first", TimelineMarkSource.SponsorBlock)
        val second = TimelineMark(21_000L, 30_000L, TimelineMarkKind.Intro, "second", TimelineMarkSource.SponsorBlock)
        val marks = listOf(first, second)
        val enabled = setOf(TimelineMarkKind.Sponsor, TimelineMarkKind.Intro)

        // Outside range does not trigger.
        assertNull(AutoSkipPolicy.decide(9_999L, marks, enabled, AutoSkipState(), nowMs = 0L))

        val decision = AutoSkipPolicy.decide(10_000L, marks, enabled, AutoSkipState(), nowMs = 1_000L)
        assertNotNull(decision)
        assertEquals(first, decision.mark)
        assertEquals(20_000L, decision.targetPositionMs)

        // Same mark is never triggered twice, even after the protection window.
        assertNull(AutoSkipPolicy.decide(12_000L, marks, enabled, decision.nextState, nowMs = 10_000L))

        // Another mark entering range within 3s of the last skip is protected.
        assertNull(AutoSkipPolicy.decide(21_000L, marks, enabled, decision.nextState, nowMs = 3_999L))

        // After 3s protection, the second mark triggers.
        val secondDecision = AutoSkipPolicy.decide(21_000L, marks, enabled, decision.nextState, nowMs = 4_000L)
        assertNotNull(secondDecision)
        assertEquals(second, secondDecision.mark)
        assertEquals(30_000L, secondDecision.targetPositionMs)
        assertTrue(AutoSkipPolicy.keyOf(first) in secondDecision.nextState.skipped)
        assertTrue(AutoSkipPolicy.keyOf(second) in secondDecision.nextState.skipped)
        assertEquals(4_000L, secondDecision.nextState.lastSkipAtMs)

        // Fresh playback state (reload) resets skipped marks.
        assertNotNull(AutoSkipPolicy.decide(10_000L, marks, enabled, AutoSkipState(), nowMs = 0L))
    }

    @Test
    fun `auto skip does not trigger for non sponsorblock eligible kind or at range end`() {
        val customSponsor = TimelineMark(10_000L, 20_000L, TimelineMarkKind.Sponsor, "c", TimelineMarkSource.Custom)
        val sponsor = TimelineMark(10_000L, 20_000L, TimelineMarkKind.Sponsor, "s", TimelineMarkSource.SponsorBlock)
        val enabled = setOf(TimelineMarkKind.Sponsor)

        assertNull(AutoSkipPolicy.decide(12_000L, listOf(customSponsor), enabled, AutoSkipState(), nowMs = 0L))
        assertFalse(AutoSkipPolicy.isEligible(customSponsor))
        assertTrue(AutoSkipPolicy.isEligible(sponsor))
        assertNull(AutoSkipPolicy.decide(20_000L, listOf(sponsor), enabled, AutoSkipState(), nowMs = 0L))
    }
}
