package com.shieldstream.tv.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

@OptIn(UnstableApi::class)
class SubtitleSyncTest {

    @Test
    fun `align finds timing corrections in both directions`() {
        val reference = cues(40)

        for (externalShift in listOf(5_000L, -4_000L)) {
            val external = reference.map { it.shift(externalShift) }
            val result = SubtitleSync.align(reference, listOf(SubInterval(0, 180_000)), external)
                ?: error("Expected an alignment for shift $externalShift")

            assertEquals(1.0, result.timing.scale, 0.0)
            assertEquals(-externalShift, result.timing.offsetMs)
            assertTrue("Expected a strong match for shift $externalShift: $result", result.strong)
        }
    }

    @Test
    fun `align detects frame rate scaling`() {
        val reference = cues(40)
        val externalScale = 23.976 / 25.0
        val expectedCorrection = 25.0 / 23.976
        val external = reference.map { it.scale(externalScale) }

        val result = SubtitleSync.align(reference, listOf(SubInterval(0, 180_000)), external)
            ?: error("Expected a frame-rate alignment")

        assertEquals(expectedCorrection, result.timing.scale, 0.0001)
        assertTrue("Coarse offset was ${result.timing.offsetMs}", abs(result.timing.offsetMs) <= 20)
        assertTrue("Expected a strong frame-rate match: $result", result.strong)
    }

    @Test
    fun `high correlation constant rate match accepts a small peak ratio margin`() {
        val result = SyncResult(
            timing = SubtitleTiming(-14_100, 1.0),
            correlation = 0.6376586f,
            ratio = 1.4869413f,
            referenceCues = 40,
        )
        assertTrue(result.strong)
    }

    @Test
    fun `near zero offset with high correlation is accepted`() {
        val result = SyncResult(
            timing = SubtitleTiming(-220, 1.0),
            correlation = 0.66814303f,
            ratio = 1.3648326f,
            referenceCues = 11,
        )
        assertTrue(result.strong)
    }

    @Test
    fun `high correlation frame rate match does not require a large peak ratio`() {
        val result = SyncResult(
            timing = SubtitleTiming(4_900, 25.0 / 23.976),
            correlation = 0.778573f,
            ratio = 1.1044441f,
            referenceCues = 40,
        )
        assertTrue(result.strong)
    }

    @Test
    fun `long sample with high correlation is accepted with a smaller peak ratio`() {
        // Better Call Saul 1x01 con el subtítulo 720p HDTV de KILLERS: segunda lectura de 47 frases.
        val long = SyncResult(SubtitleTiming(3_930), correlation = 0.8037824f, ratio = 1.223985f, referenceCues = 47)
        assertTrue(long.strong)
        // La misma correlación con una muestra corta sigue necesitando más margen.
        assertFalse(long.copy(referenceCues = 20).strong)
        assertFalse(long.copy(ratio = 1.1f).strong)
    }

    @Test
    fun `audio alignment finds the offset and rejects far away matches`() {
        // Frases irregulares durante 150 s; la voz va 5 s más tarde que el subtítulo.
        val random = java.util.Random(7)
        var t = 1_000L
        val external = ArrayList<SubInterval>()
        while (t < 300_000) {
            val length = 800L + random.nextInt(3_000)
            external += SubInterval(t, t + length)
            t += length + 400 + random.nextInt(4_000)
        }
        val window = SubInterval(100_000, 250_000)
        val speech = external.map { SubInterval(it.startMs + 5_000, it.endMs + 5_000 - 300) }
            .filter { it.startMs >= window.startMs && it.endMs <= window.endMs }
        val result = SubtitleSync.alignAudio(speech, window, external)
        assertTrue("Expected an audio match: $result", result != null && abs(result.timing.offsetMs - 5_000) <= 300)
        // Más allá de ±60 s no se busca.
        val far = external.map { SubInterval(it.startMs + 90_000, it.endMs + 90_000) }
            .filter { it.startMs >= window.startMs && it.endMs <= window.endMs }
        assertNull(SubtitleSync.alignAudio(far, window, external))
    }

    @Test
    fun `audio alignment uses the clear pieces when music fills the rest`() {
        val random = java.util.Random(11)
        var t = 1_000L
        val external = ArrayList<SubInterval>()
        while (t < 400_000) {
            val length = 800L + random.nextInt(3_000)
            external += SubInterval(t, t + length)
            t += length + 400 + random.nextInt(4_000)
        }
        val window = SubInterval(0, 300_000)
        // Primeros 150 s: diálogo (2 s más tarde que el subtítulo). Después, música que el detector toma por voz.
        val dialogue = external.map { SubInterval(it.startMs + 2_000, it.endMs + 2_000) }.filter { it.endMs <= 150_000 }
        val music = (150_000L until 300_000L step 8_200L).map { SubInterval(it, minOf(it + 8_000, 300_000)) }
        val result = SubtitleSync.alignAudio(dialogue + music, window, external)
        assertTrue("Expected an audio match: $result", result != null && abs(result.timing.offsetMs - 2_000) <= 300)
    }

    @Test
    fun `align rejects insufficient references and playback windows`() {
        val references = cues(12)
        val longWindow = listOf(SubInterval(0, 60_000))

        assertNull(SubtitleSync.align(references.take(9), longWindow, references))
        assertNull(SubtitleSync.align(references, listOf(SubInterval(0, 19_999)), references))
        assertNull(SubtitleSync.align(references, longWindow, emptyList()))
    }

    @Test
    fun `align stops when cancelled`() {
        val references = cues(40)
        assertNull(
            SubtitleSync.align(
                references,
                listOf(SubInterval(0, 180_000)),
                references,
                isActive = { false },
            ),
        )
    }

    @Test
    fun `plausible matches require agreement in both windows`() {
        val candidate = SyncResult(SubtitleTiming(-410), 0.30f, 2.2f, 40)
        val agreeing = SyncResult(SubtitleTiming(-450), 0.28f, 2.1f, 20)
        val disagreeing = SyncResult(SubtitleTiming(2_000), 0.28f, 2.1f, 20)

        assertTrue(confirmedByWindows(candidate, agreeing, agreeing))
        assertFalse(confirmedByWindows(candidate, agreeing, disagreeing))
        assertFalse(confirmedByWindows(candidate, agreeing, null))
    }

    @Test
    fun `strong matches do not require a second confirmation`() {
        val strong = SyncResult(SubtitleTiming(-410), 0.80f, 2.2f, 40)
        assertTrue(confirmedByWindows(strong, null, null))
    }

    @Test
    fun `segmentAt respects cue boundaries and gaps`() {
        val segments = listOf(
            segment(startMs = 1_000, durationMs = 2_000),
            segment(startMs = 5_000, durationMs = 2_000),
        )

        assertEquals(-1, SubtitleSync.segmentAt(segments, 999_000))
        assertEquals(0, SubtitleSync.segmentAt(segments, 1_000_000))
        assertEquals(0, SubtitleSync.segmentAt(segments, 2_999_999))
        assertEquals(-1, SubtitleSync.segmentAt(segments, 3_000_000))
        assertEquals(-1, SubtitleSync.segmentAt(segments, 4_999_999))
        assertEquals(1, SubtitleSync.segmentAt(segments, 5_000_000))
        assertEquals(1, SubtitleSync.segmentAt(segments, 6_999_999))
        assertEquals(-1, SubtitleSync.segmentAt(segments, 7_000_000))
    }

    @Test
    fun `intervalsOf merges adjacent cues and infers missing durations`() {
        val segments = listOf(
            segment(startMs = 0, durationMs = 1_000),
            segment(startMs = 1_000, durationMs = 1_000),
            segment(startMs = 3_000, durationMs = C.TIME_UNSET),
            segment(startMs = 4_000, durationMs = 1_000),
        )

        assertEquals(
            listOf(SubInterval(0, 2_000), SubInterval(3_000, 5_000)),
            SubtitleSync.intervalsOf(segments),
        )
    }

    private fun cues(count: Int): List<SubInterval> {
        val result = mutableListOf<SubInterval>()
        var start = 0L
        for (index in 0 until count) {
            val duration = 300L + (index * 104_729L % 800L)
            result += SubInterval(start, start + duration)
            start += 1_200L + (index * 7_919L % 2_500L)
        }
        return result
    }

    private fun SubInterval.shift(offsetMs: Long) = SubInterval(startMs + offsetMs, endMs + offsetMs)

    private fun SubInterval.scale(scale: Double) = SubInterval(
        (startMs * scale).toLong(),
        (endMs * scale).toLong(),
    )

    private fun segment(startMs: Long, durationMs: Long) = CuesWithTiming(
        listOf(Cue.Builder().setText("cue").build()),
        startMs * 1_000,
        if (durationMs == C.TIME_UNSET) C.TIME_UNSET else durationMs * 1_000,
    )
}
