package com.shieldstream.tv.data.repository.streams

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonPackTest {
    @Test
    fun `packs of the wanted season`() {
        assertTrue(packCoversSeason("Show S01 Complete 1080p", 1))
        assertTrue(packCoversSeason("Show S01-S05 2160p", 3))
        assertTrue(packCoversSeason("Show Season 2 1080p", 2))
        assertTrue(packCoversSeason("Show The Complete Series 1080p", 4))
    }

    @Test
    fun `packs of another season`() {
        assertFalse(packCoversSeason("Show S02 Complete 1080p", 1))
        assertFalse(packCoversSeason("Show S01-S05 2160p", 6))
        assertFalse(packCoversSeason("Show S01 - 1080p 10bit", 5))
        assertFalse(packCoversSeason("Show S01E05 1080p", 1))
    }
}
