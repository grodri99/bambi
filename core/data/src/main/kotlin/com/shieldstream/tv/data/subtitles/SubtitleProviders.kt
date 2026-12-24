package com.shieldstream.tv.data.subtitles

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.model.ExternalSubtitle
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.SubtitleQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

interface SubtitleProvider {
    val name: String

    val enabled: Boolean get() = true

    suspend fun search(query: SubtitleQuery): List<ExternalSubtitle>

    /** Enlace de descarga real; la mayoría ya lo trae en [ExternalSubtitle.downloadUrl]. */
    suspend fun downloadUrl(subtitle: ExternalSubtitle): String = subtitle.downloadUrl
}

internal const val USER_AGENT = "Bambi/1.0 (Android TV)"

internal val subtitleJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
}

/** Se corta de verdad al cancelar: con `execute()` a secas los límites de tiempo esperaban a que contestara el servidor. */
internal suspend fun OkHttpClient.getString(request: Request): String = suspendCancellableCoroutine { continuation ->
    val call = newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        check(it.isSuccessful) { "HTTP ${it.code}" }
                        it.body?.string().orEmpty()
                    }
                }
                if (continuation.isActive) result.fold(continuation::resume, continuation::resumeWithException)
            }
        },
    )
}

// ---------------------------------------------------------------------------
// ---------------------------------------------------------------------------

@Serializable
internal data class StremioSubtitlesResponse(val subtitles: List<StremioSubtitleDto> = emptyList())

@Serializable
internal data class StremioSubtitleDto(
    val id: String = "",
    val url: String = "",
    val lang: String = "",
    val subtitleFileName: String? = null,
    val movieReleaseName: String? = null,
)

@Singleton
class OpenSubtitlesProvider @Inject constructor(
    private val http: SubtitleHttp,
) : SubtitleProvider {
    private val client get() = http.client
    override val name = "OpenSubtitles"

    override suspend fun search(query: SubtitleQuery): List<ExternalSubtitle> {
        val media = query.media
        val imdb = media.imdbId ?: return emptyList()
        val (type, id) = if (media.type == MediaType.TV && media.season != null && media.episode != null) {
            "series" to "$imdb:${media.season}:${media.episode}"
        } else {
            "movie" to imdb
        }
        // Como Stremio: nombre, huella y tamaño del archivo (el addon pone delante los que coinciden).
        val extras = buildList {
            query.fileName?.let { add("filename=" + URLEncoder.encode(it, "UTF-8").replace("+", "%20")) }
            if (query.videoHash != null && query.videoSize != null) {
                add("videoHash=${query.videoHash}")
                add("videoSize=${query.videoSize}")
            }
        }
        suspend fun load(extra: String) = client.getString(
            Request.Builder().url("$BASE/subtitles/$type/$id$extra.json").header("User-Agent", USER_AGENT).build(),
        )
        // Con los datos del archivo el addon a veces tarda medio minuto la primera vez: se pide entonces la lista normal.
        val body = extras.takeIf { it.isNotEmpty() }
            ?.let { withTimeoutOrNull(FILE_MATCH_TIMEOUT_MS) { load("/" + it.joinToString("&")) } }
            ?: load("")
        val response = subtitleJson.decodeFromString(StremioSubtitlesResponse.serializer(), body)
        return response.subtitles
            .filter { it.url.isNotBlank() && toIso1(it.lang) == query.language }
            .mapIndexed { index, s ->
                val latino = s.lang.lowercase() in LATIN_SPANISH
                val release = (s.subtitleFileName ?: s.movieReleaseName).orEmpty()
                ExternalSubtitle(
                    provider = name,
                    id = s.id.ifBlank { s.url },
                    release = if (latino) "(Latino) $release".trim() else release,
                    language = query.language,
                    hearingImpaired = false,
                    downloadUrl = s.url,
                    matchScore = if (query.fileName != null) (0.6f - index * 0.05f).coerceAtLeast(0f) else 0f,
                )
            }
    }

    private companion object {
        const val BASE = "https://opensubtitles-v3.strem.io"
        const val FILE_MATCH_TIMEOUT_MS = 5_000L

        val LATIN_SPANISH = setOf("spl", "spn", "ea")

        fun toIso1(code: String): String? = when (code.lowercase()) {
            "spa", "spl", "spn", "es", "ea" -> "es"
            "eng", "en" -> "en"
            "cat", "ca" -> "ca"
            "fre", "fra", "fr" -> "fr"
            "ita", "it" -> "it"
            "por", "pob", "pt", "pb" -> "pt"
            "ger", "deu", "de" -> "de"
            else -> null
        }
    }
}

// ---------------------------------------------------------------------------
// ---------------------------------------------------------------------------

@Serializable
internal data class PodnapisiResponse(
    val data: List<PodnapisiItem> = emptyList(),
    /** Páginas de resultados (Podnapisi da unos pocos por página). */
    val all_pages: Int = 1,
)

@Serializable
internal data class PodnapisiItem(
    val id: String = "",
    val publish_id: String? = null,
    val language: String = "",
    val custom_releases: List<String> = emptyList(),
    val flags: List<String> = emptyList(),
)

@Singleton
class PodnapisiProvider @Inject constructor(
    private val http: SubtitleHttp,
) : SubtitleProvider {
    private val client get() = http.client
    override val name = "Podnapisi"

    override suspend fun search(query: SubtitleQuery): List<ExternalSubtitle> {
        val keywords = query.media.originalTitle?.takeIf { it.isNotBlank() } ?: query.media.title
        val first = page(query, keywords, 1)
        val more = (2..first.all_pages.coerceAtMost(MAX_PAGES)).flatMap { n ->
            runCatching { page(query, keywords, n).data }.getOrDefault(emptyList())
        }
        return (first.data + more)
            .filter { it.publish_id != null && it.language.equals(query.language, ignoreCase = true) }
            .distinctBy { it.publish_id }
            .map { item ->
                ExternalSubtitle(
                    provider = name,
                    id = item.publish_id!!,
                    release = bestRelease(item.custom_releases, query.fileName),
                    language = query.language,
                    hearingImpaired = "hearing_impaired" in item.flags,
                    downloadUrl = "$BASE/subtitles/${item.publish_id}/download",
                )
            }
    }

    private suspend fun page(query: SubtitleQuery, keywords: String, page: Int): PodnapisiResponse {
        val media = query.media
        val url = "$BASE/subtitles/search/advanced".toHttpUrl().newBuilder()
            .addQueryParameter("keywords", keywords)
            .addQueryParameter("language", query.language)
            .apply {
                if (media.type == MediaType.TV) {
                    addQueryParameter("movie_type", "tv-series")
                    addQueryParameter("movie_type", "mini-series")
                    media.season?.let { addQueryParameter("seasons", it.toString()) }
                    media.episode?.let { addQueryParameter("episodes", it.toString()) }
                } else {
                    addQueryParameter("movie_type", "movie")
                    media.year?.let { addQueryParameter("year", it.toString()) }
                }
            }
            .apply { if (page > 1) addQueryParameter("page", page.toString()) }
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        return subtitleJson.decodeFromString(PodnapisiResponse.serializer(), client.getString(request))
    }

    private companion object {
        const val BASE = "https://www.podnapisi.net"
        const val MAX_PAGES = 3
    }
}

// ---------------------------------------------------------------------------
// SubDL (proveedor de a4kSubtitles; necesita API key gratuita → local.properties: subdlApiKey=…)
// ---------------------------------------------------------------------------

@Serializable
internal data class SubDlResponse(val subtitles: List<SubDlItem> = emptyList())

@Serializable
internal data class SubDlItem(
    val release_name: String = "",
    val language: String = "",
    /** v1: nombre del idioma en inglés ("spanish"); [language] trae el código ("ES"). */
    val lang: String = "",
    val hi: Boolean = false,
    val url: String = "",
)

@Singleton
class SubDlProvider @Inject constructor(
    private val http: SubtitleHttp,
    private val store: TokenStore,
) : SubtitleProvider {
    override val name = "SubDL"

    private val apiKey: String get() = store.subdlKey.orEmpty()
    private val client get() = http.client
    override val enabled: Boolean get() = apiKey.isNotBlank()

    override suspend fun search(query: SubtitleQuery): List<ExternalSubtitle> {
        // v1 (la documentada) admite 30 resultados por búsqueda; por defecto SubDL da solo 10. Si falla, la v2.
        val items = runCatching { searchV1(query) }
            .onFailure { android.util.Log.w("Subtitles", "SubDL v1: ${it.message}") }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: searchV2(query)
        return items
            .filter { it.url.isNotBlank() && (languageMatches(it.language, query.language) || languageMatches(it.lang, query.language)) }
            .distinctBy { it.url }
            .map { item ->
                ExternalSubtitle(
                    provider = name,
                    id = item.url,
                    release = item.release_name,
                    language = query.language,
                    hearingImpaired = item.hi,
                    downloadUrl = "$DOWNLOAD${item.url}",
                )
            }
    }

    private suspend fun searchV1(query: SubtitleQuery): List<SubDlItem> {
        val media = query.media
        val url = "$API/api/v1/subtitles".toHttpUrl().newBuilder()
            .addQueryParameter("api_key", apiKey)
            .addQueryParameter("languages", query.language.uppercase())
            .addQueryParameter("subs_per_page", SUBS_PER_PAGE.toString())
            .apply {
                val imdb = media.imdbId
                if (imdb != null) addQueryParameter("imdb_id", imdb) else addQueryParameter("film_name", media.originalTitle ?: media.title)
                if (media.type == MediaType.TV) {
                    addQueryParameter("type", "tv")
                    media.season?.let { addQueryParameter("season_number", it.toString()) }
                    media.episode?.let { addQueryParameter("episode_number", it.toString()) }
                } else {
                    addQueryParameter("type", "movie")
                    if (imdb == null) media.year?.let { addQueryParameter("year", it.toString()) }
                }
            }
            .build()
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        return subtitleJson.decodeFromString(SubDlResponse.serializer(), client.getString(request)).subtitles
    }

    private suspend fun searchV2(query: SubtitleQuery): List<SubDlItem> {
        val media = query.media
        val url = "$API/api/v2/subtitles/search".toHttpUrl().newBuilder()
            .addQueryParameter("languages", query.language.uppercase())
            .apply {
                media.imdbId?.let { addQueryParameter("imdb_id", it) }
                if (media.type == MediaType.TV) {
                    addQueryParameter("type", "tv")
                    addQueryParameter("film_name", media.originalTitle ?: media.title)
                    media.season?.let { addQueryParameter("season", it.toString()) }
                    media.episode?.let { addQueryParameter("episode", it.toString()) }
                } else {
                    addQueryParameter("type", "movie")
                    media.year?.let { addQueryParameter("year", it.toString()) }
                }
            }
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .header("User-Agent", USER_AGENT)
            .build()
        return subtitleJson.decodeFromString(SubDlResponse.serializer(), client.getString(request)).subtitles
    }

    private fun languageMatches(value: String, iso1: String): Boolean {
        val v = value.lowercase()
        return v == iso1 || v.startsWith(ENGLISH_NAMES[iso1] ?: "\u0000")
    }

    private companion object {
        const val API = "https://api.subdl.com"
        const val DOWNLOAD = "https://dl.subdl.com"
        const val SUBS_PER_PAGE = 30
        val ENGLISH_NAMES = mapOf(
            "es" to "spanish", "en" to "english", "ca" to "catalan", "fr" to "french",
            "it" to "italian", "pt" to "portuguese", "de" to "german",
        )
    }
}

internal fun bestRelease(releases: List<String>, fileName: String?): String {
    if (releases.isEmpty()) return ""
    if (fileName == null) return releases.first()
    return releases.maxByOrNull { similarity(it, fileName) } ?: releases.first()
}

internal fun similarity(a: String, b: String): Float {
    fun tokens(s: String) = s.lowercase()
        .substringBeforeLast('.')
        .split(Regex("[^a-z0-9]+"))
        .filter { it.length > 1 }
        .toSet()
    val ta = tokens(a)
    val tb = tokens(b)
    if (ta.isEmpty() || tb.isEmpty()) return 0f
    return (ta intersect tb).size.toFloat() / (ta union tb).size
}

// ---------------------------------------------------------------------------
// OpenSubtitles.com (API oficial, clave gratuita en opensubtitles.com/consumers). El addon de Stremio solo devuelve unos
// pocos subtítulos por idioma; esta API da todos los de la web. Descargar cuesta una petición más (y cuenta en su cupo).
// ---------------------------------------------------------------------------

@Serializable
internal data class OsComResponse(val data: List<OsComItem> = emptyList(), val total_pages: Int = 1)

@Serializable
internal data class OsComItem(val id: String = "", val attributes: OsComAttributes = OsComAttributes())

@Serializable
internal data class OsComAttributes(
    val language: String = "",
    val release: String = "",
    val hearing_impaired: Boolean = false,
    val moviehash_match: Boolean = false,
    val files: List<OsComFile> = emptyList(),
)

@Serializable
internal data class OsComFile(val file_id: Long = 0, val file_name: String = "")

@Serializable
internal data class OsComDownload(val link: String = "", val remaining: Int? = null, val message: String? = null)

@Singleton
class OpenSubtitlesComProvider @Inject constructor(
    private val http: SubtitleHttp,
    private val store: TokenStore,
) : SubtitleProvider {
    override val name = "OpenSubtitles.com"

    private val apiKey: String get() = store.openSubtitlesKey.orEmpty().trim()
    override val enabled: Boolean get() = apiKey.isNotBlank()

    override suspend fun search(query: SubtitleQuery): List<ExternalSubtitle> {
        val first = page(query, 1)
        val more = if (first.total_pages > 1) runCatching { page(query, 2).data }.getOrDefault(emptyList()) else emptyList()
        return (first.data + more)
            .filter { it.attributes.language.substringBefore('-').equals(query.language, ignoreCase = true) }
            .mapNotNull { item ->
                val file = item.attributes.files.firstOrNull() ?: return@mapNotNull null
                val latino = item.attributes.language.equals("es-MX", ignoreCase = true) ||
                    item.attributes.language.equals("ea", ignoreCase = true)
                val release = item.attributes.release.ifBlank { file.file_name }
                ExternalSubtitle(
                    provider = name,
                    id = file.file_id.toString(),
                    release = if (latino) "(Latino) $release" else release,
                    language = query.language,
                    hearingImpaired = item.attributes.hearing_impaired,
                    downloadUrl = "$SCHEME${file.file_id}",
                    hashMatch = item.attributes.moviehash_match,
                )
            }
    }

    private suspend fun page(query: SubtitleQuery, page: Int): OsComResponse {
        val media = query.media
        val imdb = media.imdbId?.removePrefix("tt")?.trimStart('0')
        val url = "$API/subtitles".toHttpUrl().newBuilder()
            .addQueryParameter("languages", query.language)
            .apply {
                // Con la huella, OpenSubtitles marca los subtítulos hechos para este mismo archivo (moviehash_match).
                query.videoHash?.let { addQueryParameter("moviehash", it) }
                if (media.type == MediaType.TV && media.season != null && media.episode != null) {
                    if (imdb != null) addQueryParameter("parent_imdb_id", imdb) else addQueryParameter("query", media.originalTitle ?: media.title)
                    addQueryParameter("season_number", media.season.toString())
                    addQueryParameter("episode_number", media.episode.toString())
                } else if (imdb != null) {
                    addQueryParameter("imdb_id", imdb)
                } else {
                    addQueryParameter("query", media.originalTitle ?: media.title)
                    media.year?.let { addQueryParameter("year", it.toString()) }
                }
                if (page > 1) addQueryParameter("page", page.toString())
            }
            .build()
        val request = Request.Builder().url(url).headers().build()
        return subtitleJson.decodeFromString(OsComResponse.serializer(), http.client.getString(request))
    }

    override suspend fun downloadUrl(subtitle: ExternalSubtitle): String {
        val fileId = subtitle.downloadUrl.removePrefix(SCHEME)
        val body = """{"file_id":$fileId}""".toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$API/download").headers().post(body).build()
        val response = withContext(Dispatchers.IO) {
            http.client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                // 406: se ha acabado el cupo diario de descargas de la clave.
                check(response.isSuccessful) {
                    runCatching { subtitleJson.decodeFromString(OsComDownload.serializer(), text).message }.getOrNull()
                        ?: "OpenSubtitles.com: HTTP ${response.code}"
                }
                text
            }
        }
        val download = subtitleJson.decodeFromString(OsComDownload.serializer(), response)
        check(download.link.isNotBlank()) { download.message ?: "OpenSubtitles.com: sin enlace de descarga" }
        android.util.Log.i("Subtitles", "OpenSubtitles.com: quedan ${download.remaining} descargas hoy")
        return download.link
    }

    private fun Request.Builder.headers(): Request.Builder = this
        .header("Api-Key", apiKey)
        .header("User-Agent", OS_USER_AGENT)
        .header("Accept", "application/json")

    private companion object {
        const val API = "https://api.opensubtitles.com/api/v1"
        const val SCHEME = "opensubtitles-com:"
        /** OpenSubtitles.com pide «Nombre vVersión» en el User-Agent. */
        const val OS_USER_AGENT = "Bambi v1.0"
    }
}
