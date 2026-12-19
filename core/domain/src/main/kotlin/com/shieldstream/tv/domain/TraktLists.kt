package com.shieldstream.tv.domain

import kotlinx.coroutines.flow.StateFlow

/** Lista personal de Trakt del perfil activo: solo películas y series, en el orden de la lista en Trakt. */
data class TraktPersonalList(
    val id: Long,
    val name: String,
    val entries: List<MyListEntry>,
)

/**
 * Listas personales de Trakt (no la watchlist, que es «Mi lista»). Se leen al sincronizar con Trakt; para el perfil
 * activo, vacías si no tiene Trakt conectado. Solo lectura: se editan en Trakt.
 */
interface TraktListsRepository {
    val lists: StateFlow<List<TraktPersonalList>>

    /** Añade ([listed] = true) o quita un título de una lista personal en Trakt. true si Trakt lo aceptó. */
    suspend fun setListed(listId: Long, type: com.shieldstream.tv.model.MediaType, tmdbId: String, listed: Boolean): Boolean = false
}
