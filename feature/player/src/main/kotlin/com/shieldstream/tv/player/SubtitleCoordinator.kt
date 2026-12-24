package com.shieldstream.tv.player

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import com.shieldstream.tv.domain.CastilianAudio
import com.shieldstream.tv.domain.SubtitleRepository
import com.shieldstream.tv.model.ExternalSubtitle
import com.shieldstream.tv.model.ExternalSubtitleMemory
import com.shieldstream.tv.model.PlaybackMedia
import com.shieldstream.tv.model.SubtitlePreference
import com.shieldstream.tv.model.SubtitleQuery
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.abs

sealed interface ExternalSubsState {
    data object Idle : ExternalSubsState
    data class Searching(val language: String) : ExternalSubsState
    data class Results(
        val language: String,
        val items: List<ExternalSubtitle>,
        val evaluating: Boolean = false,
        val candidateCount: Int = 0,
        val referenceCues: Int = 0,
    ) : ExternalSubsState
    data class Downloading(val language: String, val item: ExternalSubtitle) : ExternalSubsState
    data class Attached(val label: String) : ExternalSubsState
    data class Error(val language: String, val message: String) : ExternalSubsState
}

@OptIn(UnstableApi::class)
internal class SubtitleCoordinator(
    private val scope: CoroutineScope,
    private val subtitles: SubtitleRepository,
    private val subtitlePreference: SubtitlePreference,
    private val texts: Texts,
    private val media: () -> PlaybackMedia?,
    private val playingFileName: () -> String?,
    private val sourceUrl: () -> String?,
    private val player: () -> Player?,
    private val notify: (String) -> Unit,
    private val referenceReader: EmbeddedReferenceReader,
    private val experimentalSyncEnabled: Boolean = true,
    /** Pista de subtítulos recordada para este título (null = sin preferencia por serie). */
    private val preferredSubtitle: () -> String? = { null },
    /** El usuario apagó los subtítulos para este título. */
    private val subtitlesOff: () -> Boolean = { false },
    /** Subtítulo externo elegido a mano en esta serie ([ExternalSubtitleMemory]); se repite en cada capítulo. */
    private val rememberedExternal: () -> String? = { null },
    /** Cuando el vídeo no trae subtítulos (o no bastan): cuándo se habla en el audio. Null = solo los del vídeo. */
    private val speechReader: SpeechReferenceReader? = null,
    /** Solo pruebas en builds debug: saltarse los subtítulos del vídeo para probar la sincronía por audio. */
    private val forceAudioSync: () -> Boolean = { false },
    /** Huella del archivo para buscar subtítulos hechos para él (van a tiempo sin sincronizar). */
    private val videoHash: suspend (url: String) -> VideoHash? = { null },
) {
    private var cachedHash: Pair<String, VideoHash?>? = null

    private suspend fun hashFor(url: String?): VideoHash? {
        if (url == null) return null
        cachedHash?.takeIf { it.first == url }?.let { return it.second }
        // La búsqueda no espera más que esto; si la huella llega tarde, queda lista para la siguiente.
        val job = hashJob?.takeIf { it.first == url }?.second
            ?: scope.async { videoHash(url).also { cachedHash = url to it } }.also { hashJob = url to it }
        return withTimeoutOrNull(HASH_WAIT_MS) { job.await() }
    }

    private var hashJob: Pair<String, Deferred<VideoHash?>>? = null

    private val _externalSubs = MutableStateFlow<ExternalSubsState>(ExternalSubsState.Idle)
    val externalSubs: StateFlow<ExternalSubsState> = _externalSubs.asStateFlow()

    private val _activeExternal = MutableStateFlow<ActiveExternalSubtitle?>(null)
    val activeExternal: StateFlow<ActiveExternalSubtitle?> = _activeExternal.asStateFlow()

    private val _subtitleTiming = MutableStateFlow(SubtitleTiming())
    val subtitleTiming: StateFlow<SubtitleTiming> = _subtitleTiming.asStateFlow()

    private val _syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Off)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private var subtitleDefaultHandled = false
    private var subsJob: Job? = null
    private var syncJob: Job? = null
    private var currentExternal: ExternalSubtitle? = null
    private var cachedReference: Pair<String, ReferenceReadResult>? = null
    private var operationGeneration = 0L

    /** Aparte de [operationGeneration]: buscar otro subtítulo no interrumpe la sincronía del que ya se ve. */
    private var searchGeneration = 0L

    private data class PendingCandidate(
        val item: ExternalSubtitle,
        val active: ActiveExternalSubtitle,
        /** Recién descargado: ya se ve, y si no se sincroniza se queda tal cual (sin desfase). */
        val fresh: Boolean = false,
        /** Cómo estaba la sincronía antes de reintentar, para dejarla igual si el reintento no sale. */
        val previousStatus: SyncStatus = SyncStatus.Off,
    )

    private var pendingCandidate: PendingCandidate? = null

    fun onNewSource() {
        operationGeneration++
        searchGeneration++
        subtitleDefaultHandled = false
        subsJob?.cancel()
        syncJob?.cancel()
        cachedReference = null
        pendingCandidate = null
        currentExternal = null
        _activeExternal.value = null
        _subtitleTiming.value = SubtitleTiming()
        _syncStatus.value = SyncStatus.Off
        _externalSubs.value = ExternalSubsState.Idle
    }

    fun onPlaybackStopped() {
        operationGeneration++
        searchGeneration++
        subsJob?.cancel()
        syncJob?.cancel()
        pendingCandidate = null
        val active = _activeExternal.value
        _externalSubs.value = if (active != null) ExternalSubsState.Attached(active.label) else ExternalSubsState.Idle
        if (active == null) subtitleDefaultHandled = false
    }

    fun search(language: String, automatic: Boolean = false, remembered: String? = null) {
        if (!automatic) subtitleDefaultHandled = true
        val query = buildQuery(language) ?: run {
            _externalSubs.value = ExternalSubsState.Error(language, texts.get(StringsR.string.player_unknown_what_s_playing))
            return
        }
        subsJob?.cancel()
        val generation = ++searchGeneration
        _externalSubs.value = ExternalSubsState.Searching(language)
        Log.i(TAG, "SUBTITLE_SEARCH_START automatic=$automatic language=$language ${queryContext(query)}")
        subsJob = scope.launch {
            val hash = hashFor(sourceUrl())
            if (generation != searchGeneration) return@launch
            val hashedQuery = hash?.let { query.copy(videoHash = it.hash, videoSize = it.size) } ?: query
            runCatching { subtitles.search(hashedQuery) }
                .onSuccess { items ->
                    if (generation != searchGeneration) return@onSuccess
                    Log.i(
                        TAG,
                        "SUBTITLE_SEARCH_RESULT total=${items.size} providers=${items.groupingBy { it.provider }.eachCount()} " +
                            "hashed=${hash != null} sameFile=${items.count { it.hashMatch }}",
                    )
                    if (items.isEmpty()) {
                        _externalSubs.value = ExternalSubsState.Results(language, items)
                        if (automatic) notify(texts.get(StringsR.string.player_no_external_subtitles_found_in_this_language))
                    } else if (automatic) {
                        // Con un subtítulo recordado de la serie, primero el del mismo grupo de release y proveedor.
                        // Primero uno hecho para este mismo archivo; si no, el del grupo de release recordado.
                        val best = items.sortedWith(
                            compareByDescending<ExternalSubtitle> { it.hashMatch }.thenByDescending { item ->
                                remembered?.let { ExternalSubtitleMemory.score(item, it) } ?: 0
                            }.thenByDescending { it.matchScore }.thenBy { it.hearingImpaired },
                        ).first()
                        if (remembered != null) Log.i(TAG, "SUBTITLE_REMEMBERED ${externalContext(best)}")
                        downloadAndSync(best, query)
                    } else {
                        _externalSubs.value = ExternalSubsState.Results(language, items)
                    }
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (generation != searchGeneration) return@onFailure
                    Log.w(TAG, "SUBTITLE_SEARCH_FAILURE language=$language error=${it.message}")
                    _externalSubs.value = ExternalSubsState.Error(language, it.message ?: texts.get(StringsR.string.player_error_searching_subtitles))
                    if (automatic) notify(texts.get(StringsR.string.player_couldn_t_search_for_external_subtitles))
                }
        }
    }

    fun download(item: ExternalSubtitle) {
        val query = buildQuery(item.language) ?: return
        downloadAndSync(item, query)
    }

    private fun downloadAndSync(item: ExternalSubtitle, query: SubtitleQuery) {
        subtitleDefaultHandled = true
        val previous = _externalSubs.value
        subsJob?.cancel()
        syncJob?.cancel()
        val generation = ++operationGeneration
        _externalSubs.value = ExternalSubsState.Downloading(item.language, item)
        Log.i(TAG, "SUBTITLE_DOWNLOAD_START ${externalContext(item)}")
        subsJob = scope.launch {
            runCatching {
                val file = subtitles.download(item, query)
                val segments = withContext(Dispatchers.IO) { parseSubtitle(file.path, file.mimeType) }
                check(segments.isNotEmpty()) { texts.get(StringsR.string.player_the_subtitle_is_empty_or_unreadable) }
                file to segments
            }
                .onSuccess { (file, segments) ->
                    if (generation != operationGeneration) return@onSuccess
                    val candidate = PendingCandidate(
                        item = item,
                        active = ActiveExternalSubtitle(file.label, segments, SubtitleSync.intervalsOf(segments)),
                        fresh = true,
                    )
                    pendingCandidate = candidate
                    Log.i(TAG, "SUBTITLE_DOWNLOAD_SUCCESS ${externalContext(item)}")
                    if (item.hashMatch) {
                        // Hecho para este mismo archivo: va a tiempo tal cual, no hay nada que calcular.
                        Log.i(TAG, "SUBTITLE_SAME_FILE ${externalContext(item)}")
                        show(candidate)
                        pendingCandidate = null
                        _syncStatus.value = SyncStatus.Auto(SubtitleTiming())
                        notify(texts.get(StringsR.string.player_subtitles_same_file, candidate.active.label))
                    } else if (experimentalSyncEnabled) {
                        // El subtítulo se ve ya; la sincronía se calcula detrás y, si sale, se ajusta sola.
                        show(candidate)
                        startSync(candidate)
                    } else {
                        attachWithoutSync(candidate)
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    if (generation != operationGeneration) return@onFailure
                    Log.w(TAG, "SUBTITLE_DOWNLOAD_FAILURE ${externalContext(item)} error=${e.message}")
                    _externalSubs.value = when {
                        _activeExternal.value != null -> ExternalSubsState.Attached(_activeExternal.value!!.label)
                        previous is ExternalSubsState.Results -> previous
                        else -> ExternalSubsState.Error(item.language, e.message ?: texts.get(StringsR.string.player_couldn_t_download))
                    }
                }
        }
    }

    fun reset() {
        subsJob?.cancel()
        _externalSubs.value = ExternalSubsState.Idle
    }

    fun onManualSubtitleSelection() {
        subtitleDefaultHandled = true
    }

    fun disable() {
        operationGeneration++
        searchGeneration++
        // Sin esto el panel se quedaba en «Buscando…» para siempre si se cortaba una búsqueda a medias.
        _externalSubs.value = ExternalSubsState.Idle
        subsJob?.cancel()
        syncJob?.cancel()
        pendingCandidate = null
        _activeExternal.value = null
        currentExternal = null
        _subtitleTiming.value = SubtitleTiming()
        _syncStatus.value = SyncStatus.Off
    }

    fun adjustOffset(deltaMs: Long) {
        if (_activeExternal.value == null) return
        operationGeneration++
        syncJob?.cancel()
        val timing = _subtitleTiming.value.let { it.copy(offsetMs = it.offsetMs + deltaMs) }
        _subtitleTiming.value = timing
        _syncStatus.value = SyncStatus.Manual(timing)
    }

    fun autoSyncNow() {
        if (!experimentalSyncEnabled) return
        val active = _activeExternal.value ?: return
        val item = currentExternal ?: return
        startSync(PendingCandidate(item, active, previousStatus = _syncStatus.value), forceFresh = true)
    }

    fun onPlayerReady(player: Player, tracks: Tracks) = applySubtitlePreference(player, tracks)

    fun onTracksChanged(player: Player, tracks: Tracks) = applySubtitlePreference(player, tracks)

    private fun startSync(candidate: PendingCandidate, forceFresh: Boolean = false) {
        syncJob?.cancel()
        val generation = ++operationGeneration
        pendingCandidate = candidate
        _syncStatus.value = SyncStatus.Collecting(0)
        notify(texts.get(StringsR.string.player_sync_please_wait))
        syncJob = scope.launch {
            // Con un tope: pasado [SYNC_BUDGET_MS] se deja el subtítulo como está en vez de tener esperando.
            val finished = withTimeoutOrNull(SYNC_BUDGET_MS) { runSync(candidate, generation, forceFresh) }
            if (finished == null && generation == operationGeneration) {
                Log.i(TAG, "SYNC_BUDGET_EXCEEDED ${externalContext(candidate.item)}")
                failCandidate(candidate, SyncStatus.Unsure)
            }
        }
    }

    private suspend fun runSync(candidate: PendingCandidate, generation: Long, forceFresh: Boolean) {
        // 1.º, los subtítulos del propio vídeo (exactos cuando los hay); si no los trae o no bastan, el audio.
        val hasEmbeddedText = player()?.currentTracks?.groups?.any { it.type == C.TRACK_TYPE_TEXT } == true
        var failure: SyncStatus = SyncStatus.Unsure
        // Sin lector de audio (tests) siempre se intenta con los subtítulos del vídeo, como antes.
        if ((hasEmbeddedText && !forceAudioSync()) || speechReader == null) {
            when (val embedded = syncWithEmbedded(candidate, generation, forceFresh)) {
                is EmbeddedSyncOutcome.Synced -> {
                    if (generation == operationGeneration) commitCandidate(candidate, embedded.timing)
                    return
                }
                is EmbeddedSyncOutcome.Failed -> failure = embedded.status
                EmbeddedSyncOutcome.Cancelled -> return
            }
        } else {
            Log.i(TAG, "SYNC_NO_EMBEDDED_TEXT: directamente por el audio")
        }
        if (generation != operationGeneration) return
        val audioTiming = syncWithAudio(candidate, generation)
        if (generation != operationGeneration) return
        if (audioTiming != null) {
            Log.i(TAG, "SYNC_BY_AUDIO ${externalContext(candidate.item)} offset=${audioTiming.offsetMs}")
            commitCandidate(candidate, audioTiming)
        } else {
            failCandidate(candidate, failure)
        }
    }

    private sealed interface EmbeddedSyncOutcome {
        data class Synced(val timing: SubtitleTiming) : EmbeddedSyncOutcome
        data class Failed(val status: SyncStatus) : EmbeddedSyncOutcome
        data object Cancelled : EmbeddedSyncOutcome
    }

    /** Con las frases de los subtítulos que trae el vídeo; si 20 no bastan, una segunda lectura más larga. */
    private suspend fun syncWithEmbedded(candidate: PendingCandidate, generation: Long, forceFresh: Boolean): EmbeddedSyncOutcome {
        val referenceResult = readReference(generation, forceFresh)
        if (generation != operationGeneration) return EmbeddedSyncOutcome.Cancelled
        return when (referenceResult) {
            null -> EmbeddedSyncOutcome.Failed(SyncStatus.Unsure)
            is ReferenceReadResult.Failure -> EmbeddedSyncOutcome.Failed(SyncStatus.ReferenceError(referenceResult.failure))
            is ReferenceReadResult.Success -> {
                var timing = alignWith(referenceResult.reference, candidate)
                // Con pocas frases del vídeo (20, menos de un minuto) una versión distinta del subtítulo no se
                // reconoce: antes de rendirse se lee un trozo más largo y se compara otra vez.
                if (timing == null && referenceResult.reference.intervals.size < EXTENDED_REFERENCE_CUES) {
                    val url = sourceUrl()
                    val position = player()?.currentPosition ?: 0L
                    val more = url?.let { referenceReader.readMore(it, position, EXTENDED_REFERENCE_CUES) }
                    if (generation != operationGeneration) return EmbeddedSyncOutcome.Cancelled
                    if (more is ReferenceReadResult.Success) {
                        if (url != null) cachedReference = url to more
                        timing = alignWith(more.reference, candidate)
                    }
                }
                if (generation != operationGeneration) return EmbeddedSyncOutcome.Cancelled
                timing?.let { EmbeddedSyncOutcome.Synced(it) } ?: EmbeddedSyncOutcome.Failed(SyncStatus.Unsure)
            }
        }
    }

    /** Con los momentos en que se habla en el audio del vídeo; null si no sale nada fiable. */
    private suspend fun syncWithAudio(candidate: PendingCandidate, generation: Long): SubtitleTiming? {
        val reader = speechReader ?: return null
        val url = sourceUrl() ?: return null
        // La misma pista de audio que se oye: en un vídeo con doblaje y versión original cada una tiene sus tiempos.
        val audioLanguage = player()?.currentTracks?.groups
            ?.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.let { group -> (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { group.getTrackFormat(it).language } }
        val speech = reader.read(url, player()?.currentPosition ?: 0L, audioLanguage) ?: return null
        if (generation != operationGeneration) return null
        val result = withContext(Dispatchers.Default) {
            SubtitleSync.alignAudio(speech.intervals, speech.sampledWindow, candidate.active.intervals, isActive = { isActive })
        }
        Log.i(TAG, "SYNC_AUDIO_RESULT ${externalContext(candidate.item)} result=$result")
        return result?.timing
    }

    /** Desfase del subtítulo externo respecto a las frases del vídeo; null si no hay uno fiable. */
    private suspend fun alignWith(reference: EmbeddedReference, candidate: PendingCandidate): SubtitleTiming? {
        val ext = candidate.active
        val refs = reference.intervals
        Log.i(
            TAG,
            "SYNC_INPUT refs=${refs.size} window=${reference.sampledWindow.startMs}-${reference.sampledWindow.endMs} " +
                "track=${reference.track} external=${ext.intervals.size}",
        )
        val result = withContext(Dispatchers.Default) {
            SubtitleSync.align(refs, listOf(reference.sampledWindow), ext.intervals, isActive = { isActive })
        }
        Log.i(TAG, "SYNC_RESULT ${externalContext(candidate.item)} result=$result")
        return result?.takeIf { SubtitleSync.shouldAutoApply(refs, reference.sampledWindow, ext.intervals, it) }?.timing
    }

    private suspend fun readReference(generation: Long, forceFresh: Boolean): ReferenceReadResult? {
        val url = sourceUrl() ?: return null
        val position = player()?.currentPosition ?: 0L
        if (!forceFresh) {
            cachedReference?.takeIf { it.first == url }?.second?.let { cached ->
                val reusable = when (cached) {
                    is ReferenceReadResult.Success -> position <= cached.reference.sampledWindow.endMs
                    is ReferenceReadResult.Failure -> !cached.failure.retryable
                }
                if (reusable) return cached
            }
        }
        val result = referenceReader.read(url, position)
        if (generation == operationGeneration &&
            (result !is ReferenceReadResult.Failure || !result.failure.retryable)
        ) {
            cachedReference = url to result
        }
        return result
    }

    private fun commitCandidate(candidate: PendingCandidate, timing: SubtitleTiming) {
        pendingCandidate = null
        currentExternal = candidate.item
        _activeExternal.value = candidate.active
        _subtitleTiming.value = timing
        // El panel no se toca: el subtítulo ya se veía y el usuario puede estar cambiando otra cosa en él.
        _syncStatus.value = SyncStatus.Auto(timing)
        notify(
            if (abs(timing.offsetMs) < 200 && timing.scale == 1.0) {
                texts.get(StringsR.string.player_subtitles_checked_already_in_sync)
            } else {
                texts.get(StringsR.string.player_subtitles_synced, timing.describe(texts))
            },
        )
    }

    /** Pone el subtítulo descargado en pantalla ya, sin desfase, mientras se calcula la sincronía. */
    private fun show(candidate: PendingCandidate) {
        currentExternal = candidate.item
        _activeExternal.value = candidate.active
        _subtitleTiming.value = SubtitleTiming()
        _externalSubs.value = ExternalSubsState.Attached(candidate.active.label)
    }

    private fun attachWithoutSync(candidate: PendingCandidate) {
        pendingCandidate = null
        currentExternal = candidate.item
        _activeExternal.value = candidate.active
        _subtitleTiming.value = SubtitleTiming()
        _syncStatus.value = SyncStatus.Off
        _externalSubs.value = ExternalSubsState.Attached(candidate.active.label)
        notify(texts.get(StringsR.string.player_subtitles_attached, candidate.active.label))
    }

    private fun failCandidate(candidate: PendingCandidate, status: SyncStatus) {
        pendingCandidate = null
        // El subtítulo ya se está viendo: se queda como está (recién puesto, sin desfase; en un reintento, con el
        // ajuste que tenía).
        _syncStatus.value = if (candidate.fresh) status else candidate.previousStatus
        notifyFailure(status)
    }

    private fun notifyFailure(status: SyncStatus) {
        val missingReference = status is SyncStatus.ReferenceError && !status.failure.retryable
        notify(
            if (missingReference) {
                texts.get(StringsR.string.player_subtitles_added_if_they_re_out_of)
            } else {
                texts.get(StringsR.string.player_couldn_t_sync_the_subtitles_automatically_audio)
            },
        )
    }

    private fun buildQuery(language: String): SubtitleQuery? {
        val media = media() ?: return null
        return SubtitleQuery(media = media, language = language, fileName = playingFileName())
    }

    private fun externalContext(item: ExternalSubtitle?): String = item?.let {
        "provider=${it.provider} id=${it.id.hashCode().toUInt()} release=${it.release.take(100).ifBlank { "unknown" }}"
    } ?: "subtitle=none"

    private fun queryContext(query: SubtitleQuery): String {
        val media = query.media
        return "title=${media.title.take(80)} original=${media.originalTitle?.take(80)} year=${media.year} " +
            "season=${media.season} episode=${media.episode} file=${query.fileName?.take(100)}"
    }

    private fun parseSubtitle(path: String, mimeType: String): List<CuesWithTiming> {
        val format = Format.Builder().setSampleMimeType(mimeType).build()
        val factory = DefaultSubtitleParserFactory()
        if (!factory.supportsFormat(format)) return emptyList()
        val parser = factory.create(format)
        val out = ArrayList<CuesWithTiming>()
        parser.parse(File(path).readBytes(), SubtitleParser.OutputOptions.allCues()) { out += it }
        parser.reset()
        return out.filter { it.startTimeUs != C.TIME_UNSET }.sortedBy { it.startTimeUs }
    }

    private fun applySubtitlePreference(player: Player, tracks: Tracks) {
        if (subtitleDefaultHandled) return
        if (_activeExternal.value != null) {
            subtitleDefaultHandled = true
            return
        }
        if (subtitlesOff()) {
            subtitleDefaultHandled = true
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            return
        }
        // Un externo elegido a mano en el capítulo anterior manda sobre las pistas del vídeo.
        val rememberedExternalSignature = rememberedExternal()
        val rememberedExternalLanguage = rememberedExternalSignature?.let(ExternalSubtitleMemory::language)
        if (rememberedExternalLanguage != null) {
            subtitleDefaultHandled = true
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            notify(texts.get(StringsR.string.player_finding_remembered_external_subtitle))
            search(rememberedExternalLanguage, automatic = true, remembered = rememberedExternalSignature)
            return
        }
        val remembered = preferredSubtitle()
        if (remembered != null) {
            val rememberedCandidate = bestSubtitleTrack(tracks) { language ->
                language?.startsWith(remembered) == true
            }
            if (rememberedCandidate != null) {
                subtitleDefaultHandled = true
                val (group, index) = rememberedCandidate
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                    .build()
                return
            }
        }
        if (subtitlePreference == SubtitlePreference.OFF) {
            subtitleDefaultHandled = true
            return
        }
        val candidate = bestSubtitleTrack(tracks) { language -> subtitlePreference.matches(language) }
        subtitleDefaultHandled = true
        // Los «forzados» solo traducen carteles y frases sueltas: con el audio en otro idioma no bastan. Se dejan
        // puestos mientras se busca uno completo, por si no lo hay.
        val onlyForced = candidate != null && isForced(candidate.first.getTrackFormat(candidate.second)) &&
            audioLanguage(tracks)?.let { !subtitlePreference.matches(it) } == true
        if (candidate != null && onlyForced) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(candidate.first.mediaTrackGroup, candidate.second))
                .build()
            search(subtitlePreference.code ?: return, automatic = true)
            return
        }
        if (candidate != null) {
            val (group, index) = candidate
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                .build()
            notify(
                when (subtitlePreference) {
                    SubtitlePreference.SPANISH -> texts.get(StringsR.string.player_embedded_spanish_subtitles)
                    SubtitlePreference.ENGLISH -> texts.get(StringsR.string.player_embedded_english_subtitles)
                    SubtitlePreference.OFF -> return
                },
            )
            return
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        notify(
            when (subtitlePreference) {
                SubtitlePreference.SPANISH -> texts.get(StringsR.string.player_no_embedded_spanish_subtitles_finding_external_subtitles)
                SubtitlePreference.ENGLISH -> texts.get(StringsR.string.player_no_embedded_english_subtitles_finding_external_subtitles)
                SubtitlePreference.OFF -> return
            },
        )
        search(subtitlePreference.code ?: return, automatic = true)
    }

    private fun bestSubtitleTrack(
        tracks: Tracks,
        matches: (String?) -> Boolean,
    ): Pair<Tracks.Group, Int>? = tracks.groups
        .filter { it.type == C.TRACK_TYPE_TEXT }
        .flatMap { group ->
            (0 until group.length)
                .filter { group.isTrackSupported(it) }
                .map { group to it }
        }
        .filter { (group, index) -> matches(group.getTrackFormat(index).language) }
        .minByOrNull { (group, index) ->
            val format = group.getTrackFormat(index)
            (if (isForced(format)) 4 else 0) +
                (if (format.sampleMimeType == androidx.media3.common.MimeTypes.APPLICATION_PGS) 2 else 0) +
                // Con castellano y latino a la vez, el castellano.
                (if (CastilianAudio.isSpanish(format.asTrack()) && CastilianAudio.isLatin(format.asTrack())) 1 else 0)
        }

    private fun Format.asTrack() = CastilianAudio.Track(language, label)

    /** Idioma del audio que se oye; null si no se sabe. */
    private fun audioLanguage(tracks: Tracks): String? = tracks.groups
        .firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
        ?.let { group -> (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { group.getTrackFormat(it).language } }
        ?.takeIf { it.isNotBlank() && it != "und" && it != "mul" }

    private fun isForced(f: Format): Boolean {
        val label = f.label.orEmpty().lowercase()
        return f.selectionFlags and C.SELECTION_FLAG_FORCED != 0 ||
            "forced" in label || "forzad" in label || "forcé" in label
    }

    private companion object {
        const val TAG = "SubSync"
        /** Frases del vídeo de la segunda lectura, cuando la primera no basta. */
        const val EXTENDED_REFERENCE_CUES = 60
        const val SYNC_BUDGET_MS = 40_000L
        const val HASH_WAIT_MS = 3_000L
    }
}
