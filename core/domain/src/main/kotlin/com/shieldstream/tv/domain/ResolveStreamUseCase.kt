package com.shieldstream.tv.domain

import com.shieldstream.tv.model.EpisodeNames
import com.shieldstream.tv.model.RdTorrentFile
import com.shieldstream.tv.model.RdTorrentInfo
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

interface ResolveStreamTexts {
    fun requestingLink(service: String): String
    fun lookingInLibrary(service: String): String
    fun unrestrictingLink(): String
    fun addingToDebrid(service: String): String
    fun couldNotReadMagnet(service: String): String
    fun noVideoFiles(): String
    fun checkingCache(service: String): String
    fun sourceNotCached(service: String): String
    fun noLinks(service: String): String
    fun directMagnetUnsupported(service: String): String
    fun resolutionError(): String
    fun torrentStatus(service: String, status: String): String
}

class ResolveStreamUseCase(
    private val realDebrid: RealDebridRepository,
    private val allDebridTorrents: AllDebridRepository,
    private val torBox: TorBoxRepository,
    private val torrentio: TorrentioLinkResolver,
    private val allDebrid: AllDebridAuthRepository,
    private val selectedDebrid: Flow<DebridService>,
    private val texts: ResolveStreamTexts,
    /** Servicio de reserva: si el principal falla, el mismo torrent se pide a este. */
    private val backupDebrid: Flow<DebridService?> = flowOf(null),
) {
    operator fun invoke(source: StreamSource): Flow<ResolveState> = flow {
        var failure: ResolveState.Failed? = null
        resolve(source, null).collect { state -> if (state is ResolveState.Failed) failure = state else emit(state) }
        val failed = failure ?: return@flow
        val backup = backupFor(source, failed)
        if (backup == null) {
            emit(failed)
            return@flow
        }
        val magnet = source.magnet.ifBlank { "magnet:?xt=urn:btih:${source.infoHash}" }
        var backupFailed = false
        resolve(source.copy(resolveUrl = null, magnet = magnet), backup).collect { state ->
            // Si tampoco puede la reserva se cuenta el fallo del principal, que es el que hay que arreglar.
            if (state is ResolveState.Failed) backupFailed = true else emit(state)
        }
        if (backupFailed) emit(failed)
    }

    private suspend fun backupFor(source: StreamSource, failure: ResolveState.Failed): DebridService? {
        if (source.directUrl != null || !INFO_HASH.matches(source.infoHash)) return null
        val backup = backupDebrid.first()?.takeIf { it != selectedDebrid.first() } ?: return null
        // Que el principal no la tenga en caché es lo normal: solo se prueba la reserva si se sabe que ella sí.
        if (failure.notCached) {
            val ready = backup == DebridService.TORBOX && runCatching { torBox.cachedAmong(listOf(source.infoHash)) }.getOrNull()?.isNotEmpty() == true
            if (!ready) return null
        }
        return backup
    }

    private fun resolve(source: StreamSource, forced: DebridService?): Flow<ResolveState> = flow {
        source.directUrl?.let {
            emit(ResolveState.Ready(it))
            return@flow
        }

        source.resolveUrl?.let { url ->
            val service = source.debrid ?: selectedDebrid.first().title
            emit(ResolveState.Progress(texts.requestingLink(service)))
            val result = torrentio.resolve(url, service)
            when (val link = result) {
                is DebridLink.Ready -> emit(ResolveState.Ready(link.url))
                is DebridLink.Problem -> emit(ResolveState.Failed(link.message, notCached = link.notCached))
            }
            return@flow
        }

        val service = forced ?: selectedDebrid.first()
        val debrid: MagnetDebridRepository = when (service) {
            DebridService.REAL_DEBRID -> realDebrid
            DebridService.ALLDEBRID -> allDebridTorrents
            DebridService.TORBOX -> torBox
            else -> {
                // Sin resolución propia (Premiumize, Debrid-Link, Offcloud): el torrent se resuelve a través de
                // Torrentio con la clave del servicio.
                val url = torrentio.resolveUrlFor(service, source.infoHash, source.fileIdx, source.fileName)
                    ?: error(texts.directMagnetUnsupported(service.title))
                emit(ResolveState.Progress(texts.requestingLink(service.title)))
                when (val link = torrentio.resolve(url, service.title)) {
                    is DebridLink.Ready -> emit(ResolveState.Ready(link.url))
                    is DebridLink.Problem -> emit(ResolveState.Failed(link.message, notCached = link.notCached))
                }
                return@flow
            }
        }

        emit(ResolveState.Progress(texts.lookingInLibrary(service.title)))
        val existingId = debrid.findDownloaded(source.infoHash)
        if (existingId != null) {
            val info = debrid.torrentInfo(existingId)
            val link = pickFile(info.files, source)?.let { info.linkFor(it) }
            if (link != null) {
                emit(ResolveState.Progress(texts.unrestrictingLink()))
                emit(ResolveState.Ready(debrid.unrestrict(link)))
                return@flow
            }
        }

        emit(ResolveState.Progress(texts.addingToDebrid(service.title)))
        val torrentId = debrid.addMagnet(source.magnet)
        var keep = false
        try {
            if (debrid.requiresFileSelection) {
                val converted = poll(debrid, service.title, torrentId, MAGNET_TIMEOUT_MS) {
                    it.status == RdTorrentInfo.STATUS_WAITING_SELECTION ||
                        it.status == RdTorrentInfo.STATUS_DOWNLOADED
                } ?: error(texts.couldNotReadMagnet(service.title))

                if (converted.status == RdTorrentInfo.STATUS_WAITING_SELECTION) {
                    val target = pickFile(converted.files, source)
                        ?: error(texts.noVideoFiles())
                    debrid.selectFiles(torrentId, listOf(target.id))
                }
            }

            emit(ResolveState.Progress(texts.checkingCache(service.title)))
            val ready = poll(debrid, service.title, torrentId, CACHE_TIMEOUT_MS) { it.status == RdTorrentInfo.STATUS_DOWNLOADED }
            if (ready == null) {
                emit(ResolveState.Failed(texts.sourceNotCached(service.title), notCached = true))
                return@flow
            }

            val link = pickFile(ready.files, source)?.let { ready.linkFor(it) }
                ?: ready.links.firstOrNull()?.takeIf { source.season == null || ready.links.size == 1 }
                ?: error(texts.noLinks(service.title))

            emit(ResolveState.Progress(texts.unrestrictingLink()))
            val url = debrid.unrestrict(link)
            keep = true
            emit(ResolveState.Ready(url))
        } finally {
            if (!keep) withContext(NonCancellable) { debrid.deleteTorrent(torrentId) }
        }
    }.catch { e ->
        emit(
            ResolveState.Failed(
                e.message ?: texts.resolutionError(),
                blocked = e is TorrentBlockedException,
            ),
        )
    }

    private fun pickFile(files: List<RdTorrentFile>, source: StreamSource): RdTorrentFile? {
        val videos = files.filter { it.isVideo }.ifEmpty { files }
        source.fileName?.let { name ->
            videos.firstOrNull { it.name.substringAfterLast('/').equals(name, ignoreCase = true) }
                ?.let { return it }
        }
        val season = source.season
        val episode = source.episode
        if (season != null && episode != null) {
            EpisodeNames.pick(videos.map { it.name }, season, episode)?.let { return videos[it] }
            source.fileIdx?.let { idx -> files.firstOrNull { it.id == idx + 1 }?.let { return it } }
            // Mejor que falle y se pruebe otra fuente que poner otro capítulo (antes se cogía el archivo más grande).
            return videos.singleOrNull()?.takeUnless { EpisodeNames.isAnother(it.name.substringAfterLast('/'), season, episode) }
        }
        source.fileIdx?.let { idx ->
            files.firstOrNull { it.id == idx + 1 }?.let { return it }
        }
        return videos.maxByOrNull { it.sizeBytes }
    }

    private suspend fun poll(
        debrid: MagnetDebridRepository,
        service: String,
        torrentId: String,
        timeoutMs: Long,
        done: (RdTorrentInfo) -> Boolean,
    ): RdTorrentInfo? {
        val attempts = (timeoutMs / POLL_INTERVAL_MS).toInt() + 1
        repeat(attempts) { attempt ->
            if (attempt > 0) delay(POLL_INTERVAL_MS)
            val info = debrid.torrentInfo(torrentId)
            if (info.status in RdTorrentInfo.STATUS_FAILED) {
                error(texts.torrentStatus(service, info.status))
            }
            if (done(info)) return info
        }
        return null
    }

    private companion object {
        val INFO_HASH = Regex("[0-9a-fA-F]{40}|[A-Za-z2-7]{32}")

        const val POLL_INTERVAL_MS = 1_000L

        const val MAGNET_TIMEOUT_MS = 15_000L

        const val CACHE_TIMEOUT_MS = 6_000L
    }
}
