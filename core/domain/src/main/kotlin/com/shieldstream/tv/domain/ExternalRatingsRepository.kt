package com.shieldstream.tv.domain

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.ExternalRatings

interface ExternalRatingsRepository {
    /** Notas de fuera de TMDB; null si no se ha encontrado ninguna. */
    suspend fun ratings(item: CatalogItem): ExternalRatings?
}
