package com.shieldstream.tv.data.repository

import android.util.Log
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.ExternalRatingsRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.ExternalRatings
import com.shieldstream.tv.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Notas de fuera de TMDB. Con clave de MDBList (gratuita): IMDb, Rotten Tomatoes, Metacritic y Letterboxd. Sin ella,
 * solo la de IMDb, que da el catálogo público de Stremio (Cinemeta).
 */
@Singleton
class ExternalRatingsRepositoryImpl @Inject constructor(
    base: OkHttpClient,
    private val store: TokenStore,
) : ExternalRatingsRepository {

    private val client = base.newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
    private val cache = ConcurrentHashMap<String, ExternalRatings>()

    override suspend fun ratings(item: CatalogItem): ExternalRatings? {
        val key = store.getSecret(TokenStore.keyNameFor(ApiService.MDBLIST))?.takeIf { it.isNotBlank() }
        val cacheKey = "${item.key}:${key != null}"
        cache[cacheKey]?.let { return it }
        val found = withContext(Dispatchers.IO) {
            key?.let { fetch(ExternalRatingsParser.mdbListUrl(item, it))?.let(ExternalRatingsParser::mdbList) }
                ?: item.imdbId?.let { fetch(ExternalRatingsParser.cinemetaUrl(item, it))?.let(ExternalRatingsParser::cinemeta) }
        } ?: return null
        cache[cacheKey] = found
        return found
    }

    /** Sin la URL en el log: lleva la clave. */
    private fun fetch(url: String): String? = runCatching {
        client.newCall(Request.Builder().url(url).header("User-Agent", "Bambi").build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null.also { Log.w(TAG, "Notas: HTTP ${r.code}") }
        }
    }.onFailure { Log.w(TAG, "Notas: ${it.javaClass.simpleName}") }.getOrNull()

    private companion object {
        const val TAG = "Ratings"
    }
}

internal object ExternalRatingsParser {
    fun mdbListUrl(item: CatalogItem, key: String): String =
        "https://api.mdblist.com/tmdb/${if (item.type == MediaType.MOVIE) "movie" else "show"}/${item.id}?apikey=$key"

    fun cinemetaUrl(item: CatalogItem, imdbId: String): String =
        "https://v3-cinemeta.strem.io/meta/${if (item.type == MediaType.MOVIE) "movie" else "series"}/$imdbId.json"

    fun mdbList(body: String): ExternalRatings? {
        val list = (parse(body)?.get("ratings") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        fun value(source: String): Float? = list.firstOrNull { it.text("source") == source }
            ?.let { (it["value"] as? JsonPrimitive)?.floatOrNull }?.takeIf { it > 0f }
        return ExternalRatings(
            imdb = value("imdb"),
            rottenTomatoes = value("tomatoes")?.roundToInt(),
            metacritic = value("metacritic")?.roundToInt(),
            letterboxd = value("letterboxd"),
        ).takeUnless { it.isEmpty }
    }

    fun cinemeta(body: String): ExternalRatings? =
        (parse(body)?.get("meta") as? JsonObject)?.text("imdbRating")?.toFloatOrNull()?.takeIf { it > 0f }
            ?.let { ExternalRatings(imdb = it) }

    private fun parse(body: String): JsonObject? = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
}
