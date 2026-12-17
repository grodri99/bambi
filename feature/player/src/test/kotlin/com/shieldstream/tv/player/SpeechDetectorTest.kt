package com.shieldstream.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechDetectorTest {
    /** 20 ms por tramo: ruido a 30 dB y frases a 60 dB. */
    private fun energies(speech: List<LongRange>, totalMs: Long): FloatArray =
        FloatArray((totalMs / 20).toInt()) { i ->
            val t = i * 20L
            if (speech.any { t in it }) 60f else 30f
        }

    @Test
    fun `speech segments come out at their times`() {
        val speech = listOf(1_000L until 2_500L, 4_000L until 5_000L, 7_000L until 9_000L)
        val segments = SpeechDetector.detect(10_000, 20, energies(speech, 12_000))
        assertEquals(3, segments.size)
        assertEquals(SubInterval(11_000, 12_500), segments[0])
        assertEquals(SubInterval(17_000, 19_000), segments[2])
    }

    @Test
    fun `short pauses are merged and short noises dropped`() {
        val speech = listOf(1_000L until 2_000L, 2_200L until 3_000L, 6_000L until 6_100L)
        val segments = SpeechDetector.detect(0, 20, energies(speech, 10_000))
        assertEquals(listOf(SubInterval(1_000, 3_000)), segments)
    }

    @Test
    fun `stereo energy is the mix and 5_1 uses the centre channel`() {
        val stereo = SpeechEnergies(20)
        stereo.add(ShortArray(48_000 * 2 / 50) { 1000 }, channels = 2, sampleRate = 48_000, timeMs = 0)
        assertEquals(1, stereo.values().size)
        assertTrue(stereo.values()[0] in 59f..61f)
        val surround = SpeechEnergies(20)
        // Solo suena el canal central (índice 2): la energía es la suya.
        surround.add(ShortArray(48_000 * 6 / 50) { i -> if (i % 6 == 2) 1000 else 0 }, channels = 6, sampleRate = 48_000, timeMs = 0)
        assertTrue(surround.values()[0] in 59f..61f)
    }
}
