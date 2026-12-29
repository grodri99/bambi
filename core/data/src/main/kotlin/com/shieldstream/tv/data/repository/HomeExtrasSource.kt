package com.shieldstream.tv.data.repository

import com.shieldstream.tv.network.tmdb.TmdbImages
import com.shieldstream.tv.network.tmdb.fallbackOverview
import com.shieldstream.tv.network.tmdb.toCatalogItem
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.model.Lang
import android.content.Context
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.FeaturedBadge
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.TitleFacts
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.network.dto.TmdbImagesDto
import com.shieldstream.tv.network.dto.TmdbSearchResultDto
import com.shieldstream.tv.network.dto.TmdbVideoDto
import com.shieldstream.tv.network.dto.TmdbVideosDto
import com.shieldstream.tv.model.Trailers
import com.shieldstream.tv.model.VideoInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HomeExtrasSource @Inject constructor(
    private val tmdb: TmdbApi,
    @ApplicationContext context: Context,
    private val store: TokenStore,
    private val texts: Texts,
) {
    private val key: String get() = store.tmdbKey.orEmpty()
    private val ageRatings = AgeRatings(texts)
    private val prefs = context.getSharedPreferences("featured", Context.MODE_PRIVATE)
    private val keywordIds = ConcurrentHashMap<String, Int>()
    private val factsCache = TitleFactsCache(context)

    // =====================================================================================
    // Portada grande
    // =====================================================================================

    private data class Pick(val type: MediaType, val id: Int, val badge: FeaturedBadge)

    suspend fun featured(filter: HomeFilter): List<FeaturedItem> {
        val week = weekKey()
        val prefKey = "week2_${filter.name}" // 2: sin títulos con fecha futura
        val picks = readPicks(prefs.getString(prefKey, null), week) ?: choosePicks(filter).also { picks ->
            if (picks.isNotEmpty()) prefs.edit().putString(prefKey, writePicks(week, picks)).apply()
        }
        return coroutineScope {
            picks.map { pick -> async { runCatching { loadFeatured(pick) }.getOrNull() } }.awaitAll().filterNotNull()
        }
    }

    suspend fun kidsFeatured(filter: HomeFilter, maxAge: Int = com.shieldstream.tv.model.KidsAge.DEFAULT): List<FeaturedItem> = coroutineScope {
        val movieParams = mapOf(
            "with_genres" to "16|10751",
            "certification_country" to "US",
            "certification.lte" to com.shieldstream.tv.model.KidsAge.usCertification(maxAge),
            "include_adult" to "false",
        )
        val tvParams = mapOf("with_genres" to "10762", "include_adult" to "false")
        val popular = mapOf("sort_by" to "popularity.desc")
        val acclaimed = mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "300")
        val wantMovies = filter != HomeFilter.TV
        val wantTv = filter != HomeFilter.MOVIES
        val movies = async { if (wantMovies) runCatching { tmdb.discoverMovieQuery(key, movieParams + popular).results }.getOrDefault(emptyList()) else emptyList() }
        val shows = async { if (wantTv) runCatching { tmdb.discoverTvQuery(key, tvParams + popular).results }.getOrDefault(emptyList()) else emptyList() }
        val bestMovies = async { if (wantMovies) runCatching { tmdb.discoverMovieQuery(key, movieParams + acclaimed).results }.getOrDefault(emptyList()) else emptyList() }
        val m = movies.await().filter { it.backdrop_path != null }.map { Pick(MediaType.MOVIE, it.id, FeaturedBadge.POPULAR) }
        val s = shows.await().filter { it.backdrop_path != null }.map { Pick(MediaType.TV, it.id, FeaturedBadge.POPULAR) }
        val best = bestMovies.await().filter { it.backdrop_path != null }.map { Pick(MediaType.MOVIE, it.id, FeaturedBadge.ACCLAIMED) }
        val picks = ArrayList<Pick>()
        fun add(p: Pick?, badge: FeaturedBadge) {
            if (p != null && picks.none { it.type == p.type && it.id == p.id }) picks += p.copy(badge = badge)
        }
        fun MutableList<Pick>.next() = firstOrNull { p -> picks.none { it.type == p.type && it.id == p.id } }
        val mm = m.toMutableList(); val ss = s.toMutableList()
        when (filter) {
            HomeFilter.ALL -> {
                add(mm.next(), FeaturedBadge.POPULAR)
                add(ss.next(), FeaturedBadge.SERIES_NOW)
                add(mm.next(), FeaturedBadge.MOVIE_NOW)
                add(best.toMutableList().next(), FeaturedBadge.ACCLAIMED)
                add(ss.next(), FeaturedBadge.RISING)
            }
            HomeFilter.MOVIES -> {
                add(mm.next(), FeaturedBadge.POPULAR)
                add(mm.next(), FeaturedBadge.MOVIE_NOW)
                add(best.toMutableList().next(), FeaturedBadge.ACCLAIMED)
                add(mm.next(), FeaturedBadge.RISING)
            }
            HomeFilter.TV -> {
                add(ss.next(), FeaturedBadge.POPULAR)
                add(ss.next(), FeaturedBadge.SERIES_NOW)
                add(ss.next(), FeaturedBadge.RISING)
            }
        }
        picks.map { pick -> async { runCatching { loadFeatured(pick) }.getOrNull() } }.awaitAll().filterNotNull()
    }

    private suspend fun choosePicks(filter: HomeFilter): List<Pick> {
        val trending = (tmdb.trendingAllWeek(key, 1).results + runCatching { tmdb.trendingAllWeek(key, 2).results }.getOrDefault(emptyList()))
            .filter { it.media_type == "movie" || it.media_type == "tv" }
            .filter { it.backdrop_path != null && it.poster_path != null }
            .filter {
                when (filter) {
                    HomeFilter.ALL -> true
                    HomeFilter.MOVIES -> it.media_type == "movie"
                    HomeFilter.TV -> it.media_type == "tv"
                }
            }
            .distinctBy { it.media_type + it.id }
            // Nada que aún no haya salido: en portada solo lo que se puede poner ya (o en breve, si está en cines).
            .filter { (it.release_date ?: it.first_air_date).orEmpty().let { d -> d.isBlank() || d <= isoDate(Date()) } }
        if (trending.isEmpty()) return emptyList()

        val today = isoDate(Date())
        val recentLimit = isoDate(Date(System.currentTimeMillis() - 60L * 24 * 3600 * 1000))
        val used = HashSet<String>()
        val picks = ArrayList<Pick>()
        fun add(dto: TmdbSearchResultDto?, badge: FeaturedBadge) {
            if (dto == null || !used.add(dto.media_type + dto.id)) return
            picks += Pick(if (dto.media_type == "tv") MediaType.TV else MediaType.MOVIE, dto.id, badge)
        }
        fun dateOf(d: TmdbSearchResultDto) = (d.release_date ?: d.first_air_date).orEmpty()
        fun unused(predicate: (TmdbSearchResultDto) -> Boolean) =
            trending.firstOrNull { it.media_type + it.id !in used && predicate(it) }

        add(unused { dateOf(it) in recentLimit..today }, FeaturedBadge.NEW)
        add(unused { true }, FeaturedBadge.POPULAR)
        when (filter) {
            HomeFilter.ALL -> {
                add(unused { it.media_type == "tv" }, FeaturedBadge.SERIES_NOW)
                add(unused { it.media_type == "movie" }, FeaturedBadge.MOVIE_NOW)
            }
            else -> add(unused { true }, FeaturedBadge.RISING)
        }
        add(
            trending.filter { it.media_type + it.id !in used && it.vote_count >= 300 }.maxByOrNull { it.vote_average },
            FeaturedBadge.ACCLAIMED,
        )
        return picks.take(5)
    }

    private suspend fun loadFeatured(pick: Pick): FeaturedItem? {
        return if (pick.type == MediaType.MOVIE) loadFeaturedMovie(pick) else loadFeaturedSeries(pick)
    }

    private suspend fun loadFeaturedMovie(pick: Pick): FeaturedItem? {
        val d = tmdb.movieDetails(pick.id, key, append = "images,release_dates,videos")
        return FeaturedItem(
            item = CatalogItem(
                id = pick.id.toString(),
                imdbId = d.imdb_id,
                type = MediaType.MOVIE,
                title = d.title,
                overview = d.overview,
                posterUrl = d.poster_path?.let(TmdbImages::poster),
                backdropUrl = d.backdrop_path?.let(TmdbImages::backdrop) ?: return null,
                year = d.release_date?.take(4)?.toIntOrNull(),
                rating = d.vote_average.toFloat(),
                genres = d.genres.map { it.name },
                releaseDate = homeReleaseDate(d.release_dates),
            ),
            badge = pick.badge,
            logoUrl = pickLogo(d.images),
            genre = d.genres.firstOrNull()?.name,
            durationText = d.runtime?.takeIf { it > 0 }?.let { formatRuntime(it) },
            certification = ageRatings.movie(d.release_dates),
            trailerKey = trailerKey(d.videos),
        )
    }

    private suspend fun loadFeaturedSeries(pick: Pick): FeaturedItem? {
        val d = tmdb.tvDetails(pick.id, key, append = "images,content_ratings,external_ids,videos")
        val seasons = d.seasons.count { it.season_number > 0 }.takeIf { it > 0 } ?: d.number_of_seasons
        return FeaturedItem(
            item = CatalogItem(
                id = pick.id.toString(),
                imdbId = d.external_ids?.imdb_id,
                type = MediaType.TV,
                title = d.name,
                overview = d.overview,
                posterUrl = d.poster_path?.let(TmdbImages::poster),
                backdropUrl = d.backdrop_path?.let(TmdbImages::backdrop) ?: return null,
                year = d.first_air_date?.take(4)?.toIntOrNull(),
                rating = d.vote_average.toFloat(),
                genres = d.genres.map { it.name },
                releaseDate = d.first_air_date?.takeIf { it.isNotBlank() },
            ),
            badge = pick.badge,
            logoUrl = pickLogo(d.images),
            genre = d.genres.firstOrNull()?.name?.let(::tvGenreName),
            durationText = seasonsText(seasons),
            certification = ageRatings.tv(d.content_ratings),
            trailerKey = trailerKey(d.videos),
        )
    }

    private fun seasonsText(count: Int): String? = when {
        count <= 0 -> null
        count == 1 -> texts.get(StringsR.string.data_1_season)
        else -> texts.get(StringsR.string.data_season_count, count)
    }

    // =====================================================================================
    // Cabecera de las filas
    // =====================================================================================

    /** Logo, edad, duración y géneros; los ya vistos salen al momento, sin otra petición. */
    suspend fun titleFacts(item: CatalogItem): TitleFacts? {
        val id = item.id.toIntOrNull() ?: return null
        val cacheKey = "${item.key}:${Lang.current.code}"
        val needsOverview = item.overview.isBlank()
        factsCache.get(cacheKey)?.takeIf { !needsOverview || it.overview != null }?.let { return it }
        val extra = if (needsOverview) ",translations" else ""
        // Sin las imágenes "sin idioma": de los títulos conocidos hay cientos y aquí solo hace falta el logo.
        val languages = if (Lang.isEnglish) "en" else "es,en"
        val facts = try {
            if (item.type == MediaType.TV) {
                val d = tmdb.tvDetails(id, key, append = "images,content_ratings$extra", imageLanguages = languages)
                TitleFacts(
                    ageRating = ageRatings.tv(d.content_ratings),
                    duration = seasonsText(d.seasons.count { it.season_number > 0 && it.episode_count > 0 }.takeIf { it > 0 } ?: d.number_of_seasons),
                    genres = d.genres.map { tvGenreName(it.name) },
                    logoUrl = pickLogo(d.images),
                    overview = if (needsOverview) fallbackOverview(d.translations, Lang.current.code).orEmpty() else null,
                )
            } else {
                val d = tmdb.movieDetails(id, key, append = "images,release_dates$extra", imageLanguages = languages)
                TitleFacts(
                    ageRating = ageRatings.movie(d.release_dates),
                    duration = d.runtime?.takeIf { it > 0 }?.let { formatRuntime(it) },
                    genres = d.genres.map { it.name },
                    logoUrl = pickLogo(d.images),
                    overview = if (needsOverview) fallbackOverview(d.translations, Lang.current.code).orEmpty() else null,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return factsCache.get(cacheKey, expired = true) // Sin red la cabecera se queda como estaba.
        }
        factsCache.put(cacheKey, facts)
        return facts
    }

    private fun trailerKey(videos: TmdbVideosDto?): String? =
        Trailers.pick(videos?.results?.map { it.toVideoInfo() }.orEmpty(), Lang.current.code)

    private fun TmdbVideoDto.toVideoInfo() = VideoInfo(
        key = key,
        site = site,
        type = type,
        official = official,
        language = iso_639_1,
        country = iso_3166_1,
        name = name,
    )

    private fun readPicks(raw: String?, week: String): List<Pick>? {
        if (raw == null) return null
        val parts = raw.split('|')
        if (parts.size < 2 || parts[0] != week) return null
        return parts.drop(1).mapNotNull { token ->
            val (type, id, badge) = token.split(':').takeIf { it.size == 3 } ?: return@mapNotNull null
            Pick(
                type = runCatching { MediaType.valueOf(type) }.getOrNull() ?: return@mapNotNull null,
                id = id.toIntOrNull() ?: return@mapNotNull null,
                badge = runCatching { FeaturedBadge.valueOf(badge) }.getOrNull() ?: return@mapNotNull null,
            )
        }.takeIf { it.isNotEmpty() }
    }

    private fun writePicks(week: String, picks: List<Pick>) =
        week + "|" + picks.joinToString("|") { "${it.type.name}:${it.id}:${it.badge.name}" }

    private fun weekKey(): String {
        val c = Calendar.getInstance(Locale("es", "ES"))
        c.firstDayOfWeek = Calendar.MONDAY
        c.minimalDaysInFirstWeek = 4
        return "${c.get(Calendar.YEAR)}-W${c.get(Calendar.WEEK_OF_YEAR)}"
    }

    // =====================================================================================
    // =====================================================================================

    private data class Query(
        val genres: String? = null,
        val keyword: String? = null,
        val language: String? = null,
        val country: String? = null,
    )

    private data class Spec(val movie: Query?, val tv: Query?)

    private fun spec(category: Category): Spec = when (category) {
        Category.ACCLAIMED -> Spec(Query(), Query())
        Category.CLASSICS -> Spec(Query(), null)
        Category.YEARS -> Spec(Query(), Query())
        Category.DRAMAS -> Spec(Query("18"), Query("18"))
        Category.THRILLERS -> Spec(Query("53"), Query("9648"))
        Category.CRIME -> Spec(Query("80"), Query("80"))
        Category.ACTION -> Spec(Query("28"), Query("10759"))
        Category.BOOKS -> Spec(Query(keyword = "based on novel or book"), Query(keyword = "based on novel or book"))
        Category.COMEDY -> Spec(Query("35"), Query("35"))
        Category.HALLOWEEN -> Spec(Query(keyword = "halloween"), Query(keyword = "halloween"))
        Category.REALITY -> Spec(null, Query("10764"))
        Category.FANTASY -> Spec(Query("14"), Query("10765"))
        Category.SCIFI -> Spec(Query("878"), Query("10765"))
        Category.ANIMATION -> Spec(Query("16"), Query("16"))
        Category.ROMANCE -> Spec(Query("10749"), Query(keyword = "romance"))
        Category.FAMILY -> Spec(Query("10751"), Query("10751"))
        Category.ANIME -> Spec(Query("16", language = "ja"), Query("16", language = "ja"))
        Category.DOCUMENTARY -> Spec(Query("99"), Query("99"))
        Category.ASTROLOGY -> Spec(Query(keyword = "astrology"), Query(keyword = "astrology"))
        Category.STANDUP -> Spec(Query(keyword = "stand-up comedy"), Query(keyword = "stand-up comedy"))
        Category.MOODS -> Spec(null, null)
        Category.HORROR -> Spec(Query("27"), Query(keyword = "horror"))
        Category.SPANISH -> Spec(Query(country = "ES"), Query(country = "ES"))
        Category.ADVENTURE -> Spec(Query("12"), Query("10759"))
        Category.MYSTERY -> Spec(Query("9648"), Query("9648"))
        Category.KIDS -> Spec(Query("16,10751"), Query("10762"))
        Category.KOREAN -> Spec(Query(country = "KR"), Query(country = "KR"))
        Category.TRUE_CRIME -> Spec(Query("99,80"), Query("99,80"))
        Category.WAR_HISTORY -> Spec(Query("10752|36"), Query("10768"))
        Category.WESTERN -> Spec(Query("37"), Query("37"))
        Category.MUSIC -> Spec(Query("10402"), null)
    }

    suspend fun categoryRows(category: Category, filter: HomeFilter): List<CatalogRow> = coroutineScope {
        loaders(category, filter).mapIndexed { index, (title, load) ->
            async {
                runCatching {
                    val items = load(0).filter { it.posterUrl != null }.distinctBy { it.key }
                    CatalogRow(id = categoryRowId(category, index), title = title, items = items)
                }.getOrNull()
            }
        }.awaitAll().filterNotNull().filter { it.items.isNotEmpty() }
    }

    /** Catálogo infinito: tanda [step] (desde 1) de la fila [index] de la categoría. */
    suspend fun categoryRowPage(category: Category, filter: HomeFilter, index: Int, step: Int): List<CatalogItem> {
        val load = loaders(category, filter).getOrNull(index)?.second ?: return emptyList()
        return load(step).filter { it.posterUrl != null }.distinctBy { it.key }
    }

    /**
     * Filas de cada categoría. Cada una recibe la tanda (0 al abrir, 1, 2… con el catálogo infinito). Las que se
     * reparten las páginas de una misma búsqueda (1, 2 y 3) avanzan de [PAGE_STRIDE] en [PAGE_STRIDE] para no repetirse.
     */
    private fun loaders(category: Category, filter: HomeFilter): List<RowLoader> = when (category) {
        Category.MOODS -> moodRows(filter)
        Category.ACCLAIMED -> acclaimedRows(filter)
        Category.CLASSICS -> classicRows(filter)
        Category.YEARS -> yearRows(filter)
        else -> standardRows(category, filter)
    }

    private fun row(title: String, load: suspend (step: Int) -> List<CatalogItem>): RowLoader = title to load

    /** Página de una fila que comparte búsqueda con otras: la 1.ª, 2.ª o 3.ª de cada grupo de [PAGE_STRIDE]. */
    private fun shared(first: Int, step: Int) = first + PAGE_STRIDE * step

    private fun acclaimedRows(filter: HomeFilter): List<RowLoader> = when (filter) {
        HomeFilter.ALL -> listOf(
            row(texts.get(StringsR.string.data_top_rated)) { step ->
                mix(movies(Query(), acclaimed(500), shared(1, step)), series(Query(), acclaimed(150), shared(1, step)))
            },
            row(texts.get(StringsR.string.data_acclaimed_movies)) { step -> movies(Query(), acclaimed(500), shared(2, step)) },
            row(texts.get(StringsR.string.data_acclaimed_tv_shows)) { step -> series(Query(), acclaimed(150), shared(2, step)) },
            row(texts.get(StringsR.string.data_more_gems_to_discover)) { step ->
                mix(movies(Query(), acclaimed(500), shared(3, step)), series(Query(), acclaimed(150), shared(3, step)))
            },
        )
        HomeFilter.MOVIES -> listOf(
            row(texts.get(StringsR.string.data_acclaimed_movies)) { step -> movies(Query(), acclaimed(500), shared(1, step)) },
            row(texts.get(StringsR.string.data_more_acclaimed_movies)) { step -> movies(Query(), acclaimed(500), shared(2, step)) },
            row(texts.get(StringsR.string.data_gems_to_discover)) { step -> movies(Query(), acclaimed(500), shared(3, step)) },
        )
        HomeFilter.TV -> listOf(
            row(texts.get(StringsR.string.data_acclaimed_tv_shows)) { step -> series(Query(), acclaimed(150), shared(1, step)) },
            row(texts.get(StringsR.string.data_more_acclaimed_tv_shows)) { step -> series(Query(), acclaimed(150), shared(2, step)) },
            row(texts.get(StringsR.string.data_gems_to_discover)) { step -> series(Query(), acclaimed(150), shared(3, step)) },
        )
    }

    private fun classicRows(filter: HomeFilter): List<RowLoader> {
        if (filter == HomeFilter.TV) return emptyList()
        return listOf(
            row(texts.get(StringsR.string.data_classic_movies)) { step -> movies(Query(), CLASSIC_MOVIES, shared(1, step)) },
            row(texts.get(StringsR.string.data_more_classic_movies)) { step -> movies(Query(), CLASSIC_MOVIES, shared(2, step)) },
            row(texts.get(StringsR.string.data_classics_to_discover)) { step -> movies(Query(), CLASSIC_MOVIES, shared(3, step)) },
        )
    }

    /** Una fila por año reciente y luego por décadas, de lo más popular a lo menos (#33). */
    private fun yearRows(filter: HomeFilter): List<RowLoader> {
        val today = isoDate(Date())
        val year = today.take(4).toInt()
        return YearRanges.forYear(year).map { range ->
            val title = when {
                range.from == range.to -> range.from.toString()
                range.from == null -> texts.get(StringsR.string.data_years_before, range.to!! + 1)
                range.from % 10 == 0 && range.to == range.from + 9 ->
                    texts.get(StringsR.string.data_years_decade, if (range.from < 2000) range.from % 100 else range.from)
                else -> "${range.from}–${range.to}"
            }
            val movie = yearParams(range, today, movie = true)
            val tv = yearParams(range, today, movie = false)
            row(title) { step ->
                when (filter) {
                    HomeFilter.MOVIES -> movies(Query(), movie, 1 + step)
                    HomeFilter.TV -> series(Query(), tv, 1 + step)
                    HomeFilter.ALL -> mix(movies(Query(), movie, 1 + step), series(Query(), tv, 1 + step))
                }
            }
        }
    }

    private fun yearParams(range: YearRanges.Range, today: String, movie: Boolean): Map<String, String> {
        val field = if (movie) "primary_release_date" else "first_air_date"
        val end = range.to?.let { "$it-12-31" }?.let { if (it > today) today else it } ?: today
        return buildMap {
            put("sort_by", "popularity.desc")
            put("vote_count.gte", if (movie) "50" else "20")
            // Sin programas de tele: noticias, realities, culebrones ni talk shows (salían «The Tonight Show»…).
            if (!movie) put("without_genres", "10763,10764,10766,10767")
            range.from?.let { put("$field.gte", "$it-01-01") }
            put("$field.lte", end)
        }
    }

    private fun standardRows(category: Category, filter: HomeFilter): List<RowLoader> {
        val s = spec(category)
        val movie = s.movie.takeIf { filter != HomeFilter.TV }
        val tv = s.tv.takeIf { filter != HomeFilter.MOVIES }
        val rows = ArrayList<RowLoader>()
        val today = isoDate(Date())
        if (movie != null && tv != null) {
            rows += row(texts.get(StringsR.string.data_most_popular)) { step ->
                mix(movies(movie, POPULAR, shared(1, step)), series(tv, POPULAR, shared(1, step)))
            }
            rows += row(texts.get(StringsR.string.data_movies)) { step -> movies(movie, POPULAR, shared(2, step)) }
            rows += row(texts.get(StringsR.string.data_tv_shows)) { step -> series(tv, POPULAR, shared(2, step)) }
            rows += row(texts.get(StringsR.string.data_top_rated)) { step ->
                mix(movies(movie, topRated(500), 1 + step), series(tv, topRated(150), 1 + step))
            }
            rows += row(texts.get(StringsR.string.data_new_releases)) { step ->
                mix(movies(movie, newest(today, movie = true), 1 + step), series(tv, newest(today, movie = false), 1 + step))
            }
            rows += row(texts.get(StringsR.string.data_more_to_discover)) { step ->
                mix(movies(movie, POPULAR, shared(3, step)), series(tv, POPULAR, shared(3, step)))
            }
        } else if (movie != null) {
            rows += row(texts.get(StringsR.string.data_most_popular)) { step -> movies(movie, POPULAR, shared(1, step)) }
            rows += row(texts.get(StringsR.string.data_top_rated)) { step -> movies(movie, topRated(500), 1 + step) }
            rows += row(texts.get(StringsR.string.data_new_releases)) { step -> movies(movie, newest(today, movie = true), 1 + step) }
            rows += row(texts.get(StringsR.string.data_most_popular_60061e)) { step -> movies(movie, POPULAR, shared(2, step)) }
            rows += row(texts.get(StringsR.string.data_more_to_discover)) { step -> movies(movie, POPULAR, shared(3, step)) }
        } else if (tv != null) {
            rows += row(texts.get(StringsR.string.data_most_popular)) { step -> series(tv, POPULAR, shared(1, step)) }
            rows += row(texts.get(StringsR.string.data_top_rated)) { step -> series(tv, topRated(150), 1 + step) }
            rows += row(texts.get(StringsR.string.data_new_releases)) { step -> series(tv, newest(today, movie = false), 1 + step) }
            rows += row(texts.get(StringsR.string.data_most_popular_60061e)) { step -> series(tv, POPULAR, shared(2, step)) }
            rows += row(texts.get(StringsR.string.data_more_to_discover)) { step -> series(tv, POPULAR, shared(3, step)) }
        }
        return rows
    }

    private fun moodRows(filter: HomeFilter): List<RowLoader> {
        val moods = listOf(
            Triple(texts.get(StringsR.string.data_for_a_laugh), Query("35"), Query("35")),
            Triple(texts.get(StringsR.string.data_feel_the_emotion), Query("18,10749"), Query("18")),
            Triple(texts.get(StringsR.string.data_on_the_edge_of_your_seat), Query("53"), Query("9648|80")),
            Triple(texts.get(StringsR.string.data_for_a_scare), Query("27"), Query("9648,10765")),
            Triple(texts.get(StringsR.string.data_to_unwind), Query("16|10751"), Query("16|10751")),
            Triple(texts.get(StringsR.string.data_to_daydream), Query("14|12"), Query("10765")),
            Triple(texts.get(StringsR.string.data_food_for_thought), Query("99|36"), Query("99")),
        )
        return moods.map { (title, movie, tv) ->
            row(title) { step ->
                when (filter) {
                    HomeFilter.MOVIES -> movies(movie, POPULAR, 1 + step)
                    HomeFilter.TV -> series(tv, POPULAR, 1 + step)
                    HomeFilter.ALL -> mix(movies(movie, POPULAR, 1 + step), series(tv, POPULAR, 1 + step))
                }
            }
        }
    }

    private suspend fun movies(q: Query, extra: Map<String, String>, page: Int = 1): List<CatalogItem> {
        val p = params(q, extra, page) ?: return emptyList()
        return tmdb.discoverMovieQuery(key, p).results.map { it.toCatalogItem() }
    }

    private suspend fun series(q: Query, extra: Map<String, String>, page: Int = 1): List<CatalogItem> {
        val p = params(q, extra, page) ?: return emptyList()
        return tmdb.discoverTvQuery(key, p).results.map { it.toCatalogItem() }
    }

    private suspend fun params(q: Query, extra: Map<String, String>, page: Int): Map<String, String>? {
        val p = HashMap<String, String>()
        p["include_adult"] = "false"
        p["page"] = page.toString()
        q.genres?.let { p["with_genres"] = it }
        q.language?.let { p["with_original_language"] = it }
        q.country?.let { p["with_origin_country"] = it }
        q.keyword?.let { p["with_keywords"] = (keywordId(it) ?: return null).toString() }
        p.putAll(extra)
        return p
    }

    private suspend fun keywordId(name: String): Int? {
        keywordIds[name]?.let { return it }
        val results = tmdb.searchKeyword(key, name).results
        val id = (results.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: results.firstOrNull())?.id ?: return null
        keywordIds[name] = id
        return id
    }

    private fun mix(a: List<CatalogItem>, b: List<CatalogItem>): List<CatalogItem> {
        val out = ArrayList<CatalogItem>(a.size + b.size)
        for (i in 0 until maxOf(a.size, b.size)) {
            a.getOrNull(i)?.let { out += it }
            b.getOrNull(i)?.let { out += it }
        }
        return out
    }

    private fun topRated(minVotes: Int) = mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to minVotes.toString())

    private fun acclaimed(minVotes: Int) = topRated(minVotes) + ("vote_average.gte" to "7.5")

    private fun newest(today: String, movie: Boolean) = if (movie) {
        mapOf("sort_by" to "primary_release_date.desc", "primary_release_date.lte" to today, "vote_count.gte" to "20")
    } else {
        mapOf("sort_by" to "first_air_date.desc", "first_air_date.lte" to today, "vote_count.gte" to "10")
    }

    // =====================================================================================
    // Utilidades
    // =====================================================================================

    private fun pickLogo(images: TmdbImagesDto?): String? = TmdbImages.logo(images, Lang.current.code)

    private fun formatRuntime(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }

    private fun isoDate(date: Date): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)

    private companion object {
        val POPULAR = mapOf("sort_by" to "popularity.desc", "vote_count.gte" to "30")
        val CLASSIC_MOVIES = mapOf(
            "sort_by" to "popularity.desc",
            "primary_release_date.lte" to "1999-12-31",
            "vote_average.gte" to "8.0",
            "vote_count.gte" to "500",
        )
    }
}

/** Título de una fila de categoría y cómo cargar su tanda n (0 al abrir). */
private typealias RowLoader = Pair<String, suspend (step: Int) -> List<CatalogItem>>

/** Filas de una categoría que comparten búsqueda (páginas 1, 2 y 3). */
private const val PAGE_STRIDE = 3

internal fun categoryRowId(category: Category, index: Int) = "cat_${category.name}_$index"

/** (categoría, índice de fila) de un id de [categoryRowId]; null si no es una fila de categoría. */
internal fun parseCategoryRowId(id: String): Pair<Category, Int>? {
    if (!id.startsWith("cat_")) return null
    val index = id.substringAfterLast('_').toIntOrNull() ?: return null
    val name = id.removePrefix("cat_").substringBeforeLast('_')
    val category = Category.entries.firstOrNull { it.name == name } ?: return null
    return category to index
}
