package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.DayMoment
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Person
import com.shieldstream.tv.model.YearStats
import org.junit.Assert.assertEquals
import org.junit.Test

class YearReviewSummaryTest {
    private fun detail(key: String, minutes: Int, plays: Int, genres: List<String>, rating: Float, vararg cast: Int): YearReviewRepositoryImpl.Detail {
        val type = if (key.startsWith("tv:")) MediaType.TV else MediaType.MOVIE
        return YearReviewRepositoryImpl.Detail(
            YearStats.TitleTime(key, minutes, plays),
            CatalogItem(key.substringAfter(':'), null, type, key, "", "p$key", "b", 2020, rating),
            null,
            genres,
            cast.map { Person(it, "P$it", null, "foto") },
        )
    }

    private val stats = YearStats(2026, 900, 2, 9, 1, 10, 3, 0L, 1, 50, List(12) { 0 }, DayMoment.NIGHT, emptyList())

    @Test
    fun `picks the show the movie the genre and the face of the year`() {
        val review = YearReviewRepositoryImpl.summarize(
            stats,
            listOf(
                detail("tv:1", 500, 9, listOf("Drama", "Crimen"), 8f, 10, 11),
                detail("movie:2", 120, 1, listOf("Comedia"), 9f, 20, 11),
                detail("movie:3", 200, 2, listOf("Comedia"), 6f, 20, 21),
                detail("movie:4", 90, 1, listOf("Terror"), 7f, 20),
            ),
        )
        assertEquals("1", review.show?.item?.id)
        // La que se volvió a ver manda sobre la mejor valorada.
        assertEquals("3", review.movie?.item?.id)
        assertEquals("Comedia", review.genres.first().name)
        assertEquals(20, review.person?.person?.id)
        assertEquals(3, review.person?.titles?.size)
    }

    @Test
    fun `without anyone repeated the face is from what was watched most`() {
        val review = YearReviewRepositoryImpl.summarize(stats, listOf(detail("tv:1", 500, 9, listOf("Drama"), 8f, 10), detail("movie:2", 120, 1, emptyList(), 9f, 20)))
        assertEquals(10, review.person?.person?.id)
    }
}
