package com.shieldstream.tv.domain

import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewEpisodesTest {
    @Test
    fun `candidates combine recent history and listed shows without duplicates`() {
        val progress = mapOf(
            WatchProgress.episodeKey("20", 1, 1) to progress(updatedAt = 100),
            WatchProgress.movieKey("90") to progress(updatedAt = 400),
            WatchProgress.episodeKey("10", 1, 1) to progress(updatedAt = 300),
        )
        val listed = listOf(
            MyListEntry(MediaType.TV, "10", addedAt = 500),
            MyListEntry(MediaType.TV, "30", addedAt = 400),
            MyListEntry(MediaType.MOVIE, "91", addedAt = 300),
        )

        assertEquals(
            listOf("10", "20", "30"),
            NewEpisodes.candidateIds(progress, listed, HomeFilter.ALL),
        )
        assertEquals(
            listOf("10", "20", "30"),
            NewEpisodes.candidateIds(progress, listed, HomeFilter.TV),
        )
        assertTrue(NewEpisodes.candidateIds(progress, listed, HomeFilter.MOVIES).isEmpty())
        // Con poco sitio, lo de Mi lista va antes que el historial ("20" solo se vio); el orden de salida no cambia.
        assertEquals(
            listOf("10", "30"),
            NewEpisodes.candidateIds(progress, listed, HomeFilter.ALL, maxItems = 2),
        )
    }

    @Test
    fun `followed and listed shows are not crowded out by a long watch history`() {
        // Un historial de Trakt completo trae decenas de series vistas: no deben dejar fuera lo que se sigue o
        // se guardó en Mi lista (una serie que aún no se ha estrenado no tiene progreso).
        val progress = (1..77).associate { WatchProgress.episodeKey("w$it", 1, 1) to progress(updatedAt = 1_000L - it) }
        val listed = listOf(MyListEntry(MediaType.TV, "hp", addedAt = 500))

        val ids = NewEpisodes.candidateIds(progress, listed, HomeFilter.ALL, followedShowIds = setOf("f"), maxItems = 50)

        assertEquals(50, ids.size)
        assertTrue("hp" in ids && "f" in ids)
        // Las vistas que caben son las más recientes, en su orden de siempre.
        assertEquals((1..48).map { "w$it" }, ids.filter { it.startsWith("w") })
    }

    @Test
    fun `a few seconds of a show do not make it a candidate`() {
        val progress = mapOf(
            WatchProgress.episodeKey("10", 1, 1) to progress(updatedAt = 300),
            WatchProgress.episodeKey("40", 1, 1) to progress(updatedAt = 400).copy(positionMs = 5_000),
            WatchProgress.episodeKey("50", 1, 1) to progress(updatedAt = 200).copy(positionMs = 5_800, durationMs = 6_000),
        )

        // "40" solo tiene unos segundos (un vídeo de error, una prueba); "50" acabó aunque fuera corto.
        assertEquals(listOf("10", "50"), NewEpisodes.candidateIds(progress, emptyList(), HomeFilter.ALL))
    }

    @Test
    fun `hidden shows never appear even if watched followed or listed`() {
        val progress = mapOf(WatchProgress.episodeKey("10", 1, 1) to progress(updatedAt = 300))
        val listed = listOf(MyListEntry(MediaType.TV, "30", addedAt = 400))

        assertEquals(
            listOf("20"),
            NewEpisodes.candidateIds(progress, listed, HomeFilter.ALL, followedShowIds = setOf("20", "40"), hiddenShowIds = setOf("10", "30", "40")),
        )
    }

    @Test
    fun `recent unaired and watched episodes are distinguished`() {
        val latest = episode(airDate = "2026-06-15")

        assertTrue(NewEpisodes.isNew("10", latest, emptySet(), "2026-05-17", "2026-06-16"))
        assertTrue(NewEpisodes.isNew("10", latest.copy(airDate = "2026-05-17"), emptySet(), "2026-05-17", "2026-06-16"))
        assertFalse(NewEpisodes.isNew("10", latest.copy(airDate = "2026-05-16"), emptySet(), "2026-05-17", "2026-06-16"))
        assertFalse(NewEpisodes.isNew("10", latest.copy(airDate = "2026-06-17"), emptySet(), "2026-05-17", "2026-06-16"))
        assertFalse(NewEpisodes.isNew("10", latest.copy(airDate = null), emptySet(), "2026-05-17", "2026-06-16"))
        assertFalse(NewEpisodes.isNew("10", latest.copy(airDate = "yesterday"), emptySet(), "2026-05-17", "2026-06-16"))
    }

    @Test
    fun `watched latest episode is not new`() {
        val latest = episode(airDate = "2026-06-15")
        val watched = setOf(WatchProgress.episodeKey("10", latest.season, latest.number))

        assertFalse(NewEpisodes.isNew("10", latest, watched, "2026-05-17", "2026-06-16"))
        assertTrue(NewEpisodes.isNew("11", latest, watched, "2026-05-17", "2026-06-16"))
    }

    private fun episode(airDate: String?) = Episode(
        season = 2,
        number = 5,
        title = "Episode 5",
        overview = "",
        stillUrl = null,
        runtimeMinutes = 45,
        airDate = airDate,
    )

    private fun progress(updatedAt: Long) = WatchProgress(
        positionMs = 60_000,
        durationMs = 3_600_000,
        updatedAt = updatedAt,
    )
}
