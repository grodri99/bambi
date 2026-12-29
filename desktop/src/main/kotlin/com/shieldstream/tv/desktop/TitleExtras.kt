package com.shieldstream.tv.desktop

import com.shieldstream.tv.model.ExternalRatings
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.network.dto.TmdbContentRatingsDto
import com.shieldstream.tv.network.dto.TmdbReleaseDatesDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import java.util.Locale
import kotlin.math.roundToInt

/** Edad recomendada como en la tele: «Todos», «7+», «18+»; la española y, si no la hay, la de EE. UU. equivalente. */
object AgeLabels {
    fun movie(dates: TmdbReleaseDatesDto?): String? = pick { country ->
        dates?.results?.firstOrNull { it.iso_3166_1 == country }
            ?.release_dates?.map { it.certification.trim() }?.firstOrNull { it.isNotEmpty() }
    }

    fun tv(ratings: TmdbContentRatingsDto?): String? = pick { country ->
        ratings?.results?.firstOrNull { it.iso_3166_1 == country }?.rating
    }

    private fun pick(of: (String) -> String?): String? =
        (if (Lang.isEnglish) listOf("US", "ES") else listOf("ES", "US")).firstNotNullOfOrNull { normalize(of(it)) }

    fun normalize(raw: String?): String? {
        val c = raw?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            c in setOf("A", "TP", "APTA", "G", "TV-G", "TV-Y", "ALL") -> "TP"
            c.all { it.isDigit() } -> "$c+"
            c == "PG" || c == "TV-Y7" || c == "TV-PG" -> "7+"
            c == "PG-13" || c == "TV-14" -> "13+"
            c == "R" -> "16+"
            c == "NC-17" || c == "TV-MA" -> "18+"
            else -> null
        }
    }
}

/** 135 → «2 h 15 min». */
fun runtimeLabel(minutes: Int): String = if (minutes >= 60) "${minutes / 60} h" + (minutes % 60).let { if (it > 0) " $it min" else "" } else "$minutes min"

/** Respuesta de MDBList: las notas de los demás sitios. */
object MdbList {
    fun parse(body: String): ExternalRatings? {
        val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val list = (root?.get("ratings") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        fun value(source: String): Float? = list.firstOrNull { (it["source"] as? JsonPrimitive)?.contentOrNull == source }
            ?.let { (it["value"] as? JsonPrimitive)?.floatOrNull }?.takeIf { it > 0f }
        return ExternalRatings(
            imdb = value("imdb"),
            rottenTomatoes = value("tomatoes")?.roundToInt(),
            metacritic = value("metacritic")?.roundToInt(),
            letterboxd = value("letterboxd"),
        ).takeUnless { it.isEmpty }
    }
}
