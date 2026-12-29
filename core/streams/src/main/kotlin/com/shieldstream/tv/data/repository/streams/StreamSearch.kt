package com.shieldstream.tv.data.repository.streams

import com.shieldstream.tv.data.repository.StreamLog
import com.shieldstream.tv.data.repository.StreamTexts
import com.shieldstream.tv.data.repository.StreamSecrets
import com.shieldstream.tv.data.repository.StreamSettings
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.domain.StreamResults
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.network.api.TorrentioApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * Búsqueda de fuentes de un título: lanza a la vez todos los buscadores activos y va emitiendo lo que llega, con
 * cada fuente en la sección de su buscador y, para los que aún no han respondido o no han dado nada, el motivo.
 * Cada buscador vive en su propio fichero; aquí solo se reparten y se juntan.
 */
class StreamSearch(
    private val tmdb: TmdbApi,
    torrentio: TorrentioApi,
    private val store: StreamSecrets,
    private val settings: StreamSettings,
    private val texts: StreamTexts,
    private val key: () -> String,
) {
    private val titles = ReleaseTitles(tmdb, key)
    private val indexers = TorrentIndexers(torrentio, texts)
    private val addons = AddonStreams(torrentio, store, settings, titles, texts)
    private val torrentioSearch = TorrentioSearch(torrentio, store, settings, titles, addons, texts)
    private val scrapers = ScraperSearch(indexers, titles, texts, ::canPickFile)
    private val castellano = CastellanoSearch(torrentio, indexers, titles, texts, ::canPickFile)

    fun streams(item: CatalogItem, episode: Episode?): Flow<StreamResults> = channelFlow {
        val aioConfigured = !store.secret(ApiService.AIOSTREAMS).isNullOrBlank()
        val enabled = settings.sourceProviders()
        val addonsOnly = settings.addonsOnly()
        if (addonsOnly && !aioConfigured) error(texts.addonsOnlyWithoutAddons())
        // Los buscadores propios (castellano, The Pirate Bay, Knaben, Nyaa) dan torrents sueltos: se resuelven con el
        // servicio activo, sea cual sea (por su API o, si la app no la tiene, a través de Torrentio).
        val providers = SourceProvider.entries.filter {
            if (addonsOnly) it == SourceProvider.AIOSTREAMS
            else it in enabled && (it != SourceProvider.AIOSTREAMS || aioConfigured)
        }
        val imdbId = item.imdbId ?: resolveImdb(item) ?: error(texts.imdbMissing(item.title))
        val (type, streamId) = if (item.type == MediaType.TV) {
            val ep = episode ?: error(texts.pickEpisode())
            "series" to "$imdbId:${ep.season}:${ep.number}"
        } else {
            "movie" to imdbId.orEmpty()
        }
        val done = LinkedHashMap<SourceProvider, Result<List<StreamSource>>>()
        val partial = HashMap<SourceProvider, List<StreamSource>>() // Lo que ya ha dado un buscador que aún no ha acabado.
        val lock = Mutex()
        fun snapshot(): StreamResults {
            val sources = providers.flatMap { p ->
                (done[p]?.getOrNull() ?: partial[p].takeIf { p !in done }).orEmpty().map {
                    // Castellano (por sitio) y addons de Stremio (por addon) traen su propia sección.
                    val ownSection = (p == SourceProvider.CASTELLANO || p == SourceProvider.AIOSTREAMS) && it.provider.isNotBlank()
                    val section = if (ownSection) it.provider else texts.providerSection(p)
                    it.copy(id = "${p.name}:${it.id}", provider = section)
                }
            }.distinctBy { it.provider + ":" + if (it.resolveUrl == null) it.infoHash.lowercase() else it.id }
            val sections = providers.groupBy { texts.providerSection(it) }
            val withSources = sources.map { it.provider }.toSet()
            val pending = sections.filter { (_, ps) -> ps.any { it !in done } }.keys
            val unavailable = sections.mapNotNull { (section, ps) ->
                when {
                    // Los addons se reparten en secciones con su nombre: la genérica no está vacía si alguno dio fuentes.
                    section in pending || section in withSources ||
                        ps.any { done[it]?.getOrNull()?.isNotEmpty() == true } -> null
                    ps.all { done[it]?.isFailure == true } -> section to texts.notResponding()
                    else -> section to texts.noSources()
                }
            }.toMap()
            return StreamResults(sources, unavailable, pending)
        }
        send(snapshot())
        coroutineScope {
            providers.map { p ->
                launch {
                    val r = try {
                        Result.success(withTimeout(PROVIDER_TIMEOUT_MS) {
                            providerStreams(p, item, type, streamId) { list ->
                                lock.withLock {
                                    partial[p] = list
                                    send(snapshot())
                                }
                            }
                        })
                    } catch (e: TimeoutCancellationException) {
                        Result.failure(e)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    r.exceptionOrNull()?.let { StreamLog.w("Catalog", "${texts.providerTitle(p)} falló: ${it.message}") }
                    r.getOrNull()?.let { list ->
                        StreamLog.i("Catalog", "${p.name}: ${list.size} fuentes (${list.count { it.isCached }} ⚡) con ${settings.debridService().title}")
                    }
                    lock.withLock {
                        done[p] = r
                        send(snapshot())
                    }
                }
            }.joinAll()
        }
        if (snapshot().sources.isEmpty()) {
            val failed = done.filter { it.value.isFailure }
            failed.values.firstNotNullOfOrNull { r -> r.exceptionOrNull()?.takeIf { it is IllegalStateException && it !is CancellationException } }?.let { throw it }
            if (failed.isNotEmpty()) {
                val names = failed.keys.joinToString { texts.providerTitle(it) }
                error(texts.providerUnavailable(names))
            }
        }
    }

    private suspend fun providerStreams(
        p: SourceProvider,
        item: CatalogItem,
        type: String,
        streamId: String,
        onPartial: suspend (List<StreamSource>) -> Unit,
    ): List<StreamSource> =
        when (p) {
            SourceProvider.CASTELLANO -> castellano.streams(item, type, streamId)
            SourceProvider.AIOSTREAMS -> {
                // Sin servicio debrid solo se pueden reproducir los enlaces directos; los torrents sueltos fallarían.
                val onlyDirect = settings.addonsOnly() && !hasDebridKey()
                fun usable(list: List<StreamSource>) = if (onlyDirect) list.filter { it.resolveUrl != null } else list
                usable(addons.userAddons(item, type, streamId) { onPartial(usable(it)) })
            }
            SourceProvider.THEPIRATEBAY, SourceProvider.KNABEN, SourceProvider.NYAA -> scrapers.streams(p, item, streamId)
            SourceProvider.COMET -> addons.comet(item, type, streamId)
            SourceProvider.TORRENTIO, SourceProvider.PEERFLIX -> torrentioSearch.streams(p, item, type, streamId)
        }

    private suspend fun hasDebridKey(): Boolean = !store.secret(settings.debridService().apiService).isNullOrBlank()

    private suspend fun canPickFile(): Boolean = settings.canPickFile()

    private suspend fun resolveImdb(item: CatalogItem): String? {
        val numericId = item.id.toIntOrNull() ?: return null
        return runCatching {
            if (item.type == MediaType.TV) {
                tmdb.tvExternalIds(numericId, key()).imdb_id
            } else {
                tmdb.movieExternalIds(numericId, key()).imdb_id
            }
        }.getOrNull()
    }

    private companion object {
        const val PROVIDER_TIMEOUT_MS = 25_000L
    }
}
