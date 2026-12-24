package com.shieldstream.tv.model

data class CatalogItem(
    val id: String,
    val imdbId: String?,
    val type: MediaType,
    val title: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val year: Int?,
    val rating: Float?,
    val genres: List<String> = emptyList(),
    /**
     * Fecha (yyyy-MM-dd) desde la que se puede ver: estreno de la serie o de la película. En las portadas de películas,
     * la del estreno digital o en casa; sin ella, una fecha lejana (solo en cines). `null` = no se sabe.
     */
    val releaseDate: String? = null,
) {
    val key: String get() = "${type.name}_$id"

    /** Ya se puede ver a [today] (yyyy-MM-dd). Sin fecha conocida, se da por estrenado. */
    fun isReleased(today: String): Boolean = releaseDate.isNullOrBlank() || releaseDate <= today

    companion object {
        /** «Todavía no» para lo que solo está en cines o no tiene fecha en casa. */
        const val NOT_AT_HOME_YET = "9999-12-31"
    }
}

data class CatalogRow(
    val id: String,
    val title: String,
    val items: List<CatalogItem>,
    val style: RowStyle = RowStyle.POSTER,
    val progress: Map<String, ContinueInfo> = emptyMap(),
    val newEpisodes: Map<String, Episode> = emptyMap(),
    val newEpisodeCounts: Map<String, Int> = emptyMap(),
    val upNext: Map<String, UpNextInfo> = emptyMap(),
    /** Catálogo infinito: la fila no da la vuelta y pide más títulos al llegar al final. */
    val endless: Boolean = false,
)

data class UpNextInfo(
    val episode: Episode,
    val lastWatched: Long,
    val isNewEpisode: Boolean,
    val isNewSeason: Boolean,
)

data class ContinueInfo(
    val fraction: Float,
    val label: String,
    val season: Int? = null,
    val episode: Int? = null,
)
