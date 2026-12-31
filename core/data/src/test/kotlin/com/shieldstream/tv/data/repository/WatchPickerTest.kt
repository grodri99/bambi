package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.WatchCompany
import com.shieldstream.tv.model.WatchMood
import com.shieldstream.tv.model.WatchPick
import com.shieldstream.tv.model.WatchTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPickerTest {
    private val today = "2026-12-28"

    @Test
    fun `the time decides between a series and a movie`() {
        assertTrue(WatchPicker.movies(WatchPick(time = WatchTime.EPISODE), today).isEmpty())
        assertTrue(WatchPicker.series(WatchPick(time = WatchTime.SHORT), today).isEmpty())
        WatchPicker.movies(WatchPick(time = WatchTime.SHORT), today).forEach { assertEquals("97", it["with_runtime.lte"]) }
        val anything = WatchPick(time = WatchTime.ANY)
        assertTrue(WatchPicker.movies(anything, today).isNotEmpty() && WatchPicker.series(anything, today).isNotEmpty())
    }

    @Test
    fun `with the family everything is for all ages whatever the mood`() {
        WatchMood.entries.forEach { mood ->
            WatchPicker.movies(WatchPick(mood, WatchTime.ANY, WatchCompany.FAMILY), today).forEach { query ->
                assertEquals("$mood", "PG", query["certification.lte"])
                assertTrue("$mood ${query["with_genres"]}", query.getValue("with_genres").split(',').contains("10751"))
                assertFalse("$mood", query.getValue("with_genres").split(',').contains("27"))
            }
        }
    }

    @Test
    fun `no query asks for a genre it also leaves out`() {
        for (mood in WatchMood.entries) for (time in WatchTime.entries) for (company in WatchCompany.entries) {
            val pick = WatchPick(mood, time, company)
            (WatchPicker.movies(pick, today) + WatchPicker.series(pick, today)).forEach { query ->
                val wanted = query["with_genres"].orEmpty().split(',', '|').filter { it.isNotEmpty() }.toSet()
                val left = query["without_genres"].orEmpty().split(',').toSet()
                assertTrue("$pick: $wanted y $left", wanted.none { it in left })
            }
        }
    }

    @Test
    fun `other ideas asks for other pages`() {
        val first = WatchPicker.movies(WatchPick(), today).map { it["page"] }
        val second = WatchPicker.movies(WatchPick(round = 1), today).map { it["page"] }
        assertTrue(first != second)
    }

    @Test
    fun `my list goes first and what was already seen stays out`() {
        val items = (1..10).map {
            CatalogItem("$it", null, MediaType.MOVIE, "T$it", "", "p", "b", 2020, 7f)
        }
        val chosen = WatchPicker.choose(listOf(items, items), WatchPick(), day = 3, listed = setOf("MOVIE_7")) { it.id == "2" }
        assertEquals("7", chosen.first().id)
        assertEquals(9, chosen.size)
        assertFalse(chosen.any { it.id == "2" })
    }
}
