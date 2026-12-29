package com.shieldstream.tv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class YearStatsTest {
    private val zone = TimeZone.getTimeZone("Europe/Madrid")

    private fun at(month: Int, day: Int, hour: Int, minute: Int = 0, year: Int = 2026) = Calendar.getInstance(zone).run {
        clear()
        set(year, month - 1, day, hour, minute)
        timeInMillis
    }

    private fun episode(number: Int, time: Long, show: String = "1399") = YearPlay("tv:$show:1:$number", time, 50)
    private fun movie(id: String, time: Long, minutes: Int = 120) = YearPlay("movie:$id", time, minutes)

    @Test
    fun `counts what was watched and when`() {
        val stats = YearStats.of(
            2026,
            listOf(
                episode(1, at(3, 10, 22)), episode(2, at(3, 11, 22)), episode(3, at(3, 12, 22)), episode(4, at(3, 12, 23)),
                movie("603", at(8, 14, 23)), movie("604", at(8, 20, 17)), movie("603", at(9, 1, 23)),
            ),
            zone,
        )!!
        assertEquals(4 * 50 + 3 * 120, stats.minutes)
        assertEquals(2, stats.movies)
        assertEquals(4, stats.episodes)
        assertEquals(1, stats.shows)
        assertEquals(3, stats.streakDays)
        assertEquals(6, stats.activeDays)
        assertEquals(DayMoment.EVENING, stats.moment)
        assertEquals(240, stats.months[7])
        assertEquals("movie:603", stats.titles.first().key)
        assertEquals(2, stats.titles.first().plays)
    }

    @Test
    fun `a season marked at once was not watched`() {
        val marked = (1..10).map { episode(it, at(5, 1, 12), show = "66732") }
        val watched = (1..6).map { episode(it, at(6, it, 22)) }
        assertEquals(6, YearStats.of(2026, marked + watched, zone)!!.episodes)
        assertNull(YearStats.of(2026, marked, zone))
    }

    @Test
    fun `the same viewing noted twice counts once`() {
        val plays = (1..5).map { episode(it, at(6, it, 22)) } + episode(5, at(6, 5, 22, 20))
        assertEquals(5, YearStats.of(2026, plays, zone)!!.episodes)
    }

    @Test
    fun `new year's eve belongs to the year of this clock`() {
        val plays = (1..5).map { episode(it, at(6, it, 22)) } + movie("1", at(1, 1, 0, 30, year = 2027))
        assertEquals(0, YearStats.of(2026, plays, zone)!!.movies)
    }

    @Test
    fun `the recap shows up in december and january`() {
        fun day(month: Int, year: Int) = Calendar.getInstance(zone).apply { timeInMillis = at(month, 15, 12, year = year) }
        assertEquals(2026, YearReview.yearFor(day(12, 2026)))
        assertEquals(2026, YearReview.yearFor(day(1, 2027)))
        assertNull(YearReview.yearFor(day(2, 2027)))
    }

    @Test
    fun `the last credits scene is the one to wait for`() {
        assertEquals(CreditScene.AFTER, CreditScene.of(listOf(1, 179431, 179430)))
        assertEquals(CreditScene.DURING, CreditScene.of(listOf(179431)))
        assertNull(CreditScene.of(emptyList()))
    }
}
