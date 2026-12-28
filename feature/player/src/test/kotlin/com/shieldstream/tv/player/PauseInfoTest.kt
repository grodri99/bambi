package com.shieldstream.tv.player

import com.shieldstream.tv.media.mkv.MediaChapter
import com.shieldstream.tv.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PauseInfoTest {
    private val minute = 60_000L

    @Test
    fun `the credits start where the file says`() {
        val chapters = listOf(MediaChapter(0, "Opening Credits"), MediaChapter(50 * minute, "Chapter 5"), MediaChapter(111 * minute, "End Credits"))
        assertEquals(111 * minute, creditsStart(120 * minute, chapters))
    }

    @Test
    fun `without chapters the notice comes in the last minutes`() {
        assertEquals(120 * minute - 120 * minute * 4 / 100, creditsStart(120 * minute, emptyList()))
        assertEquals(234 * minute, creditsStart(240 * minute, listOf(MediaChapter(0, "Opening Credits"))))
        assertNull(creditsStart(0, emptyList()))
    }

    @Test
    fun `the title comes from the progress key`() {
        assertEquals(PlaybackTarget(MediaType.MOVIE, "603"), playbackTarget("movie:603"))
        assertEquals(PlaybackTarget(MediaType.TV, "1399", 1, 2), playbackTarget("tv:1399:1:2"))
        assertNull(playbackTarget("tv:1399"))
        assertNull(playbackTarget(null))
    }
}
