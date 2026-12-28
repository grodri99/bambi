package com.shieldstream.tv.data.repository

import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import kotlinx.coroutines.CancellationException
import com.shieldstream.tv.model.Lang
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import com.shieldstream.tv.domain.SearchRanking
import com.shieldstream.tv.domain.StreamResults
import android.util.Log
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.CatalogDetails
import com.shieldstream.tv.model.CollectionDetails
import com.shieldstream.tv.model.CollectionRef
import com.shieldstream.tv.model.CreditScene
import com.shieldstream.tv.model.PlaybackInfo
import com.shieldstream.tv.model.Person
import com.shieldstream.tv.model.PersonDetails
import com.shieldstream.tv.model.Trailers
import com.shieldstream.tv.model.VideoInfo
import com.shieldstream.tv.model.WatchPick
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.domain.mapConcurrent
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.RowStyle
import com.shieldstream.tv.model.Season
import com.shieldstream.tv.model.ShowAiring
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.network.api.TorrentioApi
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.repository.streams.StreamSearch
import com.shieldstream.tv.data.repository.streams.englishTitle
import com.shieldstream.tv.network.dto.TmdbCastDto
import com.shieldstream.tv.network.dto.TmdbImagesDto
import com.shieldstream.tv.network.dto.TmdbMovieDetailDto
import com.shieldstream.tv.network.dto.TmdbSearchResultDto
import com.shieldstream.tv.network.dto.TmdbVideosDto
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CatalogRepositoryImpl @Inject constructor(
    private val tmdb: TmdbApi,
    private val torrentio: TorrentioApi,
    private val extras: HomeExtrasSource,
    private val store: TokenStore,
    private val settings: SettingsRepository,
    private val profiles: com.shieldstream.tv.domain.ProfileRepository,
    private val texts: Texts,
    /** Copia en disco del último Inicio (null en tests). */
    private val diskCache: HomeDiskCache? = null,
    /** Para las filas «Lo más visto» de Trakt (#17); null en tests. */
    private val trakt: TraktClient? = null,
    /** Estreno en casa de las películas recientes (null en tests: solo se mira la fecha de cines). */
    private val releaseChecker: HomeReleaseChecker? = null,
) : CatalogRepository {

    private val ageRatings = AgeRatings(texts)
    private val kids: Boolean get() = profiles.active.value.kids
    private val kidsMaxAge: Int get() = profiles.active.value.kidsMaxAge

    private class Cached(val at: Long, val value: Any)
    private val homeCache = ConcurrentHashMap<String, Cached>()
    private val homeLocks = ConcurrentHashMap<String, Mutex>()

    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var invalidatedAt = 0L

    override fun invalidateHome() {
        invalidatedAt = System.currentTimeMillis()
    }

    /** Guardado antes de [invalidateHome] y ya caducado: hay que esperar a la red. */
    private fun mustReload(savedAt: Long, now: Long) = savedAt < invalidatedAt && now - savedAt >= HOME_CACHE_MS
    // newKeySet() es de API 24 y la app admite desde la 21.
    private val refreshing: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /**
     * Memoria → disco → red.
     * - Menos de [HOME_CACHE_MS]: se usa tal cual.
     * - Hasta [HOME_STALE_MS]: se enseña al instante lo guardado y se actualiza por detrás (para la próxima vez).
     * - Más antiguo, o nada guardado: se espera a la red; si falla, se tira de lo guardado aunque sea viejo.
     */
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : List<*>> cachedHome(
        baseKey: String,
        readDisk: (HomeDiskCache, String) -> HomeDiskCache.Entry<T>?,
        writeDisk: (HomeDiskCache, String, T) -> Unit,
        load: suspend () -> T,
    ): T {
        // Los títulos y sinopsis dependen del idioma de la app.
        val cacheKey = "${baseKey}_${Lang.current.name}"
        return homeLocks.getOrPut(cacheKey) { Mutex() }.withLock {
            val now = System.currentTimeMillis()
            val hit = homeCache[cacheKey]
            if (hit != null && now - hit.at < HOME_CACHE_MS) return@withLock hit.value as T
            if (hit != null && now - hit.at < HOME_STALE_MS && !mustReload(hit.at, now)) {
                refreshInBackground(cacheKey, writeDisk, load)
                return@withLock hit.value as T
            }
            val disk = diskCache?.takeIf { hit == null }?.let { cache -> withContext(Dispatchers.IO) { readDisk(cache, cacheKey) } }
                ?.takeIf { it.value.isNotEmpty() }
            if (disk != null && now - disk.savedAt < HOME_STALE_MS && !mustReload(disk.savedAt, now)) {
                homeCache[cacheKey] = Cached(disk.savedAt, disk.value)
                if (now - disk.savedAt >= HOME_CACHE_MS) refreshInBackground(cacheKey, writeDisk, load)
                return@withLock disk.value
            }
            val fresh = try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val fallback = (hit?.value as T?) ?: disk?.value
                if (fallback != null && fallback.isNotEmpty()) return@withLock fallback
                throw e
            }
            if (fresh.isNotEmpty()) {
                homeCache[cacheKey] = Cached(System.currentTimeMillis(), fresh)
                diskCache?.let { cache -> withContext(Dispatchers.IO) { writeDisk(cache, cacheKey, fresh) } }
            }
            fresh
        }
    }

    private fun <T : List<*>> refreshInBackground(
        cacheKey: String,
        writeDisk: (HomeDiskCache, String, T) -> Unit,
        load: suspend () -> T,
    ) {
        if (!refreshing.add(cacheKey)) return
        refreshScope.launch {
            try {
                val fresh = load()
                if (fresh.isNotEmpty()) {
                    homeCache[cacheKey] = Cached(System.currentTimeMillis(), fresh)
                    diskCache?.let { writeDisk(it, cacheKey, fresh) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d("CatalogRepository", "Actualización en segundo plano de $cacheKey fallida: ${e.message}")
            } finally {
                refreshing.remove(cacheKey)
            }
        }
    }

    private suspend fun cachedRows(baseKey: String, load: suspend () -> List<CatalogRow>): List<CatalogRow> =
        cachedHome(baseKey, { c, k -> c.readRows(k) }, { c, k, v -> c.writeRows(k, v) }, load)

    private suspend fun cachedFeatured(baseKey: String, load: suspend () -> List<FeaturedItem>): List<FeaturedItem> =
        cachedHome(baseKey, { c, k -> c.readFeatured(k) }, { c, k, v -> c.writeFeatured(k, v) }, load)

    override suspend fun getFeatured(filter: HomeFilter): List<FeaturedItem> {
        val featured = if (kids) cachedFeatured("featured_kids${kidsMaxAge}_${filter.name}") { extras.kidsFeatured(filter, kidsMaxAge) }
        else cachedFeatured("featured_${filter.name}") { extras.featured(filter) }
        if (!settings.onlyReleasedEnabled) return featured
        val today = todayIso()
        return featured.filter { it.item.isReleased(today) }
    }

    override suspend fun getCategoryRows(category: Category, filter: HomeFilter): List<CatalogRow> =
        if (kids && category !in Category.KIDS_SAFE) emptyList() else extras.categoryRows(category, filter).onlyReleased()

    /** Quita lo que aún no se puede ver (Ajustes → «Solo lo ya estrenado»); la caché guarda todo y se filtra aquí. */
    private suspend fun List<CatalogRow>.onlyReleased(): List<CatalogRow> {
        val rows = if (!settings.onlyReleasedEnabled) this
        else map { row -> row.copy(items = releasedItems(row.items)) }.filter { it.items.isNotEmpty() }
        // El Top 10 se corta aquí, después de quitar lo que solo está en cines: antes salían 8 títulos o menos.
        return rows.map { row -> if (row.style == RowStyle.TOP10) row.copy(items = row.items.take(TOP_ROW_SIZE)) else row }
    }

    /**
     * Fuera lo que aún no se puede ver: estrenos futuros y, como en la portada, las películas que solo están en cines
     * (sin estreno digital, físico ni en TV).
     */
    private suspend fun releasedItems(items: List<CatalogItem>): List<CatalogItem> {
        val today = todayIso()
        val released = items.filter { it.isReleased(today) }
        return releaseChecker?.onlyAtHome(released, today, key) ?: released
    }

    private fun todayIso(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    private val key: String get() = store.tmdbKey.orEmpty()

    private val streamSearch = StreamSearch(tmdb, torrentio, store, settings, texts) { key }

    /**
     * Lo más visto en Trakt (`/movies|shows/watched/{period}`): cuenta reproducciones reales,
     * no la «popularidad» de TMDB. Las fichas se completan con TMDB (#17).
     */
    private suspend fun traktChart(type: MediaType, period: String, page: Int): List<CatalogItem> = coroutineScope {
        val client = trakt ?: return@coroutineScope emptyList()
        val (path, field) = if (type == MediaType.MOVIE) "movies" to "movie" else "shows" to "show"
        val response = client.get("/$path/watched/$period?page=$page&limit=$TMDB_PAGE_SIZE", null)
        if (!response.ok) throw IllegalStateException("Trakt ${response.code}")
        val ids = (response.body as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { element ->
            val media = (element as? kotlinx.serialization.json.JsonObject)?.get(field) as? kotlinx.serialization.json.JsonObject
            val tmdbIds = media?.get("ids") as? kotlinx.serialization.json.JsonObject
            (tmdbIds?.get("tmdb") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
        }.distinct()
        ids.mapConcurrent(concurrency = 4) { id -> runCatching { getItem(type, id.toString()) }.getOrNull() }
            .filterNotNull()
    }

    private class RowSpec(
        val id: String,
        val title: String,
        val style: RowStyle = RowStyle.POSTER,
        /** Carga una página (1, 2, 3…) de la fila; TMDB devuelve 20 títulos por página. */
        /** Páginas al cargar el Inicio si son menos que las de Ajustes (filas que cuestan una petición por título). */
        val initialPages: Int? = null,
        val load: suspend (page: Int) -> List<CatalogItem>,
    )

    /** Filas que pueden seguir cargando páginas (catálogo infinito) y cuántas trae ya el Inicio. */
    override fun pageableRows(filter: HomeFilter, maxItems: Int): Map<String, Int> {
        val pages = homePages(maxItems)
        return specsFor(filter, pages)
            .filter { it.style == RowStyle.POSTER }
            .associate { it.id to (it.initialPages?.coerceAtMost(pages) ?: pages) }
    }

    override suspend fun loadMoreRow(filter: HomeFilter, rowId: String, page: Int, maxItems: Int): List<CatalogItem>? {
        if (page > MAX_ENDLESS_PAGES) return null
        // Filas de una categoría (Por años, Aclamadas…): tanda page - 1, sin repetir las de las otras filas.
        parseCategoryRowId(rowId)?.let { (category, index) ->
            if (kids && category !in Category.KIDS_SAFE) return null
            val items = extras.categoryRowPage(category, filter, index, step = page - 1).ifEmpty { return null }
            return if (settings.onlyReleasedEnabled) releasedItems(items) else items
        }
        val spec = specsFor(filter, homePages(maxItems)).firstOrNull { it.id == rowId && it.style == RowStyle.POSTER }
            ?: return null
        val items = spec.load(page).ifEmpty { return null }.filter { it.posterUrl != null }
        return if (settings.onlyReleasedEnabled) releasedItems(items) else items
    }

    private fun homePages(maxItems: Int) = ((maxItems + TMDB_PAGE_SIZE - 1) / TMDB_PAGE_SIZE).coerceIn(1, MAX_HOME_PAGES)

    private fun specsFor(filter: HomeFilter, pages: Int): List<RowSpec> = if (kids) kidsRowsFor(filter, pages) else rowsFor(filter)

    override suspend fun getHome(filter: HomeFilter, maxItems: Int): List<CatalogRow> {
        // Las páginas que hacen falta para llenar cada fila con el máximo elegido en Ajustes (20 por página).
        val pages = homePages(maxItems)
        val rows = if (kids) cachedRows("home_kids${kidsMaxAge}_${filter.name}_p$pages") { loadHome(kidsRowsFor(filter, pages), pages) }
        else cachedRows("home_${filter.name}_p$pages") { loadHome(rowsFor(filter), pages) }
        return rows.onlyReleased()
    }

    private suspend fun loadHome(specs: List<RowSpec>, pages: Int): List<CatalogRow> = coroutineScope {
        if (key.isBlank()) throw IllegalStateException(texts.get(StringsR.string.data_tmdb_key_missing_add_it_in_settings))
        specs
            .map { spec ->
                async {
                    runCatching {
                        val pageCount = if (spec.style == RowStyle.TOP10) 1 else spec.initialPages?.coerceAtMost(pages) ?: pages
                        val items = (1..pageCount)
                            .map { page ->
                                // La primera página es obligatoria; si falla una de las siguientes, la fila se queda con lo que haya.
                                async { if (page == 1) spec.load(page) else runCatching { spec.load(page) }.getOrDefault(emptyList()) }
                            }
                            .awaitAll()
                            .flatten()
                            .distinctBy { it.type to it.id }
                            .filter { it.posterUrl != null }
                        CatalogRow(spec.id, spec.title, items, spec.style)
                    }.getOrNull()
                }
            }
            .awaitAll()
            .filterNotNull()
            .filter { it.items.isNotEmpty() }
    }

    private suspend fun popularTv(page: Int): List<CatalogItem> =
        tmdb.popularTv(key, page = page).results.filter { it.isPopularSeries(Lang.current.code) }.map { it.toCatalogItem() }

    private fun rowsFor(filter: HomeFilter): List<RowSpec> = when (filter) {
        HomeFilter.ALL -> listOf(
            RowSpec("top10_movies", texts.get(StringsR.string.data_top_10_movies_week), RowStyle.TOP10) { page -> tmdb.trendingMovies(key, page = page).results.map { it.toCatalogItem() } },
            RowSpec("popular_movies", texts.get(StringsR.string.data_popular_movies)) { page -> tmdb.popularMovies(key, page = page).results.map { it.toCatalogItem() } },
            RowSpec("popular_tv", texts.get(StringsR.string.data_popular_tv_shows)) { page -> popularTv(page) },
            RowSpec("top10_tv", texts.get(StringsR.string.data_top_10_tv_shows_week), RowStyle.TOP10) { page -> tmdb.trendingTv(key, page = page).results.map { it.toCatalogItem() } },
            RowSpec("watched_movies_month", texts.get(StringsR.string.data_most_watched_movies_month), initialPages = MAX_TRAKT_CHART_PAGES) { page -> traktChart(MediaType.MOVIE, "monthly", page) },
            RowSpec("watched_tv_month", texts.get(StringsR.string.data_most_watched_tv_month), initialPages = MAX_TRAKT_CHART_PAGES) { page -> traktChart(MediaType.TV, "monthly", page) },
            RowSpec("now_playing", texts.get(StringsR.string.data_now_in_theaters)) { page -> tmdb.nowPlayingMovies(key, page = page).results.map { it.toCatalogItem() } },
            RowSpec("action", texts.get(StringsR.string.data_action)) { page -> tmdb.discoverMovies(key, "28", page = page).results.map { it.toCatalogItem() } },
            RowSpec("scifi", texts.get(StringsR.string.data_sci_fi)) { page -> tmdb.discoverMovies(key, "878", page = page).results.map { it.toCatalogItem() } },
            RowSpec("comedy", texts.get(StringsR.string.data_comedies)) { page -> tmdb.discoverMovies(key, "35", page = page).results.map { it.toCatalogItem() } },
            RowSpec("top_movies", texts.get(StringsR.string.data_acclaimed_movies)) { page -> tmdb.topRatedMovies(key, page = page).results.map { it.toCatalogItem() } },
            RowSpec("top_tv", texts.get(StringsR.string.data_acclaimed_tv_shows)) { page -> tmdb.topRatedTv(key, page = page).results.map { it.toCatalogItem() } },
        )
        HomeFilter.MOVIES -> listOf(
            RowSpec("m_top10", texts.get(StringsR.string.data_top_10_movies_week), RowStyle.TOP10) { page -> tmdb.trendingMovies(key, page = page).results.map { it.toCatalogItem() } },
            RowSpec("m_popular", texts.get(StringsR.string.data_popular)) { page -> tmdb.popularMovies(key, page = page).results.map { it.toCatalogItem() } },
            RowSpec("m_watched_month", texts.get(StringsR.string.data_most_watched_month), initialPages = MAX_TRAKT_CHART_PAGES) { page -> traktChart(MediaType.MOVIE, "monthly", page) },
            RowSpec("m_watched_all", texts.get(StringsR.string.data_most_watched_all), initialPages = MAX_TRAKT_CHART_PAGES) { page -> traktChart(MediaType.MOVIE, "all", page) },
            RowSpec("m_now", texts.get(StringsR.string.data_now_in_theaters)) { page -> tmdb.nowPlayingMovies(key, page = page).results.map { it.toCatalogItem() } },
            RowSpec("m_action", texts.get(StringsR.string.data_action)) { page -> tmdb.discoverMovies(key, "28", page = page).results.map { it.toCatalogItem() } },
            RowSpec("m_scifi", texts.get(StringsR.string.data_sci_fi)) { page -> tmdb.discoverMovies(key, "878", page = page).results.map { it.toCatalogItem() } },
            RowSpec("m_thriller", "Thriller") { page -> tmdb.discoverMovies(key, "53", page = page).results.map { it.toCatalogItem() } },
            RowSpec("m_horror", texts.get(StringsR.string.data_horror)) { page -> tmdb.discoverMovies(key, "27", page = page).results.map { it.toCatalogItem() } },
            RowSpec("m_comedy", texts.get(StringsR.string.data_comedies)) { page -> tmdb.discoverMovies(key, "35", page = page).results.map { it.toCatalogItem() } },
            RowSpec("m_animation", texts.get(StringsR.string.data_animation)) { page -> tmdb.discoverMovies(key, "16", page = page).results.map { it.toCatalogItem() } },
            RowSpec("m_top", texts.get(StringsR.string.data_critically_acclaimed)) { page -> tmdb.topRatedMovies(key, page = page).results.map { it.toCatalogItem() } },
        )
        HomeFilter.TV -> listOf(
            RowSpec("t_top10", texts.get(StringsR.string.data_top_10_tv_shows_week), RowStyle.TOP10) { page -> tmdb.trendingTv(key, page = page).results.map { it.toCatalogItem() } },
            RowSpec("t_popular", texts.get(StringsR.string.data_popular)) { page -> popularTv(page) },
            RowSpec("t_watched_month", texts.get(StringsR.string.data_most_watched_month), initialPages = MAX_TRAKT_CHART_PAGES) { page -> traktChart(MediaType.TV, "monthly", page) },
            RowSpec("t_watched_all", texts.get(StringsR.string.data_most_watched_all), initialPages = MAX_TRAKT_CHART_PAGES) { page -> traktChart(MediaType.TV, "all", page) },
            RowSpec("t_drama", "Dramas") { page -> tmdb.discoverTv(key, "18", page = page).results.map { it.toCatalogItem() } },
            RowSpec("t_crime", texts.get(StringsR.string.data_crime)) { page -> tmdb.discoverTv(key, "80", page = page).results.map { it.toCatalogItem() } },
            RowSpec("t_scifi", texts.get(StringsR.string.data_sci_fi_fantasy)) { page -> tmdb.discoverTv(key, "10765", page = page).results.map { it.toCatalogItem() } },
            RowSpec("t_action", texts.get(StringsR.string.data_action_adventure)) { page -> tmdb.discoverTv(key, "10759", page = page).results.map { it.toCatalogItem() } },
            RowSpec("t_comedy", texts.get(StringsR.string.data_comedies)) { page -> tmdb.discoverTv(key, "35", page = page).results.map { it.toCatalogItem() } },
            RowSpec("t_animation", texts.get(StringsR.string.data_animation)) { page -> tmdb.discoverTv(key, "16", page = page).results.map { it.toCatalogItem() } },
            RowSpec("t_top", texts.get(StringsR.string.data_critically_acclaimed)) { page -> tmdb.topRatedTv(key, page = page).results.map { it.toCatalogItem() } },
        )
    }

    override suspend fun trending(): List<CatalogItem> =
        if (kids) kidsMovies(mapOf()).take(20)
        else tmdb.trendingAll(key).results.mapNotNull { it.toCatalogItemOrNull() }.filter { it.posterUrl != null }
            .let { items -> if (settings.onlyReleasedEnabled) releasedItems(items) else items }

    override suspend fun search(query: String): List<CatalogItem> = coroutineScope {
        // TMDB solo busca palabras enteras: con "los mi" encuentra "Los novios de mi madre" pero no "Los Minions".
        // Si la última palabra está a medias, se piden también los títulos de lo escrito antes ("los") y se
        // quedan los que encajan como prefijo; luego todo se ordena: primero lo que empieza como lo escrito.
        val tokens = SearchRanking.tokens(query)
        val head = tokens.dropLast(1).joinToString(" ")
        val partial = tokens.size >= 2 && tokens.last().length < SearchRanking.PARTIAL_WORD_MAX
        val full = async { tmdb.search(key, query).results }
        val completions = if (partial && head.isNotBlank()) {
            (1..SearchRanking.COMPLETION_PAGES).map { page ->
                async { runCatching { tmdb.search(key, head, page).results }.getOrDefault(emptyList()) }
            }
        } else {
            emptyList()
        }
        val direct = full.await()
        val completed = completions.awaitAll().flatten().filter { SearchRanking.score(it.title ?: it.name.orEmpty(), tokens) > 0 }
        SearchRanking.rank(direct + completed, tokens) { it.title ?: it.name.orEmpty() }
            .distinctBy { it.media_type + it.id }
            .filter { !kids || it.genre_ids.any { g -> g in KIDS_GENRES } }
            .mapNotNull { it.toCatalogItemOrNull() } // descarta personas
            .filter { it.posterUrl != null }
    }

    override suspend fun searchOutsideKids(query: String): List<CatalogItem> {
        if (!kids) return emptyList()
        return tmdb.search(key, query).results
            .filter { it.genre_ids.none { g -> g in KIDS_GENRES } }
            .mapNotNull { it.toCatalogItemOrNull() }
            .filter { it.posterUrl != null }
    }

    private suspend fun kidsMovies(extra: Map<String, String>, genres: String = "16|10751"): List<CatalogItem> =
        tmdb.discoverMovieQuery(
            key,
            mapOf(
                "with_genres" to genres,
                "certification_country" to "US",
                "certification.lte" to com.shieldstream.tv.model.KidsAge.usCertification(kidsMaxAge),
                "include_adult" to "false",
                "sort_by" to "popularity.desc",
            ) + extra,
        ).results.map { it.toCatalogItem() }

    private suspend fun kidsTv(extra: Map<String, String>, genres: String = "10762"): List<CatalogItem> =
        tmdb.discoverTvQuery(
            key,
            mapOf("with_genres" to genres, "include_adult" to "false", "sort_by" to "popularity.desc") + extra,
        ).results.map { it.toCatalogItem() }

    private fun kidsRowsFor(filter: HomeFilter, pages: Int): List<RowSpec> {
        // Las filas "Más…" siguen donde acaban las otras para no repetir títulos.
        fun p(page: Int) = mapOf("page" to page.toString())
        fun more(page: Int) = mapOf("page" to (pages + page).toString())
        val topRated = mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "300")
        val movies = listOf(
            RowSpec("k_movies", texts.get(StringsR.string.data_kids_movies)) { page -> kidsMovies(p(page)) },
            RowSpec("k_animation", texts.get(StringsR.string.data_animation)) { page -> kidsMovies(p(page), genres = "16") },
            RowSpec("k_family", texts.get(StringsR.string.data_for_the_whole_family)) { page -> kidsMovies(mapOf("certification.lte" to "G") + p(page), genres = "10751") },
            RowSpec("k_top_movies", texts.get(StringsR.string.data_top_rated)) { page -> kidsMovies(topRated + p(page)) },
            RowSpec("k_more_movies", texts.get(StringsR.string.data_more_movies)) { page -> kidsMovies(more(page)) },
        )
        val shows = listOf(
            RowSpec("k_tv", texts.get(StringsR.string.data_kids_shows)) { page -> kidsTv(p(page)) },
            RowSpec("k_cartoons", texts.get(StringsR.string.data_cartoons)) { page -> kidsTv(p(page), genres = "10762,16") },
            RowSpec("k_more_tv", texts.get(StringsR.string.data_more_shows)) { page -> kidsTv(more(page)) },
        )
        return when (filter) {
            HomeFilter.ALL -> listOf(movies[0], shows[0], movies[1], shows[1], movies[2], movies[3], shows[2])
            HomeFilter.MOVIES -> movies
            HomeFilter.TV -> shows
        }
    }

    override suspend fun titleFacts(item: CatalogItem) = extras.titleFacts(item)

    override suspend fun getDetails(item: CatalogItem): CatalogDetails {
        val id = item.id.toIntOrNull() ?: return CatalogDetails(item)
        return if (item.type == MediaType.TV) {
            val d = tmdb.tvDetails(id, key, append = "images,external_ids,translations,aggregate_credits,videos,content_ratings")
            CatalogDetails(
                item = item.copy(
                    imdbId = d.external_ids?.imdb_id ?: item.imdbId,
                    overview = d.overview.ifBlank { item.overview }.ifBlank { fallbackOverview(d.translations, Lang.current.code).orEmpty() },
                    backdropUrl = d.backdrop_path?.let { backdrop(it) } ?: item.backdropUrl,
                ),
                logoUrl = pickLogo(d.images),
                originalTitle = englishTitle(d.translations) ?: d.original_name,
                runtimeMinutes = d.episode_run_time.firstOrNull(),
                ageRating = ageRatings.tv(d.content_ratings),
                genres = d.genres.map { tvGenreName(it.name) },
                tagline = d.tagline?.takeIf { it.isNotBlank() },
                seasons = d.seasons
                    .filter { it.season_number > 0 && it.episode_count > 0 }
                    .map { Season(it.season_number, it.name.ifBlank { texts.get(StringsR.string.data_season_name, it.season_number) }, it.episode_count) },
                latestEpisode = d.last_episode_to_air?.toEpisode(),
                nextEpisode = d.next_episode_to_air?.toEpisode(),
                cast = (d.aggregate_credits ?: d.credits)?.cast.orEmpty().toPeople(),
                directors = d.created_by.map { Person(it.id, it.name, null, it.profile_path?.let(TmdbImages::profile)) },
                trailerKey = d.videos.trailers().firstOrNull(),
                trailerKeys = d.videos.trailers(),
                foreignTrailerKeys = d.videos.foreignTrailers(),
            )
        } else {
            val d = tmdb.movieDetails(id, key, append = "images,translations,credits,videos,release_dates,keywords")
            CatalogDetails(
                item = item.copy(
                    imdbId = d.imdb_id ?: item.imdbId,
                    overview = d.overview.ifBlank { item.overview }.ifBlank { fallbackOverview(d.translations, Lang.current.code).orEmpty() },
                    backdropUrl = d.backdrop_path?.let { backdrop(it) } ?: item.backdropUrl,
                ),
                logoUrl = pickLogo(d.images),
                originalTitle = englishTitle(d.translations) ?: d.original_title,
                runtimeMinutes = d.runtime?.takeIf { it > 0 },
                ageRating = ageRatings.movie(d.release_dates),
                genres = d.genres.map { it.name },
                tagline = d.tagline?.takeIf { it.isNotBlank() },
                cast = d.credits?.cast.orEmpty().toPeople(),
                directors = d.credits?.crew.orEmpty().filter { it.job == "Director" }.distinctBy { it.id }
                    .map { Person(it.id, it.name, null, it.profile_path?.let(TmdbImages::profile)) },
                trailerKey = d.videos.trailers().firstOrNull(),
                trailerKeys = d.videos.trailers(),
                foreignTrailerKeys = d.videos.foreignTrailers(),
                collection = d.belongs_to_collection?.takeIf { it.id > 0 }?.let { CollectionRef(it.id, it.name) },
                creditScene = d.creditScene(),
            )
        }
    }

    private fun TmdbMovieDetailDto.creditScene() = CreditScene.of(keywords?.keywords.orEmpty().map { it.id })

    override suspend fun whatToWatch(pick: WatchPick, listed: Set<String>, seen: (CatalogItem) -> Boolean): List<CatalogItem> = coroutineScope {
        val today = todayIso()
        val movies = WatchPicker.movies(pick, today).map { params -> async { runCatching { tmdb.discoverMovieQuery(key, params).results.map { it.toCatalogItem() } } } }
        val series = WatchPicker.series(pick, today).map { params -> async { runCatching { tmdb.discoverTvQuery(key, params).results.map { it.toCatalogItem() } } } }
        val results = (movies + series).awaitAll()
        // Con que conteste una basta; si no contesta ninguna es que no hay red.
        if (results.none { it.isSuccess }) throw results.first().exceptionOrNull() ?: IllegalStateException()
        val found = results.map { it.getOrDefault(emptyList()) }
            .map { items -> if (settings.onlyReleasedEnabled) releasedItems(items) else items }
        WatchPicker.choose(found, pick, day = (System.currentTimeMillis() / 86_400_000L).toInt(), listed, seen)
    }

    override suspend fun playbackInfo(type: MediaType, id: String, season: Int?, episode: Int?): PlaybackInfo? = coroutineScope {
        val tmdbId = id.toIntOrNull() ?: return@coroutineScope null
        if (type == MediaType.MOVIE) {
            val d = tmdb.movieDetails(tmdbId, key, append = "images,translations,credits,keywords")
            return@coroutineScope PlaybackInfo(
                logoUrl = pickLogo(d.images),
                overview = d.overview.ifBlank { fallbackOverview(d.translations, Lang.current.code).orEmpty() },
                cast = d.credits?.cast.orEmpty().toPeople(),
                creditScene = d.creditScene(),
            )
        }
        val chapter = async {
            if (season == null || episode == null) null else runCatching { tmdb.tvEpisode(tmdbId, season, episode, key) }.getOrNull()
        }
        val show = tmdb.tvDetails(tmdbId, key, append = "images,translations,aggregate_credits")
        val credits = chapter.await()?.credits
        PlaybackInfo(
            logoUrl = pickLogo(show.images),
            overview = chapter.await()?.overview.orEmpty()
                .ifBlank { show.overview }
                .ifBlank { fallbackOverview(show.translations, Lang.current.code).orEmpty() },
            // Los invitados llevan su propio orden, que sigue al de los fijos.
            cast = (credits?.cast.orEmpty().toPeople() + credits?.guest_stars.orEmpty().toPeople())
                .distinctBy { it.id }
                .ifEmpty { show.aggregate_credits?.cast.orEmpty().toPeople() }
                .take(MAX_CAST),
        )
    }

    private fun List<TmdbCastDto>.toPeople(): List<Person> = sortedBy { it.order }
        .distinctBy { it.id }
        .take(MAX_CAST)
        .map { c ->
            val role = c.character?.takeIf { it.isNotBlank() } ?: c.roles.firstNotNullOfOrNull { r -> r.character?.takeIf { it.isNotBlank() } }
            Person(c.id, c.name, role, c.profile_path?.let(TmdbImages::profile))
        }

    private fun TmdbVideosDto?.videoInfos(): List<VideoInfo> = this?.results.orEmpty()
        .map { VideoInfo(it.key, it.site, it.type, it.official, it.iso_639_1, it.iso_3166_1, it.name) }

    private fun TmdbVideosDto?.foreignTrailers(): Set<String> =
        Trailers.foreign(videoInfos(), trailers(), if (Lang.isEnglish) "en" else "es")

    private fun TmdbVideosDto?.trailers(): List<String> = videoInfos()
        .let { Trailers.rank(it, if (Lang.isEnglish) "en" else "es") }
        .take(MAX_TRAILERS)

    override suspend fun getCollection(id: Int): CollectionDetails {
        val c = tmdb.collection(id, key)
        return CollectionDetails(
            id = c.id,
            name = c.name,
            overview = c.overview,
            backdropUrl = c.backdrop_path?.let(TmdbImages::backdrop),
            parts = c.parts
                .map { it.copy(media_type = it.media_type.ifBlank { "movie" }) }
                .sortedBy { (it.release_date ?: it.first_air_date).orEmpty().ifBlank { "9999" } }
                .mapNotNull { it.toCatalogItemOrNull() }
                .filter { it.posterUrl != null },
        )
    }

    override suspend fun getPerson(id: Int): PersonDetails {
        val p = tmdb.person(id, key)
        val credits = p.combined_credits
        val cast = credits?.cast.orEmpty().map { it to it.popularity }
        val crew = credits?.crew.orEmpty()
            .filter { it.job == "Director" || it.job == "Creator" || it.job == "Screenplay" || it.job == "Writer" }
            .map {
                TmdbSearchResultDto(
                    id = it.id, media_type = it.media_type, title = it.title, name = it.name, overview = it.overview,
                    poster_path = it.poster_path, backdrop_path = it.backdrop_path, release_date = it.release_date,
                    first_air_date = it.first_air_date, vote_average = it.vote_average, vote_count = it.vote_count,
                    genre_ids = it.genre_ids, popularity = it.popularity,
                ) to it.popularity
            }
        val items = (cast + crew)
            .filter { (dto, _) -> !kids || dto.genre_ids.any { g -> g in KIDS_GENRES } }
            // Talk shows y apariciones sueltas hunden la lista: se ordena por votos y popularidad.
            .sortedByDescending { (dto, pop) -> dto.vote_count * 0.01 + pop }
            .mapNotNull { (dto, _) -> dto.toCatalogItemOrNull() }
            .filter { it.posterUrl != null }
            .distinctBy { it.key }
            .take(MAX_PERSON_CREDITS)
        return PersonDetails(
            person = Person(p.id, p.name, null, p.profile_path?.let(TmdbImages::profile)),
            biography = p.biography,
            department = p.known_for_department,
            birthday = p.birthday,
            placeOfBirth = p.place_of_birth,
            knownFor = items,
        )
    }

    override suspend fun similar(item: CatalogItem): List<CatalogItem> {
        val id = item.id.toIntOrNull() ?: return emptyList()
        val kind = if (item.type == MediaType.TV) "tv" else "movie"
        suspend fun load(list: String) = tmdb.related(kind, id, list, key).results
            .map { it.copy(media_type = it.media_type.ifBlank { kind }) }
            .filter { !kids || it.genre_ids.any { g -> g in KIDS_GENRES } }
            .mapNotNull { it.toCatalogItemOrNull() }
            .filter { it.posterUrl != null && it.key != item.key }
        val items = load("recommendations").ifEmpty { load("similar") }.distinctBy { it.key }
        return if (settings.onlyReleasedEnabled) releasedItems(items) else items
    }

    override fun homeRowTitles(filter: HomeFilter): List<Pair<String, String>> =
        specsFor(filter, pages = 1).map { it.id to it.title }

    private val itemCache = ConcurrentHashMap<String, CatalogItem>()

    override suspend fun getItem(type: MediaType, id: String): CatalogItem? {
        val cacheKey = "${type.name}_$id"
        itemCache[cacheKey]?.let { return it }
        val tmdbId = id.toIntOrNull() ?: return null
        val item = if (type == MediaType.TV) {
            val d = tmdb.tvDetails(tmdbId, key, append = "external_ids")
            CatalogItem(
                id = id,
                imdbId = d.external_ids?.imdb_id,
                type = MediaType.TV,
                title = d.name,
                overview = d.overview,
                posterUrl = d.poster_path?.let { poster(it) },
                backdropUrl = d.backdrop_path?.let { backdrop(it) },
                year = d.first_air_date?.take(4)?.toIntOrNull(),
                rating = d.vote_average.toFloat(),
                genres = d.genres.map { it.name },
            )
        } else {
            val d = tmdb.movieDetails(tmdbId, key, append = "")
            CatalogItem(
                id = id,
                imdbId = d.imdb_id,
                type = MediaType.MOVIE,
                title = d.title,
                overview = d.overview,
                posterUrl = d.poster_path?.let { poster(it) },
                backdropUrl = d.backdrop_path?.let { backdrop(it) },
                year = d.release_date?.take(4)?.toIntOrNull(),
                rating = d.vote_average.toFloat(),
                genres = d.genres.map { it.name },
            )
        }
        itemCache[cacheKey] = item
        return item
    }

    private class CachedAiring(val at: Long, val value: ShowAiring)
    private val airingCache = ConcurrentHashMap<String, CachedAiring>()
    private val airingLocks = ConcurrentHashMap<String, Mutex>()

    override suspend fun getShowAiring(id: String): ShowAiring? {
        val tmdbId = id.toIntOrNull() ?: return null
        return airingLocks.getOrPut(id) { Mutex() }.withLock {
            airingCache[id]?.takeIf { System.currentTimeMillis() - it.at < AIRING_CACHE_MS }?.let { return@withLock it.value }
            val d = tmdb.tvDetails(tmdbId, key, append = "external_ids")
            val item = CatalogItem(
                id = id,
                imdbId = d.external_ids?.imdb_id,
                type = MediaType.TV,
                title = d.name,
                overview = d.overview,
                posterUrl = d.poster_path?.let { poster(it) },
                backdropUrl = d.backdrop_path?.let { backdrop(it) },
                year = d.first_air_date?.take(4)?.toIntOrNull(),
                rating = d.vote_average.toFloat(),
                genres = d.genres.map { it.name },
            )
            ShowAiring(
                item = item,
                latestEpisode = d.last_episode_to_air?.toEpisode(),
                nextEpisode = d.next_episode_to_air?.toEpisode(),
                seasons = d.seasons
                    .filter { it.season_number > 0 && it.episode_count > 0 }
                    .map { Season(it.season_number, it.name, it.episode_count) },
            ).also {
                itemCache["TV_$id"] = item
                airingCache[id] = CachedAiring(System.currentTimeMillis(), it)
            }
        }
    }

    private class CachedEpisodes(val at: Long, val value: List<Episode>)
    private val episodesCache = ConcurrentHashMap<String, CachedEpisodes>()
    private val episodeLocks = ConcurrentHashMap<String, Mutex>()

    override suspend fun getEpisodes(item: CatalogItem, season: Int): List<Episode> {
        val id = item.id.toIntOrNull() ?: return emptyList()
        val cacheKey = "$id:$season"
        return episodeLocks.getOrPut(cacheKey) { Mutex() }.withLock {
            episodesCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.at < AIRING_CACHE_MS }?.let { return@withLock it.value }
            tmdb.tvSeason(id, season, key).episodes.mapNotNull { it.toEpisode(defaultSeason = season) }
                .also { episodes -> if (episodes.isNotEmpty()) episodesCache[cacheKey] = CachedEpisodes(System.currentTimeMillis(), episodes) }
        }
    }

    private fun com.shieldstream.tv.network.dto.TmdbEpisodeDto.toEpisode(defaultSeason: Int? = null): Episode? {
        val seasonNumber = season_number.takeIf { it > 0 } ?: defaultSeason ?: return null
        if (episode_number <= 0) return null
        return Episode(
            season = seasonNumber,
            number = episode_number,
            title = name.ifBlank { texts.get(StringsR.string.data_episode_name, episode_number) },
            overview = overview,
            stillUrl = still_path?.let { TmdbImages.still(it) },
            runtimeMinutes = runtime,
            airDate = air_date,
            rating = vote_average.toFloat().takeIf { vote_count >= MIN_EPISODE_VOTES && it > 0f },
        )
    }

    /** Las fuentes de un título: cada buscador está en `streams/` ([StreamSearch]). */
    override fun getStreams(item: CatalogItem, episode: Episode?): Flow<StreamResults> = streamSearch.streams(item, episode)

    private fun pickLogo(images: TmdbImagesDto?): String? = TmdbImages.logo(images, Lang.current.code)

    private fun poster(path: String) = TmdbImages.poster(path)
    private fun backdrop(path: String) = TmdbImages.backdrop(path)

    private companion object {
        /** Cada título de Trakt pide su ficha a TMDB: al abrir el Inicio, 2 páginas (40) por fila. */
        private const val MAX_TRAKT_CHART_PAGES = 2
        val KIDS_GENRES = setOf(16, 10751, 10762)
        const val MAX_CAST = 20
        /** Con menos votos la nota de un capítulo no dice nada. */
        const val MIN_EPISODE_VOTES = 5
        const val MAX_TRAILERS = 8
        const val MAX_PERSON_CREDITS = 40
    }
}

private const val HOME_CACHE_MS = 30 * 60 * 1000L
/** Hasta cuándo lo guardado en disco se enseña al abrir mientras se actualiza por detrás. */
private const val HOME_STALE_MS = 24 * 60 * 60 * 1000L
private const val TMDB_PAGE_SIZE = 20
private const val TOP_ROW_SIZE = 10
/** 5 páginas = 100 títulos, el máximo de "Elementos por fila de Inicio". */
private const val MAX_HOME_PAGES = 5
/** Tope del catálogo infinito: 50 páginas de 20 (1000 títulos) por fila. */
private const val MAX_ENDLESS_PAGES = 50

private const val AIRING_CACHE_MS = 6 * 60 * 60 * 1000L
