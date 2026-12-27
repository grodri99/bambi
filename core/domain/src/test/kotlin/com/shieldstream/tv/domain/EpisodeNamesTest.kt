package com.shieldstream.tv.domain

import com.shieldstream.tv.model.EpisodeNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeNamesTest {
    @Test
    fun `usual ways to write an episode`() {
        for (name in listOf(
            "Show.S03E05.1080p.mkv", "Show 3x05.mkv", "Show.T3E05.mkv", "Show [Cap.305][Castellano].mkv",
            "Show - Temporada 3 Capitulo 5.mkv", "Show.S03E04E05.mkv", "Show.S03.E05.mkv", "Show 3.05.mkv",
        )) assertTrue(name, EpisodeNames.matches(name, 3, 5))
        for (name in listOf("Show.S03E15.mkv", "Show.S03E50.mkv", "Show.S13E05.mkv", "Show 13x05.mkv", "Show [Cap.315].mkv", "Show.1920x1080.mkv")) {
            assertFalse(name, EpisodeNames.matches(name, 3, 5))
        }
    }

    @Test
    fun `audio channels are not an episode`() {
        assertFalse(EpisodeNames.matches("Show.S05E07.DDP5.1.mkv", 5, 1))
        assertFalse(EpisodeNames.matches("Show.Season.5.1080p.DDP5.1.H.264", 5, 1))
        val pack = listOf("Show.S05E03.DDP5.1.mkv", "Show.S05E02.DDP5.1.mkv", "Show.S05E01.DDP5.1.mkv")
        assertEquals(2, EpisodeNames.pick(pack, 5, 1))
    }

    @Test
    fun `loose numbers work inside the right season folder`() {
        val pack = listOf("Show/Season 1/02 - Two.mkv", "Show/Season 2/01 - One.mkv", "Show/Season 2/02 - Two.mkv")
        assertEquals(2, EpisodeNames.pick(pack, 2, 2))
    }

    @Test
    fun `an episode that is not in the pack is not guessed`() {
        assertNull(EpisodeNames.pick(listOf("Show.S01E01.mkv", "Show.S01E02.mkv"), 3, 5))
    }
}
