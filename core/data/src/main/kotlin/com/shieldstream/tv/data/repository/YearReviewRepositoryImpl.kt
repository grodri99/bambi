package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.domain.YearReviewRepository
import com.shieldstream.tv.domain.mapConcurrent
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Person
import com.shieldstream.tv.model.YearGenre
import com.shieldstream.tv.model.YearPerson
import com.shieldstream.tv.model.YearPlay
import com.shieldstream.tv.model.YearReview
import com.shieldstream.tv.model.YearStats
import com.shieldstream.tv.model.YearTitle
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.network.dto.TmdbCastDto
import com.shieldstream.tv.network.tmdb.TmdbImages
import kotlinx.coroutines.CancellationException
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Con Trakt, de su historial, que lo sabe todo; sin él, de lo que se ha terminado en esta tele. */
@Singleton
class YearReviewRepositoryImpl @Inject constructor(
    private val trakt: TraktRepository,
    private val progress: WatchProgressRepository,
    private val profiles: ProfileRepository,
    private val tmdb: TmdbApi,
    private val store: TokenStore,
) : YearReviewRepository {
    private class Cached(val at: Long, val value: YearReview)
    private val cache = ConcurrentHashMap<String, Cached>()

    override suspend fun load(year: Int): YearReview? {
        val cacheKey = "${profiles.active.value.id}:$year:${Lang.current.code}"
        cache[cacheKey]?.takeIf { System.currentTimeMillis() - it.at < CACHE_MS }?.let { return it.value }
        val from = startOf(year)
        val to = startOf(year + 1)
        val plays = orNull { trakt.history(from, to) } ?: localPlays(from, to)
        val stats = YearStats.of(year, plays) ?: return null
        // Con los que más tiempo han ocupado sale lo mismo que con todos, y son muchas menos peticiones.
        val details = stats.titles.take(MAX_TITLES).mapConcurrent(concurrency = 6) { time -> orNull { detail(time) } }.filterNotNull()
        return summarize(stats, details).also { cache[cacheKey] = Cached(System.currentTimeMillis(), it) }
    }

    private fun localPlays(from: Long, to: Long): List<YearPlay> = progress.progress.value
        .filterValues { it.isWatched && it.updatedAt in from until to && it.durationMs > MIN_DURATION_MS }
        .map { (key, value) -> YearPlay(key, value.updatedAt, (value.durationMs / 60_000L).toInt()) }

    private suspend fun detail(time: YearStats.TitleTime): Detail? {
        val id = time.key.substringAfter(':').toIntOrNull() ?: return null
        val key = store.tmdbKey.orEmpty()
        val languages = if (Lang.isEnglish) "en" else "es,en"
        return if (time.key.startsWith("tv:")) {
            val d = tmdb.tvDetails(id, key, append = "aggregate_credits,images", imageLanguages = languages)
            Detail(
                time,
                CatalogItem(
                    id.toString(), null, MediaType.TV, d.name, d.overview, d.poster_path?.let(TmdbImages::poster), d.backdrop_path?.let(TmdbImages::backdrop),
                    d.first_air_date?.take(4)?.toIntOrNull(), d.vote_average.toFloat(),
                ),
                TmdbImages.logo(d.images, Lang.current.code),
                d.genres.map { tvGenreName(it.name) },
                d.aggregate_credits?.cast.orEmpty().people(),
            )
        } else {
            val d = tmdb.movieDetails(id, key, append = "credits,images", imageLanguages = languages)
            Detail(
                time,
                CatalogItem(
                    id.toString(), null, MediaType.MOVIE, d.title, d.overview, d.poster_path?.let(TmdbImages::poster), d.backdrop_path?.let(TmdbImages::backdrop),
                    d.release_date?.take(4)?.toIntOrNull(), d.vote_average.toFloat(),
                ),
                TmdbImages.logo(d.images, Lang.current.code),
                d.genres.map { it.name },
                d.credits?.cast.orEmpty().people(),
            )
        }
    }

    private fun List<TmdbCastDto>.people() = sortedBy { it.order }.take(MAIN_CAST).map { Person(it.id, it.name, null, it.profile_path?.let(TmdbImages::profile)) }

    private suspend fun <T> orNull(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun startOf(year: Int): Long = Calendar.getInstance().apply {
        clear()
        set(year, Calendar.JANUARY, 1)
    }.timeInMillis

    internal class Detail(val time: YearStats.TitleTime, val item: CatalogItem, val logo: String?, val genres: List<String>, val cast: List<Person>)

    internal companion object {
        private const val CACHE_MS = 30 * 60_000L
        private const val MAX_TITLES = 60
        private const val MAIN_CAST = 8
        private const val MIN_DURATION_MS = 5 * 60_000L

        fun summarize(stats: YearStats, details: List<Detail>): YearReview {
            fun Detail.title() = YearTitle(item, logo, time.minutes, time.plays)
            val shows = details.filter { it.item.type == MediaType.TV }
            val movies = details.filter { it.item.type == MediaType.MOVIE }
            // La película del año es la que se ha vuelto a ver; si no hay, la mejor de las vistas.
            val movie = movies.filter { it.time.plays > 1 }.maxByOrNull { it.time.plays } ?: movies.maxByOrNull { it.item.rating ?: 0f }
            val genres = HashMap<String, Int>()
            // El tiempo de cada título se reparte entre sus géneros principales.
            details.forEach { detail ->
                val main = detail.genres.take(2)
                main.forEach { genres[it] = (genres[it] ?: 0) + detail.time.minutes / main.size }
            }
            val people = details.flatMap { d -> d.cast.filter { it.photoUrl != null }.map { it to d } }.groupBy { it.first.id }.values
            val person = people.filter { it.size > 1 }.maxWithOrNull(compareBy({ it.size }, { list -> list.sumOf { it.second.time.minutes } }))
                ?: people.firstOrNull { it.first().second === details.firstOrNull() }
            return YearReview(
                stats = stats,
                show = shows.firstOrNull()?.title(),
                otherShows = shows.drop(1).take(4).map { it.title() },
                movie = movie?.title(),
                genres = genres.entries.sortedByDescending { it.value }.take(5).map { YearGenre(it.key, it.value) },
                person = person?.let { list -> YearPerson(list.first().first, list.map { it.second.item }.distinctBy { it.key }) },
                posters = details.mapNotNull { it.item.posterUrl },
            )
        }
    }
}
