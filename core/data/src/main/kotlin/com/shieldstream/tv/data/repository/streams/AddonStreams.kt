package com.shieldstream.tv.data.repository.streams

import android.util.Log
import com.shieldstream.tv.data.repository.aioStreamBases
import com.shieldstream.tv.data.repository.debridErrorMessage
import com.shieldstream.tv.data.repository.isDebridError
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.network.api.TorrentioApi
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Addons de Stremio: los que añade el usuario (Ajustes → Addons) y Comet, que se configura solo con el debrid activo.
 * Sus resultados pueden ser torrents o enlaces directos ya resueltos por el addon.
 */
internal class AddonStreams(
    private val torrentio: TorrentioApi,
    private val store: TokenStore,
    private val settings: SettingsRepository,
    private val titles: ReleaseTitles,
    private val texts: Texts,
) {
    /**
     * Todos los addons del usuario a la vez; si uno falla, el resto sigue. [onPartial] recibe lo que hay cada vez que
     * responde uno: así las fuentes de un addon rápido no esperan a las del más lento.
     */
    suspend fun userAddons(
        item: CatalogItem,
        type: String,
        streamId: String,
        onPartial: suspend (List<StreamSource>) -> Unit = {},
    ): List<StreamSource> {
        val results = loadUserAddons(item, type, streamId, onPartial)
        val sources = results.flatMap { it.getOrDefault(emptyList()) }
        // Sin nada que enseñar se dice por qué (clave caducada, addon caído…) en vez de «no hay fuentes».
        if (sources.isEmpty()) results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        return sources
    }

    private suspend fun loadUserAddons(
        item: CatalogItem,
        type: String,
        streamId: String,
        onPartial: suspend (List<StreamSource>) -> Unit,
    ): List<Result<List<StreamSource>>> = coroutineScope {
        val bases = aioStreamBases(store.getSecret(TokenStore.keyNameFor(ApiService.AIOSTREAMS)).orEmpty())
        val arrived = arrayOfNulls<List<StreamSource>>(bases.size)
        val lock = Mutex()
        bases.mapIndexed { index, base ->
            async {
                // Cada addon en su propia sección de Fuentes, con el nombre de su manifiesto (AIOStreams, PeLis...).
                val info = withTimeoutOrNull(MANIFEST_TIMEOUT_MS) { manifest(base) }
                val label = info?.name ?: addonLabel(base, bases.size)
                // Cada addon con el id que entiende: IMDb casi siempre; TMDB si solo acepta ese (como Nebula).
                val id = addonStreamId(info, type, streamId, item.id.takeIf { it.all(Char::isDigit) })
                if (id == null) {
                    Log.i("Catalog", "Addon $label: no da fuentes de $type")
                    return@async Result.success(emptyList())
                }
                // Cada uno con su propio límite: antes un addon colgado dejaba sin fuentes a todos los demás.
                runCatching {
                    withTimeoutOrNull(ADDON_TIMEOUT_MS) { streams(base, item, type, id, label = label).map { it.copy(provider = label) } }
                        ?: throw IOException("$label: sin respuesta")
                }
                    .onSuccess { list ->
                        Log.i("Catalog", "Addon $label: ${list.size} fuentes (id ${id.substringBefore(':')})")
                        if (list.isNotEmpty() && bases.size > 1) {
                            lock.withLock {
                                arrived[index] = list
                                onPartial(arrived.filterNotNull().flatten())
                            }
                        }
                    }
                    .onFailure { Log.w("Catalog", "Addon $label falló (${it.javaClass.simpleName})") }
            }
        }.awaitAll()
    }

    suspend fun comet(item: CatalogItem, type: String, streamId: String): List<StreamSource> {
        // Comet resuelve él mismo con el servicio que se le diga: el activo, con su clave.
        val debrid = settings.debridService.first()
        val token = store.getSecret(TokenStore.keyNameFor(debrid.apiService))?.takeIf { it.isNotBlank() } ?: return emptyList()
        // Formato actual de Comet: idiomas/resoluciones van como objetos (si se mandan como lista, como antes, Comet
        // rechaza toda la configuración: "OBSOLETE CONFIGURATION"). Se omiten y Comet usa sus valores por defecto.
        val params = org.json.JSONObject()
            .put("cachedOnly", false)
            .put("removeTrash", true)
            .put("resultFormat", org.json.JSONArray().put("all"))
            .put("maxResultsPerResolution", 0)
            .put("maxSize", 0)
            .put("debridServices", org.json.JSONArray().put(org.json.JSONObject().put("service", debrid.cometKey).put("apiKey", token)))
            .put("enableTorrent", false)
            .put("deduplicateStreams", true)
            .put("debridStreamProxyPassword", "")
            .toString()
        val b64 = cometConfigPath(params)
        return streams("${SourceProvider.COMET.baseUrl}/$b64", item, type, streamId, label = "Comet")
    }

    /** Resultados de un addon en [base]: los enlaces directos se reproducen tal cual; el resto, como torrents. */
    suspend fun streams(
        base: String,
        item: CatalogItem,
        type: String,
        streamId: String,
        label: String = texts.get(StringsR.string.data_the_stremio_addon),
    ): List<StreamSource> {
        val streams = titles.withoutOtherShows(torrentio.streamsAt("$base/stream/$type/$streamId.json").streams, item)
        streams.firstOrNull { it.isDebridError() }?.let { error(debridErrorMessage(it.title, label, texts)) }
        return streams.mapNotNull { s ->
            val link = s.url?.takeIf { it.startsWith("http") } ?: return@mapNotNull s.toStreamSource(item)
            val hash = s.infoHash ?: "aio%08x".format(link.hashCode())
            val source = s.copy(infoHash = hash).toStreamSource(item) ?: return@mapNotNull null
            source.copy(
                // Cada enlace es una fuente: addons como PeLis dan varios enlaces del mismo torrent (mismo hash, sin
                // fileIdx) y, con el id del torrent, la búsqueda los juntaba en uno solo (#31).
                id = if (s.infoHash != null) "${source.id}:%08x".format(link.hashCode()) else source.id,
                resolveUrl = link,
                debrid = label,
                isCached = s.name.contains("⚡") || s.name.contains("+]"),
            )
        }
    }

    /** Manifiesto del addon (nombre, tipos e ids que acepta); se pide una vez por addon y se recuerda. */
    private suspend fun manifest(base: String): AddonManifestInfo? {
        manifests[base]?.let { return it }
        val info = runCatching {
            parseAddonManifest(torrentio.raw("$base/manifest.json").use { it.string() })
        }.getOrNull() ?: return null
        manifests[base] = info
        return info
    }

    private val manifests = java.util.concurrent.ConcurrentHashMap<String, AddonManifestInfo>()

    private fun addonLabel(base: String, count: Int): String =
        if (count <= 1) texts.get(StringsR.string.data_the_stremio_addon)
        else base.removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore('.')

    /**
     * Base64 de la configuración sin "/" ni "+" (rompen la ruta de la URL): como JSON admite espacios al final, se
     * añaden hasta que el resultado sea limpio.
     */
    private fun cometConfigPath(json: String): String {
        var padded = json
        repeat(8) {
            val b64 = android.util.Base64.encodeToString(padded.toByteArray(), android.util.Base64.NO_WRAP)
            if ('/' !in b64 && '+' !in b64) return b64
            padded += " "
        }
        return android.util.Base64.encodeToString(json.toByteArray(), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE)
    }

    private companion object {
        /** Entre los dos, menos que el límite de la búsqueda entera ([StreamSearch]). */
        const val MANIFEST_TIMEOUT_MS = 6_000L
        const val ADDON_TIMEOUT_MS = 17_000L
    }
}
