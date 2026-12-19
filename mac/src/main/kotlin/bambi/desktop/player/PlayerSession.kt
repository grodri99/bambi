package bambi.desktop.player

import androidx.lifecycle.ViewModel
import bambi.desktop.engine.EngineState
import bambi.desktop.engine.MediaTrack
import bambi.desktop.engine.TrackKind
import bambi.desktop.engine.NoEngine
import bambi.desktop.engine.VideoEngine
import com.shieldstream.tv.domain.*
import com.shieldstream.tv.model.*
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

    private val _goNext = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val goNext: SharedFlow<Unit> = _goNext.asSharedFlow()
    private val _backToSources = MutableSharedFlow<Unit>(replay = 1)
    val backToSources: SharedFlow<Unit> = _backToSources.asSharedFlow()
    private val _sleepFinished = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sleepTimerFinished: SharedFlow<Unit> = _sleepFinished.asSharedFlow()

    private var started = false
    private var closed = false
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
    private var lastScrobble: ScrobbleAction? = null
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
        playFrom(0)
    }

    private fun loadSegments() {
        val m = media ?: return
        val imdb = m.imdbId ?: return
        val s = m.season ?: return
        val e = m.episode ?: return
        scope.launch { segments = skipSegments.episode(imdb, s, e); autoSkipped.clear() }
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
        currentSourceId = event.source.id
        playingFileName = event.source.fileName ?: event.source.title
        subtitles.onNewSource()
        lastDropMs = null
        // Series: la fuente que arranca se recuerda para empezar el siguiente capítulo con una igual (como la tele).
        if (media?.type == com.shieldstream.tv.model.MediaType.TV && !event.source.id.startsWith("LOCAL:")) {
            memoryKey?.let { trackMemory.saveSource(it, com.shieldstream.tv.model.SourceMemory.signature(event.source)) }
        }
        val resumeAt = savedResumePosition()
        resetPerLoad()
        loadNow(event.url, resumeAt)
        if (resumeAt > 0) _notice.value = texts.get(StringsR.string.player_resume_from, formatTime(resumeAt))
        if (event.index > 0) _notice.value = texts.get(StringsR.string.player_switched_source, describe(event.source))
        _ui.value = PlayerUi.Playing
        startSaver()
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
        if (options.spanishOnly && !queue.spanishChecked) engine.setPaused(true)
    }

    private fun savedResumePosition(): Long {
        if (request?.fromStart == true) return 0L
        val key = progressKey ?: return 0L
        return watchProgress.get(key)?.takeIf { it.isResumable }?.positionMs ?: 0L
    }

    // --- Reglas sobre el estado del motor -------------------------------------------------------------

    private fun onEngineState(s: EngineState) {
        if (closed || s.loadId != loadsIssued) return // estado de una carga anterior
        if (s.positionMs > 0) lastPositionMs = s.positionMs
        if (s.error != null) { onError(s); return }
        val playing = s.ready && !s.paused && !s.buffering
        if (playing && !wasPlaying) { retries = 0; queue.everPlayed = true; scrobble(ScrobbleAction.START, s) }
        if (!playing && wasPlaying) { saveProgress(); if (s.paused) scrobble(ScrobbleAction.PAUSE, s) }
        wasPlaying = playing
        if (s.ready) {
            if (!readyHandled && s.durationMs > 0) {
                readyHandled = true
                queue.checkErrorSlate(s.durationMs)?.let { switchSource(it); return }
            }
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

    /** Devuelve false si se ha cambiado de fuente. */
    private fun checkTracks(s: EngineState): Boolean {
        val audioTracks = s.tracks.filter { it.kind == TrackKind.AUDIO }
        when (val a = queue.checkSpanishAudio(audioTracks.map { it.language })) {
            QueueAction.Ignored -> Unit
            QueueAction.AudioAccepted -> if (options.spanishOnly) engine.setPaused(false)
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
    private fun onError(s: EngineState) {
        saveProgress()
        queue.onSourceOpenError(s.error!!)?.let { switchSource(it); return }
        val url = resolvedUrl
        if (retries < 1 && url != null) {
            retries++
            resetPerLoad()
            loadNow(url, lastPositionMs)
        } else {
            System.err.println("[player] mpv: ${s.error}")
            sourceFailed(texts.get(StringsR.string.desktop_player_error), s.error)
        }
    }

    /** mpv también dice «fin» si el enlace se corta: solo es el final si queda muy poco (los metadatos no son exactos). */
    private fun endedTooSoon(s: EngineState) =
        s.durationMs > 0 && s.durationMs - lastPositionMs > maxOf(30_000L, s.durationMs / 50)

    private fun onDropped(s: EngineState) {
        // Cortado otra vez en el mismo sitio: el archivo está incompleto y reintentar no sirve.
        val previous = lastDropMs
        if (previous != null && kotlin.math.abs(lastPositionMs - previous) < 10_000) retries = 1
        lastDropMs = lastPositionMs
        onError(s.copy(error = "stream ended early"))
    }

    private fun onEnded(s: EngineState) {
        markFinished(s)
        scrobble(ScrobbleAction.STOP, s, 1f)
        if (sleep.endsWithEpisode) sleep.finish()
        else if (!nextUpDismissed && options.autoNext) playNextNow()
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

    fun togglePause() = engine.setPaused(!engine.state.value.paused)
    fun seekBy(ms: Long) = seekTo(engine.state.value.positionMs + ms)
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

    private fun saveProgress() {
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
        scrobble(ScrobbleAction.PAUSE, engine.state.value)
        closed = true
        sleep.cancel()
        saverJob?.cancel()
        engine.close()
    }

    /** Al salir de la pantalla: guarda y cierra la visita (el original manda STOP). */
    override fun onCleared() {
        if (!closed) {
            saveProgress()
            if (!wentNext) scrobble(ScrobbleAction.STOP, engine.state.value)
            closed = true
            engine.close()
        }
        super.onCleared()
    }

    private fun formatTime(ms: Long): String {
        val t = ms / 1000
        val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private companion object { val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.75f) }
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
            is SleepTimer.Minutes -> {
                _remaining.value = next.minutes
                job = scope.launch {
                    var left = next.minutes * 60_000L
                    while (isActive && left > 0) {
                        val step = minOf(left, 5_000L)
                        delay(step); left -= step
                        val m = ((left + 59_999L) / 60_000L).toInt()
                        if (m != _remaining.value) _remaining.value = m
                    }
                    if (isActive) finish()
                }
            }
        }
    }

    fun finish() {
        if (_timer.value == SleepTimer.Off) return
        cancel(); _timer.value = SleepTimer.Off; _remaining.value = null
        onFinished()
    }

    fun cancel() { job?.cancel(); job = null }
}
