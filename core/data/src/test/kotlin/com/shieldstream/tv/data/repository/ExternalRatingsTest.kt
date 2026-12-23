package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.ExternalRatings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalRatingsTest {
    @Test fun `notas de MDBList y de Cinemeta`() {
        val body = """{"title":"x","ratings":[{"source":"imdb","value":7.9,"score":79},{"source":"tomatoes","value":87},{"source":"metacritic","value":null},{"source":"letterboxd","value":4.1}]}"""
        assertEquals(ExternalRatings(imdb = 7.9f, rottenTomatoes = 87, letterboxd = 4.1f), ExternalRatingsParser.mdbList(body))
        assertEquals(ExternalRatings(imdb = 8.6f), ExternalRatingsParser.cinemeta("""{"meta":{"imdbRating":"8.6"}}"""))
        assertNull(ExternalRatingsParser.mdbList("no es json"))
        assertNull(ExternalRatingsParser.cinemeta("""{"meta":{}}"""))
    }
}
