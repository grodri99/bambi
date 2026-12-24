package com.shieldstream.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechDetectorTest {
    private fun flags(speech: List<LongRange>, totalMs: Long) = BooleanArray((totalMs / 20).toInt()) { i -> speech.any { i * 20L in it } }

    @Test
    fun `speech runs come out at their times`() {
        val speech = listOf(1_000L until 2_500L, 4_000L until 5_000L)
        assertEquals(
            listOf(SubInterval(11_000, 12_500), SubInterval(14_000, 15_000)),
            SpeechDetector.segments(10_000, 20, flags(speech, 8_000)),
        )
    }

    @Test
    fun `short pauses are merged and short blips dropped`() {
        val speech = listOf(1_000L until 2_000L, 2_160L until 3_000L, 6_000L until 6_100L)
        assertEquals(listOf(SubInterval(1_000, 3_000)), SpeechDetector.segments(0, 20, flags(speech, 10_000)))
    }

    @Test
    fun `collector resamples to 16 kHz frames and uses the centre channel in 5_1`() {
        val seen = ArrayList<Int>()
        val collector = VoiceActivityCollector({ frame -> seen += frame.maxOf { it.toInt() }; true })
        // 100 ms de 5.1 a 48 kHz: solo suena el central → 5 tramos de 20 ms con su valor.
        collector.add(ShortArray(4_800 * 6) { i -> if (i % 6 == 2) 1000 else 0 }, channels = 6, sampleRate = 48_000, timeMs = 500)
        assertEquals(5, collector.flags().size)
        assertEquals(listOf(1000, 1000, 1000, 1000, 1000), seen)
        assertEquals(500L, collector.startMs)
        assertEquals(600L, collector.endMs)
    }
}
