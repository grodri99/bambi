package com.shieldstream.tv.data.repository

import com.shieldstream.tv.network.dto.TmdbContentRatingDto
import com.shieldstream.tv.network.dto.TmdbContentRatingsDto
import com.shieldstream.tv.network.dto.TmdbReleaseCountryDto
import com.shieldstream.tv.network.dto.TmdbReleaseDateDto
import com.shieldstream.tv.network.dto.TmdbReleaseDatesDto
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgeRatingsTest {
    private val ratings = AgeRatings(mockk(relaxed = true))

    private fun tv(vararg r: Pair<String, String>) = ratings.tv(TmdbContentRatingsDto(r.map { TmdbContentRatingDto(it.first, it.second) }))

    @Test fun `sin calificacion espanola usa la de EEUU traducida`() {
        assertEquals("18+", tv("US" to "TV-MA"))
        assertEquals("13+", tv("ES" to "", "US" to "TV-14"))
        assertNull(tv("DE" to "16"))
        assertNull(ratings.tv(null))
    }

    @Test fun `en peliculas se salta los estrenos sin calificar`() {
        val dates = TmdbReleaseDatesDto(listOf(TmdbReleaseCountryDto("ES", listOf(TmdbReleaseDateDto(""), TmdbReleaseDateDto("12")))))
        assertEquals("12+", ratings.movie(dates))
    }
}
