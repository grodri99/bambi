package com.shieldstream.tv.model

/** Notas de otros sitios: IMDb y Letterboxd sobre su escala, Rotten Tomatoes y Metacritic sobre 100. */
data class ExternalRatings(
    val imdb: Float? = null,
    val rottenTomatoes: Int? = null,
    val metacritic: Int? = null,
    val letterboxd: Float? = null,
) {
    val isEmpty: Boolean get() = imdb == null && rottenTomatoes == null && metacritic == null && letterboxd == null
}

/** Edad máxima de un perfil infantil frente a la recomendada de un título ("Todos", "7+", "16+"). */
object KidsAge {
    val OPTIONS = listOf(0, 7, 12, 16)
    const val DEFAULT = 7

    /** Calificación de EE. UU. con la que TMDB filtra el catálogo infantil. */
    fun usCertification(maxAge: Int): String = when {
        maxAge < 7 -> "G"
        maxAge < 12 -> "PG"
        maxAge < 16 -> "PG-13"
        else -> "R"
    }

    /** Sin edad conocida se permite (el catálogo infantil ya va filtrado por género). El «13+» de EE. UU. vale como 12. */
    fun allows(rating: String?, maxAge: Int): Boolean {
        val age = rating?.removeSuffix("+")?.toIntOrNull() ?: return true
        return age <= if (maxAge == 12) 13 else maxAge
    }
}
