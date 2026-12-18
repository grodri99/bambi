package bambi.desktop.player

import com.shieldstream.tv.domain.SkipSegments
import com.shieldstream.tv.domain.TimeRange
import kotlin.test.*

class SegmentRulesTest {
    private val min = 60_000L

    @Test fun without_credits_data_card_shows_in_last_percent_with_20s_minimum() {
        val plan = SegmentRules.nextUpPlan(SkipSegments.NONE, 40 * min)
        assertEquals(40 * min - 24_000, plan.cardFromMs) // 1 % de 40 min = 24 s > 20 s
        assertEquals(40 * min, plan.autoAtMs)
        assertEquals(60 * min - 36_000, SegmentRules.nextUpPlan(SkipSegments.NONE, 60 * min).cardFromMs)
        assertEquals(10 * min - 20_000, SegmentRules.nextUpPlan(SkipSegments.NONE, 10 * min).cardFromMs) // 1 % = 6 s → 20 s
    }

    @Test fun outro_close_to_the_end_counts_down_ten_seconds() {
        val s = SkipSegments(outro = TimeRange(2_000_000, 2_400_000))
        val plan = SegmentRules.nextUpPlan(s, 2_410_000)
        assertEquals(2_000_000, plan.cardFromMs)
        assertEquals(2_010_000, plan.autoAtMs)
    }

    @Test fun outro_far_from_the_end_waits_for_the_end() {
        val s = SkipSegments(outro = TimeRange(1_000_000, 1_200_000))
        assertEquals(2_400_000, SegmentRules.nextUpPlan(s, 2_400_000).autoAtMs)
    }

    @Test fun only_long_videos_get_a_card() {
        assertFalse(SegmentRules.canShowNextUp(5 * min))
        assertTrue(SegmentRules.canShowNextUp(5 * min + 1))
    }

    @Test fun error_slate_is_short_and_claims_big_size() {
        assertTrue(SegmentRules.isErrorSlate(3 * min, 150_000_000))
        assertFalse(SegmentRules.isErrorSlate(4 * min, 150_000_000))
        assertFalse(SegmentRules.isErrorSlate(3 * min, 149_999_999))
    }

    @Test fun spanish_matches_es_es_dash_and_spa() {
        listOf("es", "ES", "es-ES", "es-419", "spa").forEach { assertTrue(SegmentRules.isSpanish(it), it) }
        listOf("en", "esp", "eng", null, "und").forEach { assertFalse(SegmentRules.isSpanish(it), it.toString()) }
    }
}
