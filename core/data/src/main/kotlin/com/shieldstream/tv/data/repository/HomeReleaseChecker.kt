package com.shieldstream.tv.data.repository

import android.content.Context
import android.util.Log
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.network.dto.TmdbReleaseDatesDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Primer estreno en casa (digital, físico o TV: tipos 4, 5 y 6 de TMDB) en cualquier país. Sin ninguno, la película
 * solo está en cines (o ni eso) y no se puede ver todavía.
 */
internal fun homeReleaseDate(dates: TmdbReleaseDatesDto?): String =
    dates?.results.orEmpty()
        .flatMap { it.release_dates }
        .filter { it.type in 4..6 && it.release_date.length >= 10 }
        .minOfOrNull { it.release_date.take(10) }
        ?: CatalogItem.NOT_AT_HOME_YET

/**
 * Las filas traen la fecha de estreno en cines: una película recién estrenada sale como «ya estrenada» aunque solo se
 * pueda ver en el cine. Aquí se mira su estreno en casa, como en la portada, con caché en disco.
 */
@Singleton
class HomeReleaseChecker @Inject constructor(
    @ApplicationContext context: Context,
    private val tmdb: TmdbApi,
) {
    private val prefs = context.getSharedPreferences("home_release_dates", Context.MODE_PRIVATE)
    private val memory = ConcurrentHashMap<String, Pair<String, Long>>()
    private val permits = Semaphore(4)

    /** Quita las películas que aún no se pueden ver en casa. Lo que no se puede comprobar se deja. */
    suspend fun onlyAtHome(items: List<CatalogItem>, today: String, key: String): List<CatalogItem> = coroutineScope {
        if (key.isBlank()) return@coroutineScope items
        val recentLimit = shiftDays(today, -RECENT_DAYS)
        val toCheck = items.filter { it.needsCheck(today, recentLimit) }.distinctBy { it.id }
        if (toCheck.isEmpty()) return@coroutineScope items
        val dates = toCheck.map { item ->
            async { item.id to permits.withPermit { homeDate(item.id, key) } }
        }.awaitAll().toMap()
        items.filter { item ->
            if (!item.needsCheck(today, recentLimit)) return@filter true
            val date = dates[item.id] ?: return@filter true
            date <= today
        }
    }

    private fun CatalogItem.needsCheck(today: String, recentLimit: String): Boolean {
        val date = releaseDate?.takeIf { it.length >= 10 } ?: return false
        return type == MediaType.MOVIE && date <= today && date >= recentLimit
    }

    private suspend fun homeDate(id: String, key: String): String? {
        val now = System.currentTimeMillis()
        cached(id)?.let { (date, checkedAt) ->
            // Con fecha conocida vale un mes; «solo en cines» se vuelve a mirar cada día.
            val ttl = if (date == CatalogItem.NOT_AT_HOME_YET) DAY_MS else 30 * DAY_MS
            if (now - checkedAt < ttl) return date
        }
        val tmdbId = id.toIntOrNull() ?: return null
        val date = runCatching { homeReleaseDate(tmdb.movieReleaseDates(tmdbId, key)) }
            .onFailure { Log.w(TAG, "Estreno en casa de $id: ${it.message}") }
            .getOrNull() ?: return cached(id)?.first
        memory[id] = date to now
        prefs.edit().putString(id, "$date;$now").apply()
        return date
    }

    private fun cached(id: String): Pair<String, Long>? = memory[id] ?: prefs.getString(id, null)?.let { raw ->
        val date = raw.substringBefore(';')
        val at = raw.substringAfter(';').toLongOrNull() ?: return@let null
        (date to at).also { memory[id] = it }
    }

    private fun shiftDays(isoDate: String, days: Int): String {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val date = runCatching { format.parse(isoDate) }.getOrNull() ?: return "0000-00-00"
        return format.format(java.util.Date(date.time + days * DAY_MS))
    }

    private companion object {
        const val TAG = "HomeRelease"
        const val DAY_MS = 24L * 60 * 60 * 1000
        /** Lo estrenado en cines hace más de esto ya está en casa (o no va a estarlo nunca). */
        const val RECENT_DAYS = 200
    }
}
