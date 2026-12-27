package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.network.dto.TmdbContentRatingsDto
import com.shieldstream.tv.network.dto.TmdbReleaseDatesDto
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import java.util.Locale

/** Edad recomendada ("Todos", "7+", "18+"): la española y, si TMDB no la tiene, la de EE. UU. traducida (al revés en inglés). */
internal class AgeRatings(private val texts: Texts) {

    fun movie(dates: TmdbReleaseDatesDto?): String? = pick { country ->
        dates?.results?.firstOrNull { it.iso_3166_1 == country }
            ?.release_dates?.map { it.certification.trim() }?.firstOrNull { it.isNotEmpty() }
    }

    fun tv(ratings: TmdbContentRatingsDto?): String? = pick { country ->
        ratings?.results?.firstOrNull { it.iso_3166_1 == country }?.rating
    }

    private fun pick(of: (String) -> String?): String? =
        (if (Lang.isEnglish) listOf("US", "ES") else listOf("ES", "US")).firstNotNullOfOrNull { normalize(of(it)) }

    private fun normalize(raw: String?): String? {
        val c = raw?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            c == "A" || c == "TP" || c == "APTA" || c == "G" || c == "TV-G" || c == "TV-Y" || c == "ALL" -> texts.get(StringsR.string.data_all)
            c.all { it.isDigit() } -> "$c+"
            c == "PG" || c == "TV-Y7" || c == "TV-PG" -> "7+"
            c == "PG-13" || c == "TV-14" -> "13+"
            c == "R" -> "16+"
            c == "NC-17" || c == "TV-MA" -> "18+"
            else -> null
        }
    }
}
