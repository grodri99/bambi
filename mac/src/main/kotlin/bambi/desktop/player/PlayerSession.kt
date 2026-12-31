package bambi.desktop.player

import androidx.lifecycle.ViewModel
import bambi.desktop.engine.EngineState
import bambi.desktop.engine.MediaTrack
import bambi.desktop.engine.Thumbnailer
import bambi.desktop.engine.TrackKind
import bambi.desktop.engine.NoEngine
import bambi.desktop.engine.VideoEngine
import com.shieldstream.tv.domain.*
import com.shieldstream.tv.model.*
import com.shieldstream.tv.player.PlaybackSnapshot
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed interface PlayerUi {
    data class Resolving(val message: String, val attempt: Int, val total: Int) : PlayerUi
    data object Playing : PlayerUi
    data class Error(val message: String, val detail: String? = null) : PlayerUi
}

sealed interface SkipPromptUi {
    data object Hidden : SkipPromptUi
    data class Showing(val label: String, val targetMs: Long) : SkipPromptUi
}

sealed interface NextUpUi {
    data object Hidden : NextUpUi
    data class Showing(val label: String, val secondsLeft: Int) : NextUpUi
}

/** Opciones del temporizador de apagado. */
sealed interface SleepTimer {
    data object Off : SleepTimer
    data class Minutes(val minutes: Int) : SleepTimer
    data object EndOfEpisode : SleepTimer
}

/** Ajustes y perfil que la sesión lee al abrirse (el montaje los saca de SettingsRepository y ProfileRepository). */
data class PlayerOptions(
    val spanishOnly: Boolean = false,
    val spanishFirst: Boolean = false,
    val subtitlePreference: SubtitlePreference = SubtitlePreference.OFF,
    val autoNext: Boolean = true,
    val autoSkipIntro: Boolean = false,
    val videoFit: VideoFit = VideoFit.FIT,
    val subtitleAppearance: SubtitleAppearance = SubtitleAppearance(),
    val saveVideoFit: (VideoFit) -> Unit = {},
    val saveSubtitleAppearance: (SubtitleAppearance) -> Unit = {},
    /** Realce de voces (0, 1, 2) y ecualizador de Ajustes. */
    val voiceBoost: Int = 0,
    /** Al reanudar se retrocede esto, para pillar el hilo. */
    val resumeRewindMs: Long = 0,
    val audioDelayMs: Int = 0,
    val saveAudioDelay: (Int) -> Unit = {},
    /** De dónde salen las miniaturas al avanzar; null si en Ajustes están los saltos de 10 s. */
    val thumbnailer: ((String) -> Thumbnailer)? = null,
    val equalizer: com.shieldstream.tv.model.EqualizerPreset = com.shieldstream.tv.model.EqualizerPreset.OFF,
)

/** Sin buscador de subtítulos (pruebas y sesiones sin repositorio). */
private object NoSubtitles : SubtitleRepository {
    override suspend fun search(query: SubtitleQuery): List<ExternalSubtitle> = emptyList()
    override suspend fun download(subtitle: ExternalSubtitle, query: SubtitleQuery): SubtitleFile = error("sin buscador de subtítulos")
}

/** Espera a que [busy] devuelva false (p. ej. sin llamadas de red en vuelo), como mucho [limitMs]. */
suspend fun awaitIdle(limitMs: Long = 2_000, pollMs: Long = 50, busy: () -> Boolean) {
    val end = System.nanoTime() + limitMs * 1_000_000
    while (busy() && System.nanoTime() < end) delay(pollMs)
}

/**
 * Reglas de reproducción sobre un [VideoEngine]: cola de fuentes, reanudar, guardar progreso, saltos, siguiente episodio,
 * pistas recordadas, reintento y Trakt. Todo el tiempo sale de [scope], así que las pruebas usan tiempo virtual.
 */
class PlayerSession(
    engineFactory: () -> VideoEngine,
    resolve: (StreamSource) -> Flow<ResolveState>,
    private val holder: SelectedContentHolder,
    private val watchProgress: WatchProgressRepository,
    private val trakt: TraktRepository,
    private val skipSegments: SkipSegmentsRepository,
    private val trackMemory: TrackMemoryRepository,
    private val texts: Texts,
    private val options: PlayerOptions,
    private val scope: CoroutineScope,
    subtitleRepo: SubtitleRepository = NoSubtitles,
) : ViewModel(scope) {

    private var engineFailure: Throwable? = null
    val engine: VideoEngine = try { engineFactory() } catch (e: Exception) { engineFailure = e; NoEngine }

    private val request = holder.playback.value
    private val media = request?.media
    private val progressKey = request?.progressKey
    private val nextEpisode = request?.next
    private val memoryKey = media?.let { it.imdbId ?: "${it.type.name}:${it.title}" } ?: request?.label
    private val queue = SourceQueue(request?.sources.orEmpty(), resolve, texts, options.spanishOnly, options.spanishFirst)

    val title: String = request?.label.orEmpty()
    val hasNext: Boolean = nextEpisode != null
    private var playingFileName: String? = null
    val subtitles = SubtitleSession(scope, subtitleRepo, engine, texts, { media }, { playingFileName }, options.subtitleAppearance, options.saveSubtitleAppearance)
    private val _ui = MutableStateFlow<PlayerUi>(PlayerUi.Resolving(texts.get(StringsR.string.player_preparing), 1, 1))
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()
    private val _skipPrompt = MutableStateFlow<SkipPromptUi>(SkipPromptUi.Hidden)
    val skipPrompt: StateFlow<SkipPromptUi> = _skipPrompt.asStateFlow()
    private val _nextUp = MutableStateFlow<NextUpUi>(NextUpUi.Hidden)
    val nextUp: StateFlow<NextUpUi> = _nextUp.asStateFlow()
    private val _speed = MutableStateFlow(1f)
    val speed: StateFlow<Float> = _speed.asStateFlow()
    private val _volume = MutableStateFlow(100)
    val volume: StateFlow<Int> = _volume.asStateFlow()
    private val _muted = MutableStateFlow(false)
    val muted: StateFlow<Boolean> = _muted.asStateFlow()
    private val _fit = MutableStateFlow(options.videoFit)
    val videoFit: StateFlow<VideoFit> = _fit.asStateFlow()
    private val _audioDelay = MutableStateFlow(options.audioDelayMs)
    val audioDelayMs: StateFlow<Int> = _audioDelay.asStateFlow()

    /** Con miniaturas, ◀ ▶ eligen el punto en vez de saltar (el ajuste «Búsqueda en el reproductor»). */
    val seekThumbnails: Boolean = options.thumbnailer != null
    private val _previews = MutableStateFlow<SeekPreviews?>(null)
    val previews: StateFlow<SeekPreviews?> = _previews.asStateFlow()
    private var previewsSourceId: String? = null

    private val _goNext = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val goNext: SharedFlow<Unit> = _goNext.asSharedFlow()
    private val _backToSources = MutableSharedFlow<Unit>(replay = 1)
    val backToSources: SharedFlow<Unit> = _backToSources.asSharedFlow()
    private val _sleepFinished = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sleepTimerFinished: SharedFlow<Unit> = _sleepFinished.asSharedFlow()

    private var started = false
    private var closed = false
    private var databaseSegments = SkipSegments.NONE
    private var chaptersSeen: List<bambi.desktop.engine.Chapter> = emptyList()
    private var segments = SkipSegments.NONE
    private val autoSkipped = mutableSetOf<String>()
    private var nextUpDismissed = false
    private var nextUpShownAt = -1L
    private var prefetched = false
    private var wentNext = false

    private var loadsIssued = 0
    private var resolvedUrl: String? = null
    private var currentSourceId: String? = null
    private var retries = 0
    private var wasPlaying = false
    private var readyHandled = false
    private var tracksApplied = false
    private var endHandled = false
    private var lastPositionMs = 0L
    private var lastDropMs: Long? = null
    /** Dónde seguir con un enlace recién renovado, y dónde se renovó por última vez (para no insistir en el mismo punto). */
    private var renewedLinkPositionMs: Long? = null
    private var lastRenewalMs: Long? = null
    private var lastScrobble: ScrobbleAction? = null
    /** Lo que llega de otra tele se queda en pausa, listo, hasta que se le da a seguir. */
    private var holdAtStart = request?.from != null
    /**
     * Lo que suena es el clip de error de un addon, no el título: no cuenta para el progreso ni para Trakt. Al reanudar,
     * el clip acababa al momento (dura menos que el punto guardado) y la película quedaba como vista.
     */
    private var errorSlate = false
    private var resolveJob: Job? = null
    private var saverJob: Job? = null

    fun start() {
        if (started) return
        started = true
        engineFailure?.let {
            val cause = generateSequence(it) { e -> e.cause }.last()
            System.err.println("[player] motor: $cause")
            _ui.value = PlayerUi.Error(texts.get(StringsR.string.desktop_player_engine_missing), cause.message)
            return
        }
        if (request == null || request.sources.isEmpty()) {
            _ui.value = PlayerUi.Error(texts.get(StringsR.string.player_no_source_selected))
            return
        }
        loadSegments()
        scope.launch { subtitles.notice.collect { n -> if (n != null) { _notice.value = n; subtitles.clearNotice() } } }
        scope.launch { engine.state.collect(::onEngineState) }
        engine.setAudioFilter(AudioFilters.build(options.voiceBoost, options.equalizer))
        if (options.audioDelayMs != 0) engine.setAudioDelay(options.audioDelayMs)
        restoreFromPreviousEpisode()
        playFrom(0)
    }

    /** Al pasar solo de capítulo se mantienen la velocidad y el temporizador. */
    private fun restoreFromPreviousEpisode() {
        val carry = holder.consumeCarryOver() ?: return
        val now = nowMs()
        if (now - carry.createdAtMs > CARRY_VALID_MS) return
        if (carry.speed in SPEEDS) _speed.value = carry.speed
        val minutes = carry.sleepMinutes ?: return
        sleep.resume(minutes, ((carry.sleepAtMs ?: return) - now).coerceAtLeast(1_000L))
    }

    private fun nowMs() = System.nanoTime() / 1_000_000

    private fun loadSegments() {
        val m = media ?: return
        val imdb = m.imdbId ?: return
        val s = m.season ?: return
        val e = m.episode ?: return
        scope.launch { databaseSegments = skipSegments.episode(imdb, s, e); updateSegments(); autoSkipped.clear() }
    }

    /** IntroDB y, para lo que no conoce, los capítulos del archivo (solo en series). */
    private fun updateSegments() {
        segments = if (media?.type == MediaType.TV) Chapters.merge(databaseSegments, Chapters.segments(chaptersSeen)) else databaseSegments
    }

    private fun playFrom(from: Int) {
        resolveJob?.cancel()
        resolveJob = scope.launch {
            queue.resolve(from).collect { event ->
                when (event) {
                    is QueueEvent.Resolving -> _ui.value = PlayerUi.Resolving(event.message, event.attempt, event.total)
                    is QueueEvent.Ready -> onSourceReady(event)
                    is QueueEvent.Fallback -> { _notice.value = event.notice; playFrom(event.index) }
                    is QueueEvent.Error -> sourceFailed(event.message)
                }
            }
        }
    }

    /** Fuente elegida a mano con el cambio automático apagado: se vuelve a la lista; si no, pantalla de error. */
    private fun sourceFailed(message: String, detail: String? = null) {
        if (request?.manualPick == true) {
            holder.reportPickedSourceFailed(message.lineSequence().lastOrNull { it.isNotBlank() } ?: message)
            _backToSources.tryEmit(Unit)
        } else {
            _ui.value = PlayerUi.Error(message, detail)
        }
    }

    private fun onSourceReady(event: QueueEvent.Ready) {
        resolvedUrl = event.url
        errorSlate = false
        currentSourceId = event.source.id
        openPreviews(event)
        playingFileName = event.source.fileName ?: event.source.title
        subtitles.onNewSource()
        val renewedAt = renewedLinkPositionMs
        renewedLinkPositionMs = null
        if (renewedAt == null) lastDropMs = null
        // Series: la fuente que arranca se recuerda para empezar el siguiente capítulo con una igual (como la tele).
        if (media?.type == com.shieldstream.tv.model.MediaType.TV && !event.source.id.startsWith("LOCAL:")) {
            memoryKey?.let { trackMemory.saveSource(it, com.shieldstream.tv.model.SourceMemory.signature(event.source)) }
        }
        val resumeAt = renewedAt ?: savedResumePosition()
        resetPerLoad()
        loadNow(event.url, resumeAt)
        if (resumeAt > 0 && renewedAt == null) _notice.value = texts.get(StringsR.string.player_resume_from, formatTime(resumeAt))
        if (event.index > 0 && renewedAt == null) _notice.value = texts.get(StringsR.string.player_switched_source, describe(event.source))
        _ui.value = PlayerUi.Playing
        startSaver()
    }

    private fun openPreviews(event: QueueEvent.Ready) {
        val thumbnailer = options.thumbnailer ?: return
        val current = _previews.value
        if (current != null && previewsSourceId == event.source.id) { current.renew(event.url); return }
        current?.close()
        previewsSourceId = event.source.id
        _previews.value = SeekPreviews(event.url, open = thumbnailer)
    }

    private fun describe(s: StreamSource) = listOfNotNull(
        s.quality.label.takeIf { s.quality != Quality.UNKNOWN },
        s.hdrType.label.takeIf { s.isHdr },
        texts.get(StringsR.string.player_castellano).takeIf { s.advertisesSpanishAudio },
    ).joinToString(" · ").ifBlank { s.title.take(40) }

    private fun resetPerLoad() {
        readyHandled = false; tracksApplied = false; endHandled = false; wasPlaying = false
        queue.onLoaded()
    }

    private fun loadNow(url: String, startMs: Long) {
        loadsIssued++
        engine.load(url, startMs, if (options.spanishFirst) listOf("es", "spa") else emptyList())
        engine.setSpeed(_speed.value)
        applyVolume()
        // En solo castellano se espera a comprobar el audio antes de dejar sonar.
        if (holdAtStart || options.spanishOnly && !queue.spanishChecked) engine.setPaused(true)
    }

    private fun savedResumePosition(): Long {
        if (request?.fromStart == true) return 0L
        val key = progressKey ?: return 0L
        val saved = watchProgress.get(key)?.takeIf { it.isResumable }?.positionMs ?: return 0L
        return (saved - options.resumeRewindMs).coerceAtLeast(0L)
    }

    // --- Reglas sobre el estado del motor -------------------------------------------------------------

    private fun onEngineState(s: EngineState) {
        if (closed || errorSlate || s.loadId != loadsIssued) return // estado de una carga anterior
        if (s.positionMs > 0) lastPositionMs = s.positionMs
        _previews.value?.hold(s.buffering && !s.paused)
        if (s.ready && s.chapters != chaptersSeen) { chaptersSeen = s.chapters; updateSegments() }
        if (s.error != null) { onError(s); return }
        // Antes que nada: el clip de error de un addon no cuenta como empezado.
        if (s.ready && !readyHandled && s.durationMs > 0) {
            readyHandled = true
            if (checkErrorSlate(s.durationMs)) return
        }
        val playing = s.ready && !s.paused && !s.buffering
        if (playing && !wasPlaying) { holdAtStart = false; retries = 0; queue.everPlayed = true; scrobble(ScrobbleAction.START, s) }
        if (!playing && wasPlaying) { saveProgress(); if (s.paused) scrobble(ScrobbleAction.PAUSE, s) }
        wasPlaying = playing
        if (s.ready) {
            if (!tracksApplied && s.tracks.any { it.kind == TrackKind.AUDIO }) {
                if (!checkTracks(s)) return
            }
        }
        if (s.ended && !endHandled) {
            endHandled = true
            if (endedTooSoon(s)) onDropped(s) else onEnded(s)
            return
        }
        if (s.durationMs > 0 && s.ready) {
            updateSkipPrompt(s.positionMs)
            updateNextUp(s.positionMs, s.durationMs)
        }
    }

    /** Devuelve true si el vídeo es el de error de un addon (se cambia de fuente o se avisa). */
    private fun checkErrorSlate(durationMs: Long): Boolean {
        when (val action = queue.checkErrorSlate(durationMs) ?: return false) {
            is QueueAction.SwitchSource -> switchSource(action)
            is QueueAction.FatalError -> {
                errorSlate = true
                resolvedUrl = null
                engine.setPaused(true)
                sourceFailed(action.message)
            }
            else -> return false
        }
        return true
    }

    /** Devuelve false si se ha cambiado de fuente. */
    private fun checkTracks(s: EngineState): Boolean {
        val audioTracks = s.tracks.filter { it.kind == TrackKind.AUDIO }
        when (val a = queue.checkSpanishAudio(audioTracks.map { it.language })) {
            QueueAction.Ignored -> Unit
            QueueAction.AudioAccepted -> if (options.spanishOnly && !holdAtStart) engine.setPaused(false)
            is QueueAction.Notice -> _notice.value = a.message
            is QueueAction.FatalError -> { engine.setPaused(true); resolvedUrl = null; sourceFailed(a.message); return false }
            is QueueAction.SwitchSource -> { switchSource(a, savePosition = true); return false }
        }
        tracksApplied = true
        applyRememberedTracks(s.tracks)
        return true
    }

    /**
     * Con «Castellano primero» o «Solo castellano», si el archivo trae latino y castellano se elige el castellano
     * (como la tele, #28). Nunca por encima de una pista recordada para este título.
     */
    private fun applyCastilianAudio(key: String, tracks: List<MediaTrack>) {
        if (!options.spanishFirst || trackMemory.audio(key) != null) return
        val audio = tracks.filter { it.kind == TrackKind.AUDIO }
        val index = com.shieldstream.tv.domain.CastilianAudio.pick(audio.map { com.shieldstream.tv.domain.CastilianAudio.Track(it.language, it.title) }) ?: return
        audio[index].takeIf { !it.selected }?.let { engine.selectTrack(TrackKind.AUDIO, it.id) }
    }

    private fun applyRememberedTracks(tracks: List<MediaTrack>) {
        val key = memoryKey ?: return
        applyCastilianAudio(key, tracks)
        trackMemory.audio(key)?.let { lang ->
            tracks.firstOrNull { it.kind == TrackKind.AUDIO && it.language?.lowercase()?.let { l -> l == lang || l.startsWith("$lang-") } == true }
                ?.takeIf { !it.selected }?.let { engine.selectTrack(TrackKind.AUDIO, it.id) }
        }
        val subs = tracks.filter { it.kind == TrackKind.SUBTITLE }
        val remembered = trackMemory.subtitle(key)
        when {
            remembered == TrackMemoryRepository.SUBTITLES_OFF -> engine.selectTrack(TrackKind.SUBTITLE, null)
            remembered != null -> subs.firstOrNull { it.language?.lowercase()?.let { l -> l == remembered || l.startsWith("$remembered-") } == true }
                ?.let { engine.selectTrack(TrackKind.SUBTITLE, it.id) }
            else -> subs.firstOrNull { options.subtitlePreference.matches(it.language) }?.let { engine.selectTrack(TrackKind.SUBTITLE, it.id) }
        }
    }

    private fun switchSource(action: QueueAction.SwitchSource, savePosition: Boolean = false) {
        action.notice?.let { _notice.value = it }
        if (savePosition) { engine.setPaused(true); saveProgress() }
        resolvedUrl = null
        playFrom(action.index)
    }

    /** Un solo reintento en el mismo minuto; si vuelve a fallar, aviso (o vuelta a la lista si se eligió a mano). */
    private fun onError(s: EngineState, truncated: Boolean = false) {
        saveProgress()
        queue.onSourceOpenError(s.error!!)?.let { switchSource(it); return }
        val url = resolvedUrl
        if (retries < 1 && url != null) {
            retries++
            resetPerLoad()
            loadNow(url, lastPositionMs)
        } else if (!truncated && url != null && canRenewLink()) {
            // Los enlaces del debrid caducan (tras horas en pausa, por ejemplo): se pide otro de la misma fuente.
            lastRenewalMs = lastPositionMs
            renewedLinkPositionMs = lastPositionMs
            _notice.value = texts.get(StringsR.string.player_reconnecting)
            playFrom(queue.queueIndex)
        } else {
            System.err.println("[player] mpv: ${s.error}")
            sourceFailed(texts.get(StringsR.string.desktop_player_error), s.error)
        }
    }

    /** Solo si llegó a verse algo, y no dos veces en el mismo punto. */
    private fun canRenewLink() = lastPositionMs > 0 && lastRenewalMs.let { it == null || kotlin.math.abs(lastPositionMs - it) >= 10_000 }

    /** mpv también dice «fin» si el enlace se corta: solo es el final si queda muy poco (los metadatos no son exactos). */
    private fun endedTooSoon(s: EngineState) =
        s.durationMs > 0 && s.durationMs - lastPositionMs > maxOf(30_000L, s.durationMs / 50)

    private fun onDropped(s: EngineState) {
        // Cortado otra vez en el mismo sitio: el archivo está incompleto y reintentar no sirve.
        val previous = lastDropMs
        val again = previous != null && kotlin.math.abs(lastPositionMs - previous) < 10_000
        if (again) retries = 1
        lastDropMs = lastPositionMs
        onError(s.copy(error = "stream ended early"), truncated = again)
    }

    private fun onEnded(s: EngineState) {
        markFinished(s)
        scrobble(ScrobbleAction.STOP, s, 1f)
        if (sleep.endsWithEpisode) sleep.finish()
        else if (!nextUpDismissed && options.autoNext && nextEpisode != null) playNextNow()
        else _goNext.tryEmit(Unit) // Terminado y sin nada detrás: se vuelve a la ficha.
    }

    private fun updateSkipPrompt(position: Long) {
        val recap = segments.recap
        val intro = segments.intro
        if (options.autoSkipIntro) {
            val auto = listOfNotNull(recap?.let { "recap" to it }, intro?.let { "intro" to it })
                .firstOrNull { (name, seg) -> position in seg && seg.endMs - position > 2_000 && name !in autoSkipped }
            if (auto != null) {
                autoSkipped += auto.first
                engine.seekTo(auto.second.endMs)
                _notice.value = texts.get(if (auto.first == "recap") StringsR.string.player_recap_skipped else StringsR.string.player_intro_skipped)
                _skipPrompt.value = SkipPromptUi.Hidden
                return
            }
        }
        val prompt = when {
            recap != null && position in recap && recap.endMs - position > 2_000 -> SkipPromptUi.Showing(texts.get(StringsR.string.player_skip_recap), recap.endMs)
            intro != null && position in intro && intro.endMs - position > 2_000 -> SkipPromptUi.Showing(texts.get(StringsR.string.player_skip_intro), intro.endMs)
            else -> SkipPromptUi.Hidden
        }
        if (prompt != _skipPrompt.value) _skipPrompt.value = prompt
    }

    private fun updateNextUp(position: Long, duration: Long) {
        val next = nextEpisode
        if (next == null || !options.autoNext || !SegmentRules.canShowNextUp(duration) || wentNext) { _nextUp.value = NextUpUi.Hidden; return }
        val plan = SegmentRules.nextUpPlan(segments, duration)
        if (position < plan.cardFromMs) { nextUpDismissed = false; nextUpShownAt = -1L; _nextUp.value = NextUpUi.Hidden; return }
        if (nextUpDismissed) { _nextUp.value = NextUpUi.Hidden; return }
        if (nextUpShownAt < 0) nextUpShownAt = position
        val goAt = if (plan.autoAtMs < duration) minOf(maxOf(plan.autoAtMs, nextUpShownAt + SegmentRules.NEXT_UP_COUNTDOWN_MS), duration) else duration
        if (goAt < duration && position >= goAt) { playNextNow(); return }
        _nextUp.value = NextUpUi.Showing(next.label, ((goAt - position + 999) / 1000).toInt().coerceAtLeast(0))
        if (!prefetched) { prefetched = true; holder.prefetchNext(next) }
    }

    // --- Órdenes del usuario ----------------------------------------------------------------------------

    fun pause() = engine.setPaused(true)
    fun play() = engine.setPaused(false)
    fun togglePause() = engine.setPaused(!engine.state.value.paused)
    /** Hacia delante se queda unos segundos antes del final: llegar justo al final lo daba por visto sin querer. */
    fun seekBy(ms: Long) = seekTo(seekTarget(engine.state.value.positionMs, ms))

    /** A dónde lleva mover [from] en [ms], sin salirse del vídeo. */
    fun seekTarget(from: Long, ms: Long): Long {
        val d = engine.state.value.durationMs
        return (if (d > 0 && ms > 0) minOf(from + ms, maxOf(from, d - SEEK_END_MARGIN_MS)) else from + ms).coerceAtLeast(0)
    }
    fun seekTo(ms: Long) {
        val d = engine.state.value.durationMs
        engine.seekTo(if (d > 0) ms.coerceIn(0, d) else ms.coerceAtLeast(0))
    }

    fun selectTrack(kind: TrackKind, id: Int?) {
        engine.selectTrack(kind, id)
        val key = memoryKey ?: return
        val lang = engine.state.value.tracks.firstOrNull { it.kind == kind && it.id == id }?.language
        when {
            kind == TrackKind.AUDIO && !lang.isNullOrBlank() -> trackMemory.saveAudio(key, lang)
            kind == TrackKind.SUBTITLE && id == null -> trackMemory.saveSubtitlesOff(key)
            kind == TrackKind.SUBTITLE && !lang.isNullOrBlank() -> trackMemory.saveSubtitle(key, lang)
        }
    }

    fun skipSegment() {
        val p = _skipPrompt.value as? SkipPromptUi.Showing ?: return
        engine.seekTo(p.targetMs)
        _skipPrompt.value = SkipPromptUi.Hidden
    }

    fun playNextNow() {
        if (sleep.endsWithEpisode) { sleep.finish(); return }
        val next = nextEpisode ?: return
        if (wentNext) return
        wentNext = true
        markFinished(engine.state.value)
        scrobble(ScrobbleAction.STOP, engine.state.value, 1f)
        val now = nowMs()
        holder.carryToNext(
            SelectedContentHolder.CarryOver(_speed.value, (sleep.timer.value as? SleepTimer.Minutes)?.minutes, sleep.remainingMs?.let { now + it }, now),
        )
        holder.requestNext(next)
        _nextUp.value = NextUpUi.Hidden
        _goNext.tryEmit(Unit)
    }

    fun dismissNextUp() { nextUpDismissed = true; _nextUp.value = NextUpUi.Hidden }

    fun cycleSpeed() {
        val l = SPEEDS
        _speed.value = l[(l.indexOf(_speed.value) + 1) % l.size]
        engine.setSpeed(_speed.value)
    }

    /** [steps] pasos de 25 ms; null lo pone a cero. Vale para todo lo que se vea. */
    fun shiftAudioDelay(steps: Int?) {
        val ms = if (steps == null) 0 else _audioDelay.value + steps * ExtraPrefs.AUDIO_DELAY_STEP_MS
        _audioDelay.value = ms.coerceIn(-ExtraPrefs.MAX_AUDIO_DELAY_MS, ExtraPrefs.MAX_AUDIO_DELAY_MS)
        engine.setAudioDelay(_audioDelay.value)
        options.saveAudioDelay(_audioDelay.value)
    }

    fun setVolume(percent: Int) { _volume.value = percent.coerceIn(0, 100); _muted.value = false; applyVolume() }
    fun toggleMute() { _muted.value = !_muted.value; applyVolume() }
    private fun applyVolume() = engine.setVolume(if (_muted.value) 0 else _volume.value)

    fun cycleVideoFit() {
        val next = _fit.value.next()
        _fit.value = next
        options.saveVideoFit(next)
    }

    fun clearNotice() { _notice.value = null }

    // --- Temporizador de apagado -------------------------------------------------------------------------
    private val sleep = SleepTimerState(scope) {
        engine.setPaused(true)
        _notice.value = texts.get(StringsR.string.player_sleep_timer_paused)
        _sleepFinished.tryEmit(Unit)
    }
    val sleepTimer: StateFlow<SleepTimer> = sleep.timer
    val sleepRemainingMinutes: StateFlow<Int?> = sleep.remainingMinutes
    fun cycleSleepTimer() = sleep.cycle()

    // --- Progreso y cierre ---------------------------------------------------------------------------------

    private fun startSaver() {
        saverJob?.cancel()
        saverJob = scope.launch { while (isActive) { delay(10_000); saveProgress() } }
    }

    /** Por dónde va y con qué, para seguir en otra tele; null si todavía no ha arrancado. */
    internal fun snapshotForHandoff(): PlaybackSnapshot? {
        val key = progressKey ?: return null
        val sources = request?.sources ?: return null
        val s = engine.state.value
        if (errorSlate || s.loadId != loadsIssued || s.durationMs <= 0) return null
        return PlaybackSnapshot(
            progressKey = key,
            label = title,
            media = media,
            // Lo descargado aquí no está en la otra: sin fuentes, busca ella.
            sources = (sources.drop(queue.queueIndex) + sources.take(queue.queueIndex)).filterNot { it.id.startsWith("LOCAL:") }.take(HANDOFF_SOURCES),
            next = nextEpisode,
            positionMs = s.positionMs,
            durationMs = s.durationMs,
            trackKey = memoryKey,
            audio = memoryKey?.let(trackMemory::audio),
            subtitle = memoryKey?.let(trackMemory::subtitle),
        )
    }

    private fun saveProgress() {
        if (errorSlate) return
        val key = progressKey ?: return
        val s = engine.state.value
        if (s.loadId == loadsIssued && s.durationMs > 0 && s.positionMs > 0) watchProgress.save(key, s.positionMs, s.durationMs, currentSourceId)
    }

    private fun markFinished(s: EngineState) {
        val key = progressKey ?: return
        val d = s.durationMs.takeIf { it > 0 } ?: watchProgress.get(key)?.durationMs?.takeIf { it > 1 } ?: 1L
        watchProgress.save(key, d, d, currentSourceId)
    }

    private fun scrobble(action: ScrobbleAction, s: EngineState, fraction: Float? = null) {
        if (errorSlate) return
        val key = progressKey ?: return
        if (action == lastScrobble) return
        val f = fraction ?: if (s.durationMs > 0) s.positionMs.toFloat() / s.durationMs else watchProgress.get(key)?.fraction ?: return
        lastScrobble = action
        trakt.scrobble(key, f, action)
    }

    /**
     * Salida de la app (⌘Q, cerrar ventana): guarda el minuto, avisa de la pausa a Trakt y cierra el motor.
     * El llamante espera después a que Trakt reciba la llamada (ver [awaitIdle]).
     */
    fun close() {
        if (closed) return
        saveProgress()
        // En los créditos ya está vista: Trakt rechaza una pausa tan al final y no se enteraba.
        val s = engine.state.value
        val finished = s.durationMs > 0 && s.positionMs.toFloat() / s.durationMs >= WatchProgress.WATCHED_FRACTION
        scrobble(if (finished) ScrobbleAction.STOP else ScrobbleAction.PAUSE, s)
        closed = true
        sleep.cancel()
        saverJob?.cancel()
        _previews.value?.close()
        engine.close()
    }

    /** Al salir de la pantalla: guarda y cierra la visita (el original manda STOP). */
    override fun onCleared() {
        if (!closed) {
            saveProgress()
            if (!wentNext) scrobble(ScrobbleAction.STOP, engine.state.value)
            closed = true
            _previews.value?.close()
            engine.close()
        }
        super.onCleared()
    }

    private fun formatTime(ms: Long): String {
        val t = ms / 1000
        val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private companion object {
        val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)
        const val SEEK_END_MARGIN_MS = 5_000L
        const val CARRY_VALID_MS = 60_000L
        const val HANDOFF_SOURCES = 6
    }
}

/** Temporizador de apagado: 15, 30, 45, 60, 90 min, fin del episodio o apagado. */
class SleepTimerState(private val scope: CoroutineScope, private val onFinished: () -> Unit) {
    private val _timer = MutableStateFlow<SleepTimer>(SleepTimer.Off)
    val timer: StateFlow<SleepTimer> = _timer.asStateFlow()
    private val _remaining = MutableStateFlow<Int?>(null)
    val remainingMinutes: StateFlow<Int?> = _remaining.asStateFlow()
    private var job: Job? = null
    val endsWithEpisode get() = _timer.value == SleepTimer.EndOfEpisode

    fun cycle() {
        val next = when (val c = _timer.value) {
            SleepTimer.Off -> SleepTimer.Minutes(15)
            is SleepTimer.Minutes -> when (c.minutes) { 15 -> SleepTimer.Minutes(30); 30 -> SleepTimer.Minutes(45); 45 -> SleepTimer.Minutes(60); 60 -> SleepTimer.Minutes(90); else -> SleepTimer.EndOfEpisode }
            SleepTimer.EndOfEpisode -> SleepTimer.Off
        }
        cancel()
        _timer.value = next
        when (next) {
            SleepTimer.Off, SleepTimer.EndOfEpisode -> _remaining.value = null
            is SleepTimer.Minutes -> countDown(next.minutes * 60_000L)
        }
    }

    /** Lo que falta para apagar, si está contando. */
    var remainingMs: Long? = null
        private set

    /** Sigue una cuenta que venía del capítulo anterior. */
    fun resume(minutes: Int, leftMs: Long) {
        cancel()
        _timer.value = SleepTimer.Minutes(minutes)
        countDown(leftMs)
    }

    private fun countDown(totalMs: Long) {
        _remaining.value = minutesLeft(totalMs)
        remainingMs = totalMs
        job = scope.launch {
            var left = totalMs
            while (isActive && left > 0) {
                val step = minOf(left, 5_000L)
                delay(step); left -= step
                remainingMs = left
                val m = minutesLeft(left)
                if (m != _remaining.value) _remaining.value = m
            }
            if (isActive) finish()
        }
    }

    private fun minutesLeft(ms: Long) = ((ms + 59_999L) / 60_000L).toInt()

    fun finish() {
        if (_timer.value == SleepTimer.Off) return
        cancel(); _timer.value = SleepTimer.Off; _remaining.value = null
        onFinished()
    }

    fun cancel() { job?.cancel(); job = null; remainingMs = null }
}
