package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.WatchCompany
import com.shieldstream.tv.model.WatchMood
import com.shieldstream.tv.model.WatchPick
import com.shieldstream.tv.model.WatchTime
import kotlin.random.Random

/** «¿Qué vemos?»: qué se le pide a TMDB para cada combinación y cómo se eligen los que salen. */
internal object WatchPicker {
    private const val FAMILY = "10751"
    private const val HORROR = "27"
    private const val ANIMATION = "16"

    /** Programas de tele, que TMDB cuenta como series: noticias, realities, culebrones y entrevistas. */
    private const val TV_SHOWS_NOT_SERIES = "10763,10764,10766,10767"

    /** «basada en hechos reales». */
    private const val TRUE_STORY = "9672"

    private const val POPULAR = "popularity.desc"
    private const val BEST = "vote_average.desc"

    /** Páginas de cada búsqueda en cada tanda: las más vistas y las mejor valoradas. */
    private fun page(round: Int) = (round % 8 + 1).toString()

    /** Película; null si con ese tiempo solo caben capítulos. */
    fun movies(pick: WatchPick, today: String): List<Map<String, String>> {
        if (pick.time == WatchTime.EPISODE) return emptyList()
        val family = pick.company == WatchCompany.FAMILY
        val base = buildMap {
            put("include_adult", "false")
            put("primary_release_date.lte", today)
            val genres = movieGenres(pick.mood, family)
            if (family) {
                // En familia, que además sea para todos: el género y «familiar» a la vez.
                put("with_genres", listOfNotNull(genres?.substringBefore('|'), FAMILY).distinct().joinToString(","))
                put("certification_country", "US")
                put("certification.lte", "PG")
                put("without_genres", "$HORROR,53,80,10752")
            } else {
                genres?.let { put("with_genres", it) }
                put("without_genres", withoutGenres(pick))
            }
            if (pick.mood == WatchMood.REAL) put("with_keywords", TRUE_STORY)
            if (pick.mood == WatchMood.CLASSIC) put("primary_release_date.lte", "1995-12-31")
            when (pick.time) {
                WatchTime.SHORT -> { put("with_runtime.gte", "60"); put("with_runtime.lte", "97") }
                WatchTime.MEDIUM -> { put("with_runtime.gte", "98"); put("with_runtime.lte", "129") }
                WatchTime.LONG -> put("with_runtime.gte", "140")
                WatchTime.ANY, WatchTime.EPISODE -> put("with_runtime.gte", "60")
            }
        }
        val votes = if (family || pick.mood == WatchMood.REAL) 200 else 500
        return listOf(
            base + mapOf("sort_by" to POPULAR, "vote_count.gte" to votes.toString(), "vote_average.gte" to "6.2", "page" to page(pick.round)),
            base + mapOf("sort_by" to BEST, "vote_count.gte" to (votes * 4).toString(), "page" to page(pick.round)),
        )
    }

    /** Series: con un capítulo como tiempo o cuando da igual. */
    fun series(pick: WatchPick, today: String): List<Map<String, String>> {
        if (pick.time != WatchTime.EPISODE && pick.time != WatchTime.ANY) return emptyList()
        val family = pick.company == WatchCompany.FAMILY
        val base = buildMap {
            put("include_adult", "false")
            put("first_air_date.lte", if (pick.mood == WatchMood.CLASSIC) "2005-12-31" else today)
            val genres = seriesGenres(pick.mood, family)
            if (family) {
                put("with_genres", listOfNotNull(genres?.substringBefore('|'), FAMILY).distinct().joinToString(","))
                put("without_genres", "$TV_SHOWS_NOT_SERIES,80")
            } else {
                genres?.let { put("with_genres", it) }
                put("without_genres", listOfNotNull(TV_SHOWS_NOT_SERIES, "10762", withoutGenres(pick).ifEmpty { null }).joinToString(","))
            }
            if (pick.mood == WatchMood.REAL) put("with_keywords", TRUE_STORY)
            if (pick.time == WatchTime.EPISODE) put("with_runtime.lte", "62")
        }
        val votes = if (family || pick.mood == WatchMood.REAL) 50 else 200
        return listOf(
            base + mapOf("sort_by" to POPULAR, "vote_count.gte" to votes.toString(), "vote_average.gte" to "6.8", "page" to page(pick.round)),
            base + mapOf("sort_by" to BEST, "vote_count.gte" to (votes * 3).toString(), "page" to page(pick.round)),
        )
    }

    private fun movieGenres(mood: WatchMood, family: Boolean): String? = when (mood) {
        WatchMood.LAUGH -> "35"
        WatchMood.THRILL -> if (family) "12" else "53"
        WatchMood.ACTION -> if (family) "12" else "28"
        WatchMood.CRY -> "18"
        WatchMood.LOVE -> "10749"
        WatchMood.FEAR -> if (family) "14" else HORROR
        WatchMood.MYSTERY -> "9648"
        WatchMood.THINK -> if (family) "99" else "878|36|99"
        WatchMood.ESCAPE -> "14|12"
        WatchMood.REAL, WatchMood.CLASSIC, WatchMood.ANYTHING -> null
    }

    private fun seriesGenres(mood: WatchMood, family: Boolean): String? = when (mood) {
        WatchMood.LAUGH -> "35"
        WatchMood.THRILL -> if (family) "10759" else "80"
        WatchMood.ACTION -> "10759"
        WatchMood.CRY, WatchMood.LOVE -> "18"
        WatchMood.FEAR, WatchMood.MYSTERY -> "9648"
        WatchMood.THINK -> "99|10768"
        WatchMood.ESCAPE -> "10765"
        WatchMood.REAL, WatchMood.CLASSIC, WatchMood.ANYTHING -> null
    }

    /** Lo que estropearía el plan: dibujos en una noche de miedo en pareja, terror cuando se busca reír… */
    private fun withoutGenres(pick: WatchPick): String = buildList {
        if (pick.mood !in setOf(WatchMood.FEAR, WatchMood.THRILL, WatchMood.ANYTHING, WatchMood.MYSTERY, WatchMood.CLASSIC)) add(HORROR)
        // Lo infantil solo sale en familia, salvo cuando se busca evadirse o vale cualquier cosa.
        if (pick.mood !in setOf(WatchMood.ESCAPE, WatchMood.ANYTHING, WatchMood.CLASSIC) || pick.company == WatchCompany.COUPLE) add(FAMILY)
        if (pick.mood in setOf(WatchMood.CRY, WatchMood.THINK, WatchMood.REAL, WatchMood.FEAR)) add(ANIMATION)
        if (pick.mood == WatchMood.CRY) { add("35"); add("28"); add("53") }
        if (pick.mood == WatchMood.LAUGH) add("18")
    }.distinct().joinToString(",")

    /**
     * De lo encontrado, los que salen y en qué orden: primero lo que ya está en Mi lista, y el resto mezclando nota y
     * azar para que dos noches con las mismas respuestas no enseñen lo mismo. [seen]: ya visto o empezado.
     */
    fun choose(found: List<List<CatalogItem>>, pick: WatchPick, day: Int, listed: Set<String>, seen: (CatalogItem) -> Boolean): List<CatalogItem> {
        val random = Random(day * 31 + pick.round * 7 + pick.mood.ordinal)
        // Las búsquedas van por parejas: la primera de cada una es la de lo más visto, que se conoce más.
        val known = found.filterIndexed { index, _ -> index % 2 == 0 }.flatten().mapTo(HashSet()) { it.key }
        return found.flatten()
            .distinctBy { it.key }
            .filter { it.posterUrl != null && it.backdropUrl != null && !seen(it) }
            .map {
                val score = (it.rating ?: 6f) / 10f + random.nextFloat() * CHANCE +
                    (if (it.key in known) KNOWN else 0f) + (if (it.key in listed) 10f else 0f)
                it to score
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(MAX_PICKS)
    }

    private const val CHANCE = 0.4f
    private const val KNOWN = 0.18f
    private const val MAX_PICKS = 24
}
