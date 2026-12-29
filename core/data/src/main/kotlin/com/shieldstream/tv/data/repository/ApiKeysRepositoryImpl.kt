package com.shieldstream.tv.data.repository

import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import com.shieldstream.tv.domain.ApiKeysRepository
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.KeyCheck
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.StremioAddonMetadata
import com.shieldstream.tv.domain.StremioAddons
import com.shieldstream.tv.network.api.AllDebridApi
import com.shieldstream.tv.network.api.RealDebridApi
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.network.api.TorrentioApi
import com.shieldstream.tv.domain.DebridService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApiKeysRepositoryImpl @Inject constructor(
    private val store: TokenStore,
    private val settings: SettingsRepository,
    private val tmdb: TmdbApi,
    private val realDebrid: RealDebridApi,
    private val allDebrid: AllDebridApi,
    private val http: SubtitleHttp,
    private val torrentioApi: TorrentioApi,
    private val texts: Texts,
) : ApiKeysRepository {

    private val _keys = MutableStateFlow(read())
    private val addonMetadata = ConcurrentHashMap<String, StremioAddonMetadata>()
    override val keys: StateFlow<Map<ApiService, String?>> = _keys.asStateFlow()

    private fun read(): Map<ApiService, String?> = ApiService.entries.associateWith { store.getSecret(it.storeKey) }

    override suspend fun set(service: ApiService, value: String?) {
        val clean = value?.trim()?.takeIf { it.isNotEmpty() }
        if (service == ApiService.REAL_DEBRID) settings.setToken(clean) else store.setSecret(service.storeKey, clean)
        _keys.value = read()
    }

    override suspend fun check(service: ApiService, value: String): KeyCheck = withContext(Dispatchers.IO) {
        val key = value.trim()
        runCatching {
            when (service) {
                ApiService.REAL_DEBRID -> checkRealDebrid(key)
                ApiService.TMDB -> {
                    if (key.startsWith("eyJ") && key.length > 60) {
                        KeyCheck.Invalid(
                            texts.get(StringsR.string.data_that_s_the_read_access_token_v4),
                        )
                    } else {
                        tmdb.trendingAll(key)
                        KeyCheck.Valid()
                    }
                }
                ApiService.SUBDL -> checkSubDl(key)
                ApiService.OPENSUBTITLES -> checkOpenSubtitles(key)
                ApiService.MDBLIST -> checkMdbList(key)
                ApiService.AIOSTREAMS -> checkAioStreams(key)
                ApiService.ALLDEBRID -> checkAllDebrid(key)
                // TorBox se comprueba con su propia API (Bambi ya resuelve con ella), no a través de Torrentio.
                ApiService.TORBOX -> checkTorBox(key)
                ApiService.PREMIUMIZE, ApiService.DEBRID_LINK, ApiService.OFFCLOUD -> checkViaTorrentio(service, key)
            }
        }.getOrElse { describe(it) }
    }

    override suspend fun addonMetadata(manifestUrl: String): StremioAddonMetadata? = withContext(Dispatchers.IO) {
        val base = StremioAddons.baseUrl(manifestUrl) ?: return@withContext null
        addonMetadata[base]?.let { return@withContext it }
        val metadata = runCatching {
            val body = torrentioApi.raw("$base/manifest.json").use { it.string() }
            val manifest = Json.parseToJsonElement(body).jsonObject
            StremioAddonMetadata(
                name = manifest["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() },
                logoUrl = manifest["logo"]?.jsonPrimitive?.contentOrNull?.let { resolveAddonLogo(base, it) },
            )
        }.getOrNull() ?: return@withContext null
        addonMetadata[base] = metadata
        metadata
    }

    private fun resolveAddonLogo(base: String, raw: String): String? {
        val value = raw.trim().takeIf { it.isNotEmpty() } ?: return null
        val resolved = runCatching { URI(base).resolve(value).toString() }.getOrNull() ?: return null
        return resolved.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private suspend fun checkRealDebrid(token: String): KeyCheck {
        val user = realDebrid.user("Bearer $token")
        val days = user.premium / 86_400
        val detail = if (user.type == "premium" && user.premium > 0) {
            texts.get(StringsR.string.data_premium_days_left, user.username, days)
        } else {
            texts.get(StringsR.string.data_no_premium, user.username)
        }
        return KeyCheck.Valid(detail)
    }

    private suspend fun checkAllDebrid(key: String): KeyCheck {
        val response = allDebrid.user("Bearer $key")
        if (response.status != "success") {
            return KeyCheck.Invalid(response.error?.message ?: texts.get(StringsR.string.data_couldn_t_verify))
        }
        val user = response.data?.user
            ?: return KeyCheck.Invalid(texts.get(StringsR.string.data_couldn_t_verify))
        val detail = if (user.isPremium) {
            val secondsLeft = (user.premiumUntil - System.currentTimeMillis() / 1_000).coerceAtLeast(0)
            texts.get(StringsR.string.data_premium_days_left, user.username, secondsLeft / 86_400)
        } else {
            texts.get(StringsR.string.data_no_premium, user.username)
        }
        return KeyCheck.Valid(detail)
    }

    /** Cuenta de TorBox (`/user/me`): usuario y días de suscripción que quedan, como con Real-Debrid y AllDebrid. */
    private fun checkTorBox(key: String): KeyCheck {
        val request = Request.Builder()
            .url("https://api.torbox.app/v1/api/user/me")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "Bambi")
            .build()
        http.client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) return KeyCheck.Invalid(texts.get(StringsR.string.data_invalid_key))
            val json = runCatching { Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject }.getOrNull()
                ?: return KeyCheck.Invalid(texts.get(StringsR.string.data_service_http_error, response.code))
            if (json["success"]?.jsonPrimitive?.booleanOrNull != true) {
                val error = json["error"]?.jsonPrimitive?.contentOrNull
                return KeyCheck.Invalid(
                    if (error in setOf("BAD_TOKEN", "AUTH_ERROR", "NO_AUTH")) texts.get(StringsR.string.data_invalid_key)
                    else json["detail"]?.jsonPrimitive?.contentOrNull ?: texts.get(StringsR.string.data_couldn_t_verify),
                )
            }
            val user = json["data"] as? kotlinx.serialization.json.JsonObject
                ?: return KeyCheck.Invalid(texts.get(StringsR.string.data_couldn_t_verify))
            val name = user["email"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: DebridService.TORBOX.title
            val plan = user["plan"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            val expiresAt = TorBoxDates.parseMillis(user["premium_expires_at"]?.jsonPrimitive?.contentOrNull)
            val daysLeft = expiresAt?.let { ((it - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) }
            val detail = if (plan > 0 && daysLeft != null && daysLeft > 0) {
                texts.get(StringsR.string.data_premium_days_left, name, daysLeft.toInt())
            } else if (plan > 0) {
                texts.get(StringsR.string.data_subscription_active, name)
            } else {
                texts.get(StringsR.string.data_no_premium, name)
            }
            return KeyCheck.Valid(detail)
        }
    }

    private suspend fun checkViaTorrentio(service: ApiService, key: String): KeyCheck {
        val debrid = DebridService.of(service) ?: return KeyCheck.Invalid(texts.get(StringsR.string.data_unknown_service))
        val streams = torrentioApi.streamsWithConfig(torrentioConfig(debrid, key), "movie", "tt0137523").streams
        streams.firstOrNull { it.isDebridError() }?.let { return KeyCheck.Invalid(debridErrorMessage(it.title, debrid.title, AndroidStreamTexts(texts))) }
        if (streams.none { it.url?.contains("/resolve/") == true }) {
            return KeyCheck.Invalid(texts.get(StringsR.string.data_torrentio_no_links, debrid.title))
        }
        return KeyCheck.Valid(texts.get(StringsR.string.data_connected_via_torrentio))
    }

    private suspend fun checkAioStreams(url: String): KeyCheck {
        val bases = aioStreamBases(url)
        if (bases.isEmpty()) {
            return KeyCheck.Invalid(texts.get(StringsR.string.data_paste_the_manifest_url_ends_in_manifest))
        }
        // Cada addon por separado, con su nombre (el del manifiesto): si falla uno se dice cuál, en amarillo,
        // porque la búsqueda sigue con los demás y si no nadie se enteraría.
        val results = coroutineScope {
            bases.map { base ->
                async {
                    val name = addonMetadata("$base/manifest.json")?.name ?: addonHost(base)
                    val count = runCatching { torrentioApi.streamsAt("$base/stream/movie/tt0111161.json").streams.size }.getOrNull()
                    name to count
                }
            }.awaitAll()
        }
        val down = results.filter { it.second == null }.map { it.first }
        val empty = results.filter { it.second == 0 }.map { it.first }
        val responding = results.size - down.size
        return when {
            responding == 0 -> KeyCheck.Invalid(
                if (results.size == 1) texts.get(StringsR.string.data_addon_not_responding, results[0].first)
                else texts.get(StringsR.string.data_no_addon_is_responding),
            )
            down.isNotEmpty() -> KeyCheck.Valid(
                texts.get(StringsR.string.data_addons_some_down, responding, results.size, down.joinToString(", ")),
                warning = true,
            )
            empty.isNotEmpty() -> KeyCheck.Valid(
                if (results.size == 1) texts.get(StringsR.string.data_addon_no_test_sources, empty[0])
                else texts.get(StringsR.string.data_addons_no_test_sources, responding, results.size, empty.joinToString(", ")),
                warning = true,
            )
            results.size == 1 -> KeyCheck.Valid(texts.get(StringsR.string.data_addon_ok, results[0].first))
            results.size <= 3 -> KeyCheck.Valid(texts.get(StringsR.string.data_addons_ok, results.joinToString(", ") { it.first }))
            else -> KeyCheck.Valid(texts.get(StringsR.string.data_addons_ok_count, results.size))
        }
    }

    private fun addonHost(base: String): String =
        base.removePrefix("https://").removePrefix("http://").substringBefore('/')

    private fun checkOpenSubtitles(key: String): KeyCheck {
        val request = Request.Builder()
            .url("https://api.opensubtitles.com/api/v1/subtitles?imdb_id=137523&languages=es")
            .header("Api-Key", key)
            .header("User-Agent", "Bambi v1.0")
            .header("Accept", "application/json")
            .build()
        http.client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) return KeyCheck.Invalid(texts.get(StringsR.string.data_invalid_key))
            if (!response.isSuccessful) return KeyCheck.Invalid(texts.get(StringsR.string.data_opensubtitles_http_error, response.code))
            return KeyCheck.Valid()
        }
    }

    private fun checkMdbList(key: String): KeyCheck {
        // Se prueba con una película de verdad: es justo la consulta que hace la ficha.
        val item = com.shieldstream.tv.model.CatalogItem("550", "tt0137523", com.shieldstream.tv.model.MediaType.MOVIE, "", "", null, null, null, null)
        val request = Request.Builder().url(ExternalRatingsParser.mdbListUrl(item, key)).header("User-Agent", "Bambi").build()
        http.client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) return KeyCheck.Invalid(texts.get(StringsR.string.data_invalid_key))
            if (!response.isSuccessful) return KeyCheck.Invalid(texts.get(StringsR.string.data_service_http_error, response.code))
            return if (ExternalRatingsParser.mdbList(response.body?.string().orEmpty()) != null) KeyCheck.Valid()
            else KeyCheck.Invalid(texts.get(StringsR.string.data_invalid_key))
        }
    }

    private fun checkSubDl(key: String): KeyCheck {
        val request = Request.Builder()
            .url("https://api.subdl.com/api/v2/subtitles/search?imdb_id=tt0137523&type=movie&languages=ES")
            .header("Authorization", "Bearer $key")
            .header("User-Agent", "Bambi")
            .build()
        http.client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) return KeyCheck.Invalid(texts.get(StringsR.string.data_invalid_key))
            if (!response.isSuccessful) return KeyCheck.Invalid(texts.get(StringsR.string.data_subdl_http_error, response.code))
            val body = response.body?.string().orEmpty()
            val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            val status = json?.get("status")?.jsonPrimitive?.booleanOrNull
            if (status == false) {
                val message = json["error"]?.jsonPrimitive?.contentOrNull ?: json["message"]?.jsonPrimitive?.contentOrNull
                return KeyCheck.Invalid(message ?: texts.get(StringsR.string.data_invalid_key))
            }
            return KeyCheck.Valid()
        }
    }

    private fun describe(e: Throwable): KeyCheck.Invalid {
        val code = Regex("""HTTP (\d{3})""").find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        return KeyCheck.Invalid(
            when {
                code == 401 || code == 403 -> texts.get(StringsR.string.data_invalid_key)
                code != null -> texts.get(StringsR.string.data_service_http_error, code)
                e is IOException -> texts.get(StringsR.string.data_couldn_t_connect_check_your_connection)
                else -> e.message ?: texts.get(StringsR.string.data_couldn_t_verify)
            },
        )
    }

    private val ApiService.storeKey: String get() = TokenStore.keyNameFor(this)
}

/** Fechas de TorBox ("2027-01-10T12:00:00Z", con o sin fracciones de segundo y con zona horaria). */
internal object TorBoxDates {
    private val ISO = Regex("""^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:\.\d+)?(Z|[+-]\d{2}:?\d{2})?$""")

    fun parseMillis(raw: String?): Long? {
        val match = ISO.matchEntire(raw?.trim() ?: return null) ?: return null
        val base = runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
                .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                .parse(match.groupValues[1])?.time
        }.getOrNull() ?: return null
        val zone = match.groupValues[2]
        if (zone.isEmpty() || zone == "Z") return base
        val digits = zone.substring(1).replace(":", "")
        val offsetMs = (digits.take(2).toLong() * 60 + digits.drop(2).toLong()) * 60_000L
        return if (zone[0] == '+') base - offsetMs else base + offsetMs
    }
}
