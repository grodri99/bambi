package bambi.desktop

import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.network.api.RealDebridApi
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.network.api.TorrentioApi
import com.shieldstream.tv.network.dto.TmdbEpisodeDto
import com.shieldstream.tv.network.dto.TmdbMovieDto
import com.shieldstream.tv.network.dto.TmdbSearchResultDto
import com.shieldstream.tv.network.dto.TmdbTvDto
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Un título (película o serie) tal y como se enseña en las listas. */
data class Poster(
    val id: Int,
    val isTv: Boolean,
    val title: String,
    val poster: String?,
    val backdrop: String?,
    val year: String,
    val rating: Double,
    val overview: String,
)

data class PosterRow(val title: String, val items: List<Poster>)

data class Detail(
    val poster: Poster,
    val genres: String,
    val tagline: String?,
    val imdbId: String?,
    val seasons: List<Int>,
)

/** Una fuente de vídeo ya lista para reproducir (enlace directo de Real-Debrid vía Torrentio). */
data class StreamOption(
    val name: String,
    val detail: String,
    val url: String,
    val cached: Boolean,
)

object Net {
    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun retrofit(baseUrl: String, httpClient: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(httpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    val tmdb: TmdbApi by lazy {
        val withLanguage = client.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                val url = request.url.newBuilder().addQueryParameter("language", Lang.current.tmdb).build()
                chain.proceed(request.newBuilder().url(url).build())
            }
            .build()
        retrofit("https://api.themoviedb.org/", withLanguage).create(TmdbApi::class.java)
    }

    val torrentio: TorrentioApi by lazy {
        retrofit("https://torrentio.strem.fun/", client).create(TorrentioApi::class.java)
    }

    val realDebrid: RealDebridApi by lazy {
        retrofit("https://api.real-debrid.com/", client).create(RealDebridApi::class.java)
    }
}

object Repo {

    private fun String?.yearOf(): String = this?.take(4).orEmpty()

    private fun TmdbMovieDto.toPoster() =
        Poster(id, false, title, poster_path, backdrop_path, release_date.yearOf(), vote_average, overview)

    private fun TmdbTvDto.toPoster() =
        Poster(id, true, name, poster_path, backdrop_path, first_air_date.yearOf(), vote_average, overview)

    private fun TmdbSearchResultDto.toPoster(): Poster? = when (media_type) {
        "movie" -> Poster(id, false, title.orEmpty(), poster_path, backdrop_path, release_date.yearOf(), vote_average, overview)
        "tv" -> Poster(id, true, name.orEmpty(), poster_path, backdrop_path, first_air_date.yearOf(), vote_average, overview)
        else -> null
    }

    suspend fun home(key: String): List<PosterRow> = coroutineScope {
        val api = Net.tmdb
        val trending = async { api.trendingAllWeek(key).results.mapNotNull { it.toPoster() } }
        val nowPlaying = async { api.nowPlayingMovies(key).results.map { it.toPoster() } }
        val popularMovies = async { api.popularMovies(key).results.map { it.toPoster() } }
        val popularTv = async { api.popularTv(key).results.map { it.toPoster() } }
        val topMovies = async { api.topRatedMovies(key).results.map { it.toPoster() } }
        val topTv = async { api.topRatedTv(key).results.map { it.toPoster() } }
        listOf(
            PosterRow("Tendencias de la semana", trending.await()),
            PosterRow("En cines", nowPlaying.await()),
            PosterRow("Películas populares", popularMovies.await()),
            PosterRow("Series populares", popularTv.await()),
            PosterRow("Películas mejor valoradas", topMovies.await()),
            PosterRow("Series mejor valoradas", topTv.await()),
        ).filter { it.items.isNotEmpty() }
    }

    suspend fun search(key: String, query: String): List<Poster> =
        Net.tmdb.search(key, query).results.mapNotNull { it.toPoster() }

    suspend fun detail(base: Poster, key: String): Detail {
        if (!base.isTv) {
            val d = Net.tmdb.movieDetails(base.id, key)
            val poster = base.copy(
                overview = d.overview.ifBlank { base.overview },
                backdrop = d.backdrop_path ?: base.backdrop,
            )
            return Detail(poster, d.genres.joinToString(" · ") { it.name }, d.tagline, d.imdb_id, emptyList())
        }
        val d = Net.tmdb.tvDetails(base.id, key)
        val poster = base.copy(
            overview = d.overview.ifBlank { base.overview },
            backdrop = d.backdrop_path ?: base.backdrop,
        )
        val seasons = d.seasons.map { it.season_number }.filter { it > 0 }
        return Detail(poster, d.genres.joinToString(" · ") { it.name }, d.tagline, d.external_ids?.imdb_id, seasons)
    }

    suspend fun episodes(tvId: Int, season: Int, key: String): List<TmdbEpisodeDto> =
        Net.tmdb.tvSeason(tvId, season, key).episodes

    /**
     * Fuentes para un título. Torrentio, con la clave de Real-Debrid en la ruta, devuelve enlaces
     * que Real-Debrid convierte en descarga directa; basta con pasárselos a un reproductor.
     */
    suspend fun streams(imdbId: String, season: Int?, episode: Int?, debridToken: String): List<StreamOption> {
        val type = if (season != null && episode != null) "series" else "movie"
        val id = if (type == "series") "$imdbId:$season:$episode" else imdbId
        val config = "realdebrid=" + URLEncoder.encode(debridToken, "UTF-8")
        val response = Net.torrentio.streamsWithConfig(config, type, id)
        return response.streams
            .filter { !it.url.isNullOrBlank() }
            .map { s ->
                StreamOption(
                    name = s.name.replace("\n", " · "),
                    detail = s.title.ifBlank { s.description.orEmpty() }.replace("\n", "  "),
                    url = s.url.orEmpty(),
                    cached = s.name.contains("RD+"),
                )
            }
    }

    /** Texto legible para errores de red o de claves. */
    fun explain(e: Throwable): String = when {
        e is HttpException && e.code() == 401 -> "Clave rechazada (error 401). Revisa las claves en Ajustes."
        e is HttpException -> "Error del servidor (${e.code()})."
        else -> e.message ?: "Error desconocido."
    }
}
