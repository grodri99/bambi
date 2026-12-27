package com.shieldstream.tv.home

import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class BecauseYouWatchedTest {
    private fun seen(at: Long) = WatchProgress(100, 100, at)

    @Test fun `los dos ultimos titulos terminados`() {
        val progress = mapOf(
            "movie:1" to seen(10), "tv:5:1:1" to seen(30), "tv:5:1:2" to seen(40), "movie:2" to seen(20), "movie:3" to WatchProgress(10, 100, 99),
        )
        assertEquals(listOf(MediaType.TV to "5", MediaType.MOVIE to "2"), BecauseYouWatched.seeds(progress, HomeFilter.ALL))
        assertEquals(listOf(MediaType.MOVIE to "2", MediaType.MOVIE to "1"), BecauseYouWatched.seeds(progress, HomeFilter.MOVIES))
        assertEquals("TV:5", BecauseYouWatched.titleKey("tv:5:1:2"))
    }

    @Test fun `busquedas recientes sin repetir`() {
        assertEquals(listOf("Dune", "alien"), SearchHistory.merged(listOf("alien", "dune"), " Dune "))
        assertEquals(listOf("alien"), SearchHistory.merged(listOf("alien"), "a"))
    }
}
