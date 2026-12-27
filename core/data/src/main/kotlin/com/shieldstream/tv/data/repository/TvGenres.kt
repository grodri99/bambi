package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.Lang

/** TMDB deja en inglés varios géneros de series también en español. */
internal fun tvGenreName(name: String): String = if (Lang.isEnglish) name else SPANISH[name] ?: name

private val SPANISH = mapOf(
    "Action & Adventure" to "Acción y aventura",
    "Sci-Fi & Fantasy" to "Ciencia ficción y fantasía",
    "War & Politics" to "Bélica y política",
    "Kids" to "Infantil",
    "News" to "Noticias",
    "Reality" to "Telerrealidad",
    "Soap" to "Telenovela",
    "Talk" to "Entrevistas",
)
