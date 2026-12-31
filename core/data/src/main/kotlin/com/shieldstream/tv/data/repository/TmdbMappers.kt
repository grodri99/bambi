package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.network.dto.TmdbImageDto
import com.shieldstream.tv.network.dto.TmdbImagesDto
import com.shieldstream.tv.network.dto.TmdbMovieDto
import com.shieldstream.tv.network.dto.TmdbSearchResultDto
import com.shieldstream.tv.network.dto.TmdbTranslationsDto
import com.shieldstream.tv.network.dto.TmdbTvDto

internal object TmdbImages {
    private const val ROOT = "https://image.tmdb.org/t/p"

    fun poster(path: String) = "$ROOT/w342$path"
    fun backdrop(path: String) = "$ROOT/w1280$path"
    fun still(path: String) = "$ROOT/w300$path"
    fun profile(path: String) = "$ROOT/w185$path"

    fun logo(images: TmdbImagesDto?, languageCode: String): String? {
        val best = images?.logos.orEmpty()
            .filter { it.file_path.isNotBlank() && !it.file_path.endsWith(".svg") }
            .sortedWith(
                compareBy<TmdbImageDto> {
                    when (it.iso_639_1) {
                        languageCode -> 0
                        "en" -> 1
                        null -> 2
                        else -> 3
                    }
                }.thenByDescending { it.vote_average },
            )
            .firstOrNull()
        return best?.let { "$ROOT/w500${it.file_path}" }
    }
}

/** Sinopsis de otro idioma para los títulos que no la tienen en el de la app: español de otro país, inglés o la que haya. */
internal fun fallbackOverview(translations: TmdbTranslationsDto?, languageCode: String): String? =
    translations?.translations.orEmpty()
        .filter { !it.data?.overview.isNullOrBlank() }
        .minByOrNull {
            when (it.iso_639_1) {
                languageCode -> 0
                "en" -> 1
                else -> 2
            }
        }
        ?.data?.overview

internal fun TmdbMovieDto.toCatalogItem() = CatalogItem(
    id = id.toString(),
    imdbId = null,
    type = MediaType.MOVIE,
    title = title,
    overview = overview,
    posterUrl = poster_path?.let(TmdbImages::poster),
    backdropUrl = backdrop_path?.let(TmdbImages::backdrop),
    year = release_date?.take(4)?.toIntOrNull(),
    rating = vote_average.toFloat(),
    releaseDate = release_date?.takeIf { it.isNotBlank() },
)

/**
 * «Series populares» de TMDB mezcla telediarios, programas de entrevistas y culebrones diarios de cualquier país. Los dos
 * primeros no son series; los culebrones solo valen en el idioma de la app.
 */
internal fun TmdbTvDto.isPopularSeries(languageCode: String): Boolean = when {
    genre_ids.any { it == TV_NEWS || it == TV_TALK } -> false
    TV_SOAP in genre_ids -> original_language == languageCode
    else -> true
}

private const val TV_NEWS = 10763
private const val TV_SOAP = 10766
private const val TV_TALK = 10767

internal fun TmdbTvDto.toCatalogItem() = CatalogItem(
    id = id.toString(),
    imdbId = null,
    type = MediaType.TV,
    title = name,
    overview = overview,
    posterUrl = poster_path?.let(TmdbImages::poster),
    backdropUrl = backdrop_path?.let(TmdbImages::backdrop),
    year = first_air_date?.take(4)?.toIntOrNull(),
    rating = vote_average.toFloat(),
    releaseDate = first_air_date?.takeIf { it.isNotBlank() },
)

internal fun TmdbSearchResultDto.toCatalogItemOrNull(): CatalogItem? {
    val type = when (media_type) {
        "movie" -> MediaType.MOVIE
        "tv" -> MediaType.TV
        else -> return null
    }
    return CatalogItem(
        id = id.toString(),
        imdbId = null,
        type = type,
        title = title ?: name ?: "",
        overview = overview,
        posterUrl = poster_path?.let(TmdbImages::poster),
        backdropUrl = backdrop_path?.let(TmdbImages::backdrop),
        year = (release_date ?: first_air_date)?.take(4)?.toIntOrNull(),
        releaseDate = (release_date ?: first_air_date)?.takeIf { it.isNotBlank() },
        rating = vote_average.toFloat(),
    )
}
