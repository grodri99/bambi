package com.shieldstream.tv.player

import com.shieldstream.tv.domain.SkipSegments
import com.shieldstream.tv.domain.TimeRange
import com.shieldstream.tv.media.mkv.MediaChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterSegmentsTest {
    @Test fun `intro y creditos por el nombre`() {
        val segments = ChapterSegments.from(
            listOf(MediaChapter(0, "Prologue"), MediaChapter(60_000, "Opening"), MediaChapter(150_000, "Part A"), MediaChapter(1_300_000, "Ending"), MediaChapter(1_390_000, "Preview")),
        )
        assertEquals(TimeRange(60_000, 150_000), segments.intro)
        assertEquals(TimeRange(1_300_000, 1_390_000), segments.outro)
        assertNull(segments.recap)
    }

    @Test fun `una intro imposible no se salta y IntroDB manda`() {
        assertNull(ChapterSegments.from(listOf(MediaChapter(0, "Intro"), MediaChapter(900_000, "2"))).intro)
        val db = SkipSegments(intro = TimeRange(1, 2))
        assertEquals(TimeRange(1, 2), ChapterSegments.merge(db, SkipSegments(intro = TimeRange(5, 6))).intro)
    }

    @Test fun `subtitulos mas oscuros en HDR`() {
        assertEquals(0xFF7F7F7F.toInt(), dimmed(0xFFFFFFFF.toInt(), 50))
        assertEquals(0xFFFFF200.toInt(), dimmed(0xFFFFF200.toInt(), 100))
    }
}
