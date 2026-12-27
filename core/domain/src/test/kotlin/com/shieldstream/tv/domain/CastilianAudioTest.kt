package com.shieldstream.tv.domain

import com.shieldstream.tv.domain.CastilianAudio.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastilianAudioTest {

    @Test
    fun `picks es-ES over es-419`() {
        assertEquals(1, CastilianAudio.pick(listOf(Track("es-419", null), Track("es-ES", null), Track("en", null))))
    }

    @Test
    fun `same language code is told apart by the label`() {
        val tracks = listOf(Track("spa", "Latino 5.1"), Track("spa", "Castellano 5.1"), Track("eng", "English"))
        assertEquals(1, CastilianAudio.pick(tracks))
    }

    @Test
    fun `unlabelled spanish wins over a track labelled latino`() {
        assertEquals(1, CastilianAudio.pick(listOf(Track("spa", "LAT"), Track("spa", "AC3 5.1"))))
    }

    @Test
    fun `nothing to force with a single spanish track or no way to tell`() {
        assertNull(CastilianAudio.pick(listOf(Track("es", null), Track("en", null))))
        assertNull(CastilianAudio.pick(listOf(Track("spa", "5.1"), Track("spa", "2.0"))))
        assertNull(CastilianAudio.pick(listOf(Track("en", null), Track("fr", null))))
    }

    @Test
    fun `latin regions are not castilian`() {
        assertEquals(false, CastilianAudio.isCastilian(Track("es-MX", "Español")))
        assertEquals(true, CastilianAudio.isCastilian(Track("es", "Español (España)")))
    }
}
