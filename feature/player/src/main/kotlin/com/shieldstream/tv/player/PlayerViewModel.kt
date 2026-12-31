package com.shieldstream.tv.player

import android.net.Uri
import com.shieldstream.tv.media.VoiceBoostAudioProcessor
import com.shieldstream.tv.model.EqualizerPreset
import com.shieldstream.tv.model.EqualizerCurves
import com.shieldstream.tv.domain.CastilianAudio
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import android.util.Log
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.shieldstream.tv.domain.ResolveStreamUseCase
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.SkipSegments
import com.shieldstream.tv.domain.SkipSegmentsRepository
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.SubtitleRepository
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.domain.ScrobbleAction
import com.shieldstream.tv.domain.TrackMemoryRepository
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.media.AudioOutputSwitch
import com.shieldstream.tv.media.EncodedAudio
import com.shieldstream.tv.media.Media3Factory
import com.shieldstream.tv.media.PlaybackPolicyProvider
import com.shieldstream.tv.media.VideoFormatInspector
import androidx.media3.common.PlaybackException
import com.shieldstream.tv.model.ExternalSubtitle
import com.shieldstream.tv.model.PlaybackVideoInfo
import com.shieldstream.tv.model.SubtitleAppearance
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

sealed interface PlayerUiState {
    data class Resolving(val message: String, val attempt: Int, val total: Int) : PlayerUiState
    data object Playing : PlayerUiState
    data class Error(val message: String) : PlayerUiState
}

sealed interface SkipPromptUiState {
    data object Hidden : SkipPromptUiState
    data class Showing(val label: String, val targetMs: Long) : SkipPromptUiState
}

/** Tarjeta para puntuar en Trakt al terminar una película o el último capítulo disponible de una serie. */
sealed interface RatingPromptState {
    data object Hidden : RatingPromptState
    data class Showing(val title: String, val value: Int, val saving: Boolean = false, val failed: Boolean = false) : RatingPromptState
    data class Saved(val value: Int) : RatingPromptState
}

sealed interface NextUpUiState {
    data object Hidden : NextUpUiState
    data class Showing(val label: String, val secondsLeft: Int) : NextUpUiState
}

/** Opciones del temporizador de apagado del reproductor. */
sealed interface SleepTimer {
    data object Off : SleepTimer
    data class Minutes(val minutes: Int) : SleepTimer
    data object EndOfEpisode : SleepTimer
}

@OptIn(UnstableApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val media3Factory: Media3Factory,
    private val playbackPolicies: PlaybackPolicyProvider,
    private val resolveStreamUseCase: ResolveStreamUseCase,
    private val settings: SettingsRepository,
    profiles: ProfileRepository,
    private val holder: SelectedContentHolder,
    private val watchProgress: WatchProgressRepository,
    private val subtitles: SubtitleRepository,
    private val trakt: TraktRepository,
    private val skipSegmentsRepository: SkipSegmentsRepository,
    private val trackMemory: TrackMemoryRepository,
    private val texts: Texts,
) : ViewModel() {

    private val _player = MutableStateFlow<ExoPlayer?>(null)
    val player: StateFlow<ExoPlayer?> = _player.asStateFlow()

    private val _videoInfo = MutableStateFlow<PlaybackVideoInfo?>(null)
    val videoInfo: StateFlow<PlaybackVideoInfo?> = _videoInfo.asStateFlow()

    private val _uiState = MutableStateFlow<PlayerUiState>(PlayerUiState.Resolving(texts.get(StringsR.string.player_preparing), 1, 1))
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val playbackSnapshot = holder.playback.value
    private val queueSnapshot = playbackSnapshot?.sources.orEmpty()
    private val mediaSnapshot = playbackSnapshot?.media
    val title: StateFlow<String> = MutableStateFlow(playbackSnapshot?.label.orEmpty()).asStateFlow()

    val seekThumbnails: StateFlow<Boolean> = combine(
        settings.deviceOptimization,
        settings.maxBufferSeconds,
        settings.seekThumbnails,
    ) { optimization, buffer, thumbnails ->
        playbackPolicies.resolve(optimization, buffer, thumbnails).seekThumbnails
    }.stateIn(viewModelScope, SharingStarted.Eagerly, playbackPolicies.automatic().seekThumbnails)

    private val progressKey: String? = playbackSnapshot?.progressKey

    private var segments: SkipSegments = SkipSegments.NONE
    private var databaseSegments: SkipSegments = SkipSegments.NONE
    private var chapterSegments: SkipSegments = SkipSegments.NONE
    private var chaptersJob: Job? = null
    private val _chapters = MutableStateFlow<List<com.shieldstream.tv.media.mkv.MediaChapter>>(emptyList())

    /** Capítulos del propio archivo (vacío si no trae). */
    val chapters: StateFlow<List<com.shieldstream.tv.media.mkv.MediaChapter>> = _chapters.asStateFlow()

    /** De dónde se sacan las miniaturas de la barra. */
    private val _storyboardSource = MutableStateFlow<StoryboardSource?>(null)
    internal val storyboardSource: StateFlow<StoryboardSource?> = _storyboardSource.asStateFlow()
    internal val dataSourceFactory get() = media3Factory.dataSourceFactory

    /** Mientras se busca en la barra con miniaturas, el reproductor no descarga más de lo que ya tiene. */
    internal fun holdLoading(held: Boolean) {
        media3Factory.loadHold.held = held
    }

    private fun loadChapters(url: String) {
        chaptersJob?.cancel()
        _chapters.value = emptyList()
        chapterSegments = SkipSegments.NONE
        segments = databaseSegments
        chaptersJob = viewModelScope.launch {
            // Sin competir con el arranque del vídeo por la conexión.
            delay(CHAPTERS_DELAY_MS)
            val found = ChapterReader.read(media3Factory.dataSourceFactory, url)
            _chapters.value = found
            if (mediaSnapshot?.type == com.shieldstream.tv.model.MediaType.TV) {
                chapterSegments = ChapterSegments.from(found)
                segments = ChapterSegments.merge(databaseSegments, chapterSegments)
            }
            Log.i("PlayerVM", "Capítulos: ${found.size} intro=${chapterSegments.intro != null} créditos=${chapterSegments.outro != null}")
        }
    }

    /** Retardo del audio (ms) respecto a la imagen: vale para todo lo que se vea, porque depende de la tele y el amplificador. */
    val audioDelayMs: StateFlow<Int> = settings.extras.map { it.audioDelayMs }
        .stateIn(viewModelScope, SharingStarted.Eagerly, settings.currentExtras.audioDelayMs)

    /** [steps] pasos de 25 ms; null lo pone a cero. */
    fun shiftAudioDelay(steps: Int?) {
        viewModelScope.launch {
            settings.updateExtras {
                it.copy(audioDelayMs = if (steps == null) 0 else it.audioDelayMs + steps * com.shieldstream.tv.model.ExtraPrefs.AUDIO_DELAY_STEP_MS)
            }
            audioOutput.delayMs = settings.currentExtras.audioDelayMs
        }
    }
    private var segmentsJob: Job? = null
    private val autoSkipped = mutableSetOf<String>()
    private var prefetched = false
    private var nextUpShownAt = -1L
    private val _skipPrompt = MutableStateFlow<SkipPromptUiState>(SkipPromptUiState.Hidden)
    val skipPrompt: StateFlow<SkipPromptUiState> = _skipPrompt.asStateFlow()
    private val nextSnapshot = playbackSnapshot?.next
    private val _nextUp = MutableStateFlow<NextUpUiState>(NextUpUiState.Hidden)
    val nextUp: StateFlow<NextUpUiState> = _nextUp.asStateFlow()
    private val _goNext = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val goNext: SharedFlow<Unit> = _goNext.asSharedFlow()

    private val _backToSources = MutableSharedFlow<Unit>(replay = 1)

    /** Se cierra el reproductor para elegir otra fuente (la elegida a mano falló y no se cambia sola). */
    val backToSources: SharedFlow<Unit> = _backToSources.asSharedFlow()

    /**
     * La fuente no se puede reproducir. Si se eligió a mano con el cambio automático desactivado, no se prueba otra:
     * se cierra y la ficha vuelve a abrir la lista con el motivo. Si no, la pantalla de error de siempre.
     */
    private fun sourceFailed(message: String) {
        if (playbackSnapshot?.manualPick == true) {
            Log.i("PlayerVM", "Fuente elegida a mano falló, vuelta a la lista: $message")
            holder.reportPickedSourceFailed(message.lineSequence().lastOrNull { it.isNotBlank() } ?: message)
            _backToSources.tryEmit(Unit)
        } else {
            _uiState.value = PlayerUiState.Error(message)
        }
    }
    private var nextUpDismissed = false
    private var wentNext = false
    private val autoNext: StateFlow<Boolean> = settings.autoNextEpisode.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Formato de imagen: con bandas, ampliado (recorta) o estirado. Se guarda para lo siguiente que se vea. */
    val videoFit: StateFlow<com.shieldstream.tv.model.VideoFit> = settings.videoFit
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.shieldstream.tv.model.VideoFit.FIT)

    fun cycleVideoFit() {
        val next = videoFit.value.next()
        viewModelScope.launch { settings.setVideoFit(next) }
    }
    private val autoSkipIntro: StateFlow<Boolean> = settings.autoSkipIntro.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val externalPlayer: StateFlow<Boolean> =
        settings.externalPlayer.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Enlace ya resuelto para abrirlo en otra app (Ajustes → reproductor externo). */
    private val _openExternally = MutableSharedFlow<ExternalPlayback>(replay = 1)
    val openExternally: SharedFlow<ExternalPlayback> = _openExternally.asSharedFlow()

    private val voiceBoost: StateFlow<Int> = settings.voiceBoost.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    private val equalizerPreset: StateFlow<EqualizerPreset> =
        settings.equalizerPreset.stateIn(viewModelScope, SharingStarted.Eagerly, EqualizerPreset.OFF)
    private val audioEffectsActive: Boolean get() = voiceBoost.value > 0 || equalizerPreset.value != EqualizerPreset.OFF
    private var equalizer: android.media.audiofx.Equalizer? = null

    private fun applyEqualizer(sessionId: Int) {
        runCatching { equalizer?.release() }
        equalizer = null
        val preset = equalizerPreset.value
        if (preset == EqualizerPreset.OFF || sessionId == C.AUDIO_SESSION_ID_UNSET) return
        equalizer = runCatching {
            android.media.audiofx.Equalizer(0, sessionId).apply {
                val (minLevel, maxLevel) = bandLevelRange.let { it[0] to it[1] }
                for (band in 0 until numberOfBands) {
                    val hz = getCenterFreq(band.toShort()) / 1000
                    val mb = (EqualizerCurves.gainDb(preset, hz) * 100).toInt().coerceIn(minLevel.toInt(), maxLevel.toInt())
                    setBandLevel(band.toShort(), mb.toShort())
                }
                enabled = true
                Log.i("PlayerVM", "Ecualizador $preset en la sesión $sessionId ($numberOfBands bandas)")
            }
        }.onFailure { Log.w("PlayerVM", "Ecualizador no disponible: ${it.message}") }.getOrNull()
    }

    private val autoSoftwareAudio: StateFlow<Boolean> =
        settings.autoSoftwareAudio.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Esta fuente ya pasó a FFmpeg por un fallo del decodificador de audio del sistema (se intenta una vez). */
    private var softwareAudioFallback = false

    /** Fallo del audio (decodificador o salida), no de la fuente ni del vídeo. */
    private fun isAudioFailure(error: PlaybackException): Boolean {
        val audioCode = error.errorCode in setOf(
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        )
        val decoderCode = error.errorCode in setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )
        val audioRenderer = (error as? ExoPlaybackException)?.let {
            it.type == ExoPlaybackException.TYPE_RENDERER && it.rendererFormat?.sampleMimeType?.startsWith("audio/") == true
        } == true
        return audioCode || (decoderCode && audioRenderer)
    }

    private val softwareAudioDecoding: StateFlow<Boolean> =
        settings.softwareAudioDecoding.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // --- Castellano de verdad ---------------------------------------------------------------------------
    private val spanishOnly = profiles.active.value.spanishOnlySources
    private val spanishFirst = profiles.active.value.spanishFirst || spanishOnly
    private val subtitlePreference = profiles.active.value.subtitlePreference
    /** Clave estable del título para recordar audio/subtítulos (la misma en todos los episodios). */
    // Misma clave para todos los episodios: el IMDb de la serie o, si falta, su título (la etiqueta incluye el episodio).
    private val trackMemoryKey = mediaSnapshot?.let { it.imdbId ?: "${it.type.name}:${it.title}" } ?: playbackSnapshot?.label
    private val _subtitleAppearance = MutableStateFlow(profiles.active.value.subtitleAppearance)
    val subtitleAppearance: StateFlow<SubtitleAppearance> = _subtitleAppearance.asStateFlow()
    val tracksPanelCard: StateFlow<Boolean> = settings.tracksPanelCard.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val experimentalSubtitleSync = profiles.active.value.experimentalSubtitleSync
    val matchContentFrameRate = profiles.active.value.matchContentFrameRate
    private val frameRateProbe = EarlyFrameRateProbe(media3Factory.dataSourceFactory)
    var earlyFrameRate: Float? = null
        private set

    private var started = false
    private var playbackVisible = true
    private var playerGeneration = 0L
    private var playerCreationJob: Job? = null
    private var earlyPreparationPending: ExoPlayer? = null
    private var trackSelectionToRestore: TrackSelectionParameters? = null
    private var resolvedUrl: String? = null
    private var playingFileName: String? = null
    private var currentSourceId: String? = null
    private var resumePositionMs = 0L

    private var playbackRetries = 0

    /** Por dónde seguir con un enlace del debrid recién renovado (null = no es una renovación). */
    private var renewedLinkPositionMs: Long? = null
    private var lastLinkRenewalMs = -LINK_RENEWAL_GAP_MS
    private var openedExternally = false
    private var rememberedTracksApplied = false
    private var castilianAudioChecked = false
    /** Con velocidad != 1x se fuerza PCM (sin passthrough) para que ExoPlayer pueda aplicarla. */
    private var forcePcmAudio = false
    private var audioOutput = AudioOutputSwitch()
    private var audioSwitchJob: Job? = null

    private var saverJob: Job? = null

    /** Lo que llega de otra tele se queda en pausa, listo, hasta que se pulsa OK. */
    private var holdAtStart = playbackSnapshot?.from != null

    private val sourceFailover = SourceFailoverController(
        queue = queueSnapshot,
        resolveStreamUseCase = resolveStreamUseCase,
        texts = texts,
        spanishOnly = spanishOnly,
        spanishFirst = spanishFirst,
    )

    private val subtitleCoordinator = SubtitleCoordinator(
        scope = viewModelScope,
        subtitles = subtitles,
        subtitlePreference = subtitlePreference,
        texts = texts,
        media = { mediaSnapshot },
        playingFileName = { playingFileName },
        sourceUrl = { resolvedUrl },
        player = { _player.value },
        notify = { _notice.value = it },
        referenceReader = Media3EmbeddedReferenceReader(media3Factory.dataSourceFactory),
        experimentalSyncEnabled = experimentalSubtitleSync,
        preferredSubtitle = {
            trackMemoryKey?.let(trackMemory::subtitle)?.takeUnless { it == TrackMemoryRepository.SUBTITLES_OFF }
        },
        subtitlesOff = {
            trackMemoryKey?.let(trackMemory::subtitle) == TrackMemoryRepository.SUBTITLES_OFF
        },
        rememberedExternal = { seriesMemoryKey()?.let(trackMemory::externalSubtitle) },
        speechReader = PlayerSpeechReader(media3Factory.context, media3Factory.dataSourceFactory),
        videoHash = { url -> OpenSubtitlesHash.read(media3Factory.dataSourceFactory, url) },
        forceAudioSync = {
            val ctx = media3Factory.context
            ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
                java.io.File(ctx.cacheDir, "force_audio_sync").exists()
        },
    )

    /** Clave de la serie para recordar el subtítulo externo de un capítulo a otro (solo series). */
    private fun seriesMemoryKey(): String? = trackMemoryKey?.takeIf { mediaSnapshot?.type == com.shieldstream.tv.model.MediaType.TV }
    val externalSubs: StateFlow<ExternalSubsState> = subtitleCoordinator.externalSubs
    val activeExternal: StateFlow<ActiveExternalSubtitle?> = subtitleCoordinator.activeExternal
    val subtitleTiming: StateFlow<SubtitleTiming> = subtitleCoordinator.subtitleTiming
    val syncStatus: StateFlow<SyncStatus> = subtitleCoordinator.syncStatus

    fun start() {
        if (started) return
        started = true
        trace("player_opened")

        val queue = queueSnapshot
        if (queue.isEmpty()) {
            _uiState.value = PlayerUiState.Error(texts.get(StringsR.string.player_no_source_selected))
            return
        }
        restoreFromPreviousEpisode()
        loadSegments()
        playFrom(0)
    }

    /** Al pasar solo de capítulo se mantienen la velocidad y el temporizador (antes se perdía justo al dormirse). */
    private fun restoreFromPreviousEpisode() {
        val carry = holder.consumeCarryOver() ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - carry.createdAtMs > CARRY_VALID_MS) return
        if (carry.speed in PLAYBACK_SPEEDS) _playbackSpeed.value = carry.speed
        val minutes = carry.sleepMinutes ?: return
        val left = (carry.sleepAtMs ?: return) - now
        sleepTimerControl.resume(minutes, left.coerceAtLeast(1_000L))
    }

    private fun loadSegments() {
        val m = mediaSnapshot ?: return
        val imdb = m.imdbId ?: return
        val season = m.season ?: return
        val episode = m.episode ?: return
        viewModelScope.launch {
            databaseSegments = skipSegmentsRepository.episode(imdb, season, episode)
            segments = ChapterSegments.merge(databaseSegments, chapterSegments)
            autoSkipped.clear()
        }
    }

    private fun playFrom(from: Int) {
        viewModelScope.launch {
            sourceFailover.resolve(from).collect { event ->
                when (event) {
                    is SourceResolutionEvent.Resolving -> {
                        _uiState.value = PlayerUiState.Resolving(event.message, event.attempt, event.total)
                    }
                    is SourceResolutionEvent.Ready -> onSourceReady(event)
                    is SourceResolutionEvent.Fallback -> {
                        _notice.value = event.notice
                        playFrom(event.index)
                    }
                    is SourceResolutionEvent.Error -> sourceFailed(event.message)
                }
            }
        }
    }

    private fun onSourceReady(event: SourceResolutionEvent.Ready) {
        trace("source_resolved", "attempt=${event.index + 1}")
        resolvedUrl = event.url
        errorSlate = false
        subtitleCoordinator.onNewSource()
        val source = event.source
        Log.i("PlayerVM", "Fuente ${event.index + 1}/${queueSnapshot.size}: ${(source.fileName ?: source.title).take(120)}")
        playingFileName = source.fileName ?: source.title
        currentSourceId = source.id
        // Series: la fuente que arranca se recuerda para empezar el siguiente capítulo con una igual.
        if (mediaSnapshot?.type == com.shieldstream.tv.model.MediaType.TV && !source.id.startsWith("LOCAL:")) {
            trackMemoryKey?.let { trackMemory.saveSource(it, com.shieldstream.tv.model.SourceMemory.signature(source)) }
        }
        val renewedAt = renewedLinkPositionMs
        renewedLinkPositionMs = null
        val resumeAt = renewedAt ?: savedResumePosition()
        // Por si se sale a Inicio antes de que arranque el vídeo: al volver empezaba desde el principio.
        resumePositionMs = resumeAt
        if (renewedAt == null) trackSelectionToRestore = null // Es otra fuente: las pistas de la anterior no aplican.
        launchPlayer(event.url, startPositionMs = resumeAt)
        loadChapters(event.url)
        _storyboardSource.value = StoryboardSource(
            uri = Uri.parse(event.url),
            // Un pack es un solo torrent con muchos capítulos: cuenta también cuál se ve.
            id = listOf(source.infoHash.lowercase().ifBlank { source.id }, source.fileIdx, playingFileName, progressKey).joinToString("|"),
        )
        if (resumeAt > 0) _notice.value = texts.get(StringsR.string.player_resume_from, formatTime(resumeAt))
        // Si no es la primera de la cola es que alguna falló: se dice a cuál se ha pasado (calidad, HDR, idioma).
        if (event.index > 0) _notice.value = texts.get(StringsR.string.player_switched_source, describeSource(source))
        _uiState.value = PlayerUiState.Playing
        startProgressSaver()
        startSegmentsWatcher()
    }

    fun clearNotice() {
        _notice.value = null
    }

    private fun describeSource(source: com.shieldstream.tv.model.StreamSource): String = listOfNotNull(
        source.quality.label.takeIf { source.quality != com.shieldstream.tv.model.Quality.UNKNOWN },
        source.hdrType.label.takeIf { source.isHdr },
        texts.get(StringsR.string.player_castellano).takeIf { source.advertisesSpanishAudio },
    ).joinToString(" · ").ifBlank { source.title.take(40) }

    fun rememberAudioLanguage(language: String?) {
        val key = trackMemoryKey ?: return
        if (!language.isNullOrBlank()) trackMemory.saveAudio(key, language)
    }

    fun rememberSubtitleLanguage(language: String?) {
        val key = trackMemoryKey ?: return
        if (!language.isNullOrBlank()) trackMemory.saveSubtitle(key, language)
        trackMemory.saveExternalSubtitle(key, null)
    }

    fun rememberSubtitlesOff() {
        trackMemoryKey?.let {
            trackMemory.saveSubtitlesOff(it)
            trackMemory.saveExternalSubtitle(it, null)
        }
    }

    // --- Velocidad y temporizador de apagado -------------------------------------------------------------
    private val _playbackSpeed = MutableStateFlow(1f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    /** Pasa a la siguiente velocidad (1x → 1,25x → 1,5x → 2x → 0,75x → 1x). */
    fun cyclePlaybackSpeed() {
        val next = PLAYBACK_SPEEDS[(PLAYBACK_SPEEDS.indexOf(_playbackSpeed.value) + 1) % PLAYBACK_SPEEDS.size]
        _playbackSpeed.value = next
        // Sin reproductor todavía: se crea ya con esta velocidad (y en PCM si no es 1x).
        val player = _player.value ?: return
        player.setPlaybackSpeed(next)
        maybeSwitchAudioModeForSpeed(player)
    }

    /**
     * Con audio directo (Dolby/DTS al amplificador) el reloj lo marca el audio y la velocidad no se aplica: hay que
     * decodificar a PCM. Solo se recrea el reproductor si el audio actual es de ese tipo; con AAC/Opus/PCM basta con
     * setPlaybackSpeed. Al volver a 1x se recupera el audio directo (surround).
     */
    private fun maybeSwitchAudioModeForSpeed(player: ExoPlayer) {
        val wantsPcm = _playbackSpeed.value != 1f || audioEffectsActive
        if (wantsPcm == forcePcmAudio) return
        val audioMime = player.audioFormat?.sampleMimeType ?: player.currentTracks.groups
            .firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.let { group -> (0 until group.length).firstOrNull(group::isTrackSelected)?.let { group.getTrackFormat(it).sampleMimeType } }
        if (!EncodedAudio.isPassthroughCapable(audioMime)) return
        if (wantsPcm) _notice.value = texts.get(StringsR.string.player_speed_stereo_notice)
        switchAudioOutput(player, wantsPcm)
    }

    /**
     * Cambia entre audio directo y PCM sin recrear el reproductor: se cambia la salida y se desactiva y reactiva
     * solo la pista de audio, para que el decodificador de audio se vuelva a montar. El vídeo sigue; como mucho hay
     * un instante sin sonido.
     */
    private fun switchAudioOutput(player: ExoPlayer, pcm: Boolean) {
        forcePcmAudio = pcm
        audioOutput.pcmOnly = pcm
        audioSwitchJob?.cancel()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .build()
        audioSwitchJob = viewModelScope.launch {
            // Tiene que dar tiempo a que el hilo de reproducción aplique la desactivación antes de reactivar.
            delay(AUDIO_SWITCH_GAP_MS)
            if (_player.value !== player) return@launch
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .build()
        }
    }

    private val _sleepTimerFinished = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sleepTimerFinished: SharedFlow<Unit> = _sleepTimerFinished.asSharedFlow()

    /** Temporizador de apagado: al vencer pausa y avisa a la pantalla para volver a Inicio. */
    private val sleepTimerControl = SleepTimerController(viewModelScope) {
        _player.value?.pause()
        _notice.value = texts.get(StringsR.string.player_sleep_timer_paused)
        _sleepTimerFinished.tryEmit(Unit)
    }
    val sleepTimer: StateFlow<SleepTimer> = sleepTimerControl.timer

    /** Minutos que quedan, redondeados hacia arriba (null si no hay cuenta atrás). */
    val sleepTimerRemainingMinutes: StateFlow<Int?> = sleepTimerControl.remainingMinutes

    /** Pasa a la siguiente opción (desactivado → 15 → 30 → 45 → 60 → 90 → fin del episodio → desactivado). */
    fun cycleSleepTimer() = sleepTimerControl.cycle()

    // -----------------------------------------------------------------------
    // -----------------------------------------------------------------------

    fun searchExternalSubtitles(language: String) = subtitleCoordinator.search(language)

    fun downloadExternalSubtitle(item: ExternalSubtitle) {
        seriesMemoryKey()?.let { trackMemory.saveExternalSubtitle(it, com.shieldstream.tv.model.ExternalSubtitleMemory.signature(item)) }
        subtitleCoordinator.download(item)
    }

    fun resetExternalSubtitles() = subtitleCoordinator.reset()

    fun onManualSubtitleSelection() = subtitleCoordinator.onManualSubtitleSelection()

    fun disableExternalSubtitle() = subtitleCoordinator.disable()

    fun adjustSubtitleOffset(deltaMs: Long) = subtitleCoordinator.adjustOffset(deltaMs)

    fun setSubtitleAppearance(appearance: SubtitleAppearance) {
        val normalized = appearance.normalized()
        _subtitleAppearance.value = normalized
        viewModelScope.launch { settings.setSubtitleAppearance(normalized) }
    }

    fun autoSyncNow() = subtitleCoordinator.autoSyncNow()

    private fun buildMediaItem(url: String): MediaItem = MediaItem.Builder()
        .setUri(url)
        // Lo que enseñan la MediaSession y las apps que la leen (#22).
        .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(title.value.ifBlank { null }).build())
        .build()

    // -----------------------------------------------------------------------
    // Progreso y ciclo de vida
    // -----------------------------------------------------------------------

    private fun savedResumePosition(): Long {
        if (playbackSnapshot?.fromStart == true) return 0L
        val key = progressKey ?: return 0L
        val saved = watchProgress.get(key)?.takeIf { it.isResumable }?.positionMs ?: return 0L
        // Unos segundos antes, para pillar el hilo (Ajustes → Retroceder al reanudar).
        return (saved - settings.currentExtras.resumeRewindSeconds * 1_000L).coerceAtLeast(0L)
    }

    private fun startSegmentsWatcher() {
        if (segmentsJob?.isActive == true) return
        segmentsJob = viewModelScope.launch {
            while (isActive) {
                delay(500)
                val p = _player.value ?: continue
                val duration = p.duration
                val position = p.currentPosition
                if (duration <= 0) continue
                updateSkipPrompt(position)
                updateNextUp(position, duration)
                updateRatingPrompt(position, duration)
            }
        }
    }

    private fun updateSkipPrompt(position: Long) {
        val recap = segments.recap
        val intro = segments.intro
        if (autoSkipIntro.value) {
            // Cada tramo se salta solo una vez: si alguien vuelve atrás a propósito, se le deja verlo.
            val auto = listOfNotNull(recap?.let { "recap" to it }, intro?.let { "intro" to it })
                .firstOrNull { (name, seg) -> position in seg && seg.endMs - position > 2_000 && name !in autoSkipped }
            if (auto != null) {
                val (name, seg) = auto
                autoSkipped += name
                _player.value?.seekTo(seg.endMs)
                _notice.value = texts.get(if (name == "recap") StringsR.string.player_recap_skipped else StringsR.string.player_intro_skipped)
                if (_skipPrompt.value != SkipPromptUiState.Hidden) _skipPrompt.value = SkipPromptUiState.Hidden
                return
            }
        }
        val prompt = when {
            recap != null && position in recap && recap.endMs - position > 2_000 ->
                SkipPromptUiState.Showing(texts.get(StringsR.string.player_skip_recap), recap.endMs)
            intro != null && position in intro && intro.endMs - position > 2_000 ->
                SkipPromptUiState.Showing(texts.get(StringsR.string.player_skip_intro), intro.endMs)
            else -> SkipPromptUiState.Hidden
        }
        if (prompt != _skipPrompt.value) _skipPrompt.value = prompt
    }

    private fun updateNextUp(position: Long, duration: Long) {
        val next = nextSnapshot
        if (next == null || !autoNext.value || duration <= MIN_EPISODE_MS || wentNext) {
            _nextUp.value = NextUpUiState.Hidden
            return
        }
        val s = segments
        // Créditos marcados en la primera mitad son datos malos (una intro etiquetada como créditos): si se usaran,
        // la cuenta atrás saltaría nada más empezar y pasaría al siguiente episodio (#20).
        val outro = s.outro?.takeIf { it.startMs < duration && it.startMs >= duration / 2 }
        val post = s.postCredits?.takeIf { it.startMs < duration && it.startMs >= duration / 2 }
        val outroEnd = outro?.endMs?.coerceAtMost(duration)
        val (cardFrom, autoAt) = when {
            post != null -> maxOf(post.endMs.coerceAtMost(duration), outro?.startMs ?: 0L) to duration
            outro != null && duration - outroEnd!! <= AFTER_CREDITS_SLACK_MS ->
                outro.startMs to minOf(outro.startMs + NEXT_UP_COUNTDOWN_MS, duration)
            outro != null -> outro.startMs to duration
            else -> duration - maxOf(duration / 100, NEXT_UP_FALLBACK_MIN_MS) to duration
        }
        if (position < cardFrom) {
            nextUpDismissed = false
            nextUpShownAt = -1L
            _nextUp.value = NextUpUiState.Hidden
            return
        }
        if (nextUpDismissed) {
            _nextUp.value = NextUpUiState.Hidden
            return
        }
        if (nextUpShownAt < 0) nextUpShownAt = position
        val goAt = if (autoAt < duration) minOf(maxOf(autoAt, nextUpShownAt + NEXT_UP_COUNTDOWN_MS), duration) else duration
        if (goAt < duration && position >= goAt) {
            playNextNow()
            return
        }
        val secondsLeft = ((goAt - position + 999) / 1000).toInt().coerceAtLeast(0)
        _nextUp.value = NextUpUiState.Showing(next.label, secondsLeft)
        if (!prefetched) {
            prefetched = true
            holder.prefetchNext(next)
        }
    }

    fun skipSegment() {
        val prompt = _skipPrompt.value as? SkipPromptUiState.Showing ?: return
        _player.value?.seekTo(prompt.targetMs)
        _skipPrompt.value = SkipPromptUiState.Hidden
    }

    private fun checkSpanishAudio(player: ExoPlayer, tracks: Tracks) {
        when (val action = sourceFailover.checkSpanishAudio(player.playbackState, tracks)) {
            SourceFailoverAction.Ignored -> Unit
            SourceFailoverAction.AudioAccepted -> if (spanishOnly && !holdAtStart) player.play()
            is SourceFailoverAction.Notice -> _notice.value = action.message
            is SourceFailoverAction.FatalError -> {
                player.stop()
                resolvedUrl = null
                sourceFailed(action.message)
            }
            is SourceFailoverAction.SwitchSource -> switchSource(player, action, savePosition = true)
        }
    }

    private fun checkErrorSlate(player: ExoPlayer): Boolean {
        when (val action = sourceFailover.checkErrorSlate(player.duration) ?: return false) {
            is SourceFailoverAction.SwitchSource -> switchSource(player, action)
            is SourceFailoverAction.FatalError -> {
                errorSlate = true
                player.pause()
                sourceFailed(action.message)
            }
            else -> return false
        }
        return true
    }

    /**
     * Lo que suena es el clip de error de un addon, no el título: no cuenta para el progreso ni para Trakt. Al reanudar,
     * el clip acababa al momento (dura menos que el punto guardado) y la película quedaba como vista.
     */
    private var errorSlate = false

    private fun switchSource(
        player: ExoPlayer,
        action: SourceFailoverAction.SwitchSource,
        savePosition: Boolean = false,
    ) {
        action.notice?.let { _notice.value = it }
        if (savePosition) player.pause()
        viewModelScope.launch {
            if (savePosition) {
                saveProgress()
                resumePositionMs = player.currentPosition
            }
            player.release()
            if (_player.value === player) _player.value = null
            resolvedUrl = null
            softwareAudioFallback = false
            playFrom(action.index)
        }
    }

    private fun renewLink(player: ExoPlayer) {
        Log.i("PlayerVM", "Enlace caducado: se pide otro de la misma fuente")
        lastLinkRenewalMs = android.os.SystemClock.elapsedRealtime()
        renewedLinkPositionMs = player.currentPosition
        trackSelectionToRestore = player.trackSelectionParameters
        _notice.value = texts.get(StringsR.string.player_reconnecting)
        viewModelScope.launch {
            player.release()
            if (_player.value === player) _player.value = null
            resolvedUrl = null
            playFrom(sourceFailover.queueIndex)
        }
    }

    fun playNextNow() {
        if (sleepTimerControl.endsWithEpisode) {
            sleepTimerControl.finish()
            return
        }
        val next = nextSnapshot ?: return
        if (wentNext) return
        wentNext = true
        val now = android.os.SystemClock.elapsedRealtime()
        holder.carryToNext(
            SelectedContentHolder.CarryOver(
                speed = _playbackSpeed.value,
                sleepMinutes = (sleepTimerControl.timer.value as? SleepTimer.Minutes)?.minutes,
                sleepAtMs = sleepTimerControl.remainingMs?.let { now + it },
                createdAtMs = now,
            ),
        )
        markCurrentFinished()
        scrobble(ScrobbleAction.STOP, fraction = 1f)
        holder.requestNext(next)
        _nextUp.value = NextUpUiState.Hidden
        _goNext.tryEmit(Unit)
    }

    /** Terminado y sin nada detrás: se vuelve a la ficha en vez de quedarse en la última imagen, dejando puntuar antes. */
    private fun leaveAtTheEnd(player: ExoPlayer) {
        viewModelScope.launch {
            withTimeoutOrNull(RATING_WAIT_MS) { _ratingPrompt.first { it is RatingPromptState.Hidden } }
            // Si mientras tanto se ha vuelto atrás para ver algo otra vez, se queda.
            if (_player.value === player && player.playbackState == Player.STATE_ENDED) _goNext.tryEmit(Unit)
        }
    }

    // --- Puntuar en Trakt al terminar -----------------------------------------------------------------------
    private val _ratingPrompt = MutableStateFlow<RatingPromptState>(RatingPromptState.Hidden)
    val ratingPrompt: StateFlow<RatingPromptState> = _ratingPrompt.asStateFlow()
    private var ratingPromptChecked = false
    private var ratingTarget: com.shieldstream.tv.domain.TraktRatingTarget? = null

    /** Qué se puntúa: la película, o la serie si es el último capítulo disponible (sin «siguiente»). */
    private fun ratingTargetOrNull(): com.shieldstream.tv.domain.TraktRatingTarget? {
        val parts = progressKey?.split(':') ?: return null
        val id = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return when {
            parts[0] == "movie" -> com.shieldstream.tv.domain.TraktRatingTarget.Movie(id)
            parts[0] == "tv" && nextSnapshot == null -> com.shieldstream.tv.domain.TraktRatingTarget.Show(id)
            else -> null
        }
    }

    private fun updateRatingPrompt(position: Long, duration: Long) {
        if (ratingPromptChecked || duration <= MIN_EPISODE_MS || !settings.currentExtras.askRating) return
        // Desde los créditos (si están marcados en la segunda mitad) o los últimos minutos.
        val outro = segments.outro?.startMs?.takeIf { it in (duration / 2) until duration }
        val from = outro ?: (duration - maxOf(duration * 4 / 100, RATING_FALLBACK_MS))
        if (position < from) return
        ratingPromptChecked = true
        val target = ratingTargetOrNull() ?: return
        val memoryKey = progressKey?.substringBeforeLast(':')?.takeIf { target is com.shieldstream.tv.domain.TraktRatingTarget.Show }
            ?: progressKey ?: return
        if (!trakt.isConnected || trackMemory.ratingAsked(memoryKey)) return
        viewModelScope.launch {
            // Si ya tiene nota en Trakt no se pregunta.
            val current = runCatching { trakt.getRating(target) }.getOrNull()
            if (current != null) return@launch
            trackMemory.saveRatingAsked(memoryKey)
            ratingTarget = target
            _ratingPrompt.value = RatingPromptState.Showing(title = mediaSnapshot?.title ?: title.value, value = DEFAULT_RATING)
        }
    }

    fun changeRating(delta: Int) {
        val s = _ratingPrompt.value as? RatingPromptState.Showing ?: return
        if (s.saving) return
        _ratingPrompt.value = s.copy(value = (s.value + delta).coerceIn(1, 10), failed = false)
    }

    fun saveRating() {
        val s = _ratingPrompt.value as? RatingPromptState.Showing ?: return
        val target = ratingTarget ?: return
        if (s.saving) return
        _ratingPrompt.value = s.copy(saving = true, failed = false)
        viewModelScope.launch {
            val ok = runCatching { trakt.setRating(target, s.value) }.isSuccess
            if (!ok) {
                _ratingPrompt.value = s.copy(saving = false, failed = true)
                return@launch
            }
            _ratingPrompt.value = RatingPromptState.Saved(s.value)
            delay(RATING_THANKS_MS)
            if (_ratingPrompt.value is RatingPromptState.Saved) _ratingPrompt.value = RatingPromptState.Hidden
        }
    }

    fun dismissRating() {
        _ratingPrompt.value = RatingPromptState.Hidden
    }

    fun dismissNextUp() {
        nextUpDismissed = true
        _nextUp.value = NextUpUiState.Hidden
    }

    private fun startProgressSaver() {
        saverJob?.cancel()
        saverJob = viewModelScope.launch {
            while (isActive) {
                delay(10_000)
                saveProgress()
            }
        }
    }

    private var lastScrobble: ScrobbleAction? = null

    private fun scrobble(action: ScrobbleAction, fraction: Float? = null) {
        if (errorSlate) return
        val key = progressKey ?: return
        if (action == lastScrobble) return
        val value = fraction ?: _player.value?.let { p ->
            if (p.duration > 0) p.currentPosition.toFloat() / p.duration else null
        } ?: watchProgress.get(key)?.fraction ?: return
        lastScrobble = action
        trakt.scrobble(key, value, action)
    }

    /**
     * Vuelta de otra app (VLC, MX Player…) con la posición en la que se quedó: se guarda como si se hubiera visto en
     * Bambi, así «Seguir viendo» y Trakt siguen funcionando. Sin duración conocida no hay porcentaje que guardar.
     */
    /** Ya se ha abierto: que no se vuelva a abrir si la pantalla se recrea. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun externalPlaybackLaunched() {
        openedExternally = true
        _openExternally.resetReplayCache()
    }

    fun onExternalPlaybackResult(positionMs: Long?, durationMs: Long?, completed: Boolean) {
        val key = progressKey ?: return
        val duration = durationMs?.takeIf { it > 0 } ?: watchProgress.get(key)?.durationMs?.takeIf { it > 1 } ?: return
        when {
            completed || (positionMs != null && positionMs >= duration * 95 / 100) ->
                watchProgress.save(key, duration, duration, currentSourceId)
            positionMs != null && positionMs > 0 -> watchProgress.save(key, positionMs, duration, currentSourceId)
        }
        Log.i("PlayerVM", "Reproductor externo: posición=$positionMs duración=$duration terminado=$completed")
    }

    private fun saveProgress() {
        if (errorSlate) return
        val key = progressKey ?: return
        val p = _player.value ?: return
        val duration = p.duration
        val position = p.currentPosition
        if (duration > 0 && position > 0) watchProgress.save(key, position, duration, currentSourceId)
    }

    /**
     * Playback reached the end (or moved on to the next episode), so the item is watched even when the
     * container reported no usable duration. Falling back to the previous duration (or 1 ms) keeps the saved
     * `fraction` at 1f, which is what [com.shieldstream.tv.model.WatchProgress.isWatched] reads.
     */
    private fun markCurrentFinished() {
        val key = progressKey ?: return
        val known = _player.value?.duration?.takeIf { it > 0 }
            ?: watchProgress.get(key)?.durationMs?.takeIf { it > 1 }
        val duration = known ?: 1L
        watchProgress.save(key, duration, duration, currentSourceId)
    }

    /** Por dónde va y con qué, para seguir en otra tele; null si todavía no ha arrancado. */
    internal fun snapshotForHandoff(): PlaybackSnapshot? {
        val player = _player.value ?: return null
        val key = progressKey ?: return null
        if (player.duration <= 0) return null
        val current = sourceFailover.queueIndex
        return PlaybackSnapshot(
            progressKey = key,
            label = playbackSnapshot?.label.orEmpty(),
            media = mediaSnapshot,
            // Lo descargado aquí no está en la otra: sin fuentes, busca ella.
            sources = (queueSnapshot.drop(current) + queueSnapshot.take(current)).filterNot { it.id.startsWith("LOCAL:") }.take(HANDOFF_SOURCES),
            next = nextSnapshot,
            positionMs = player.currentPosition,
            durationMs = player.duration,
            trackKey = trackMemoryKey,
            audio = trackMemoryKey?.let(trackMemory::audio),
            subtitle = trackMemoryKey?.let(trackMemory::subtitle),
        )
    }

    fun onStop() {
        playbackVisible = false
        subtitleCoordinator.onPlaybackStopped()
        sleepTimerControl.reset()
        playerGeneration++
        playerCreationJob?.cancel()
        playerCreationJob = null
        earlyPreparationPending = null
        saveProgress()
        // Con Inicio en los créditos ya está vista: una pausa tan al final Trakt la rechaza y no se enteraba.
        val finished = _player.value?.let {
            it.duration > 0 && it.currentPosition.toFloat() / it.duration >= com.shieldstream.tv.model.WatchProgress.WATCHED_FRACTION
        } == true
        scrobble(if (finished) ScrobbleAction.STOP else ScrobbleAction.PAUSE)
        _player.value?.let { p ->
            resumePositionMs = p.currentPosition
            trackSelectionToRestore = p.trackSelectionParameters
            p.release()
        }
        _player.value = null
        _videoInfo.value = null
    }

    fun onStart() {
        playbackVisible = true
        if (_player.value != null || playerCreationJob?.isActive == true) return
        // De vuelta de VLC o MX Player: se cierra y se guarda por dónde iba, no se abre otra vez.
        if (openedExternally) return
        val url = resolvedUrl ?: return
        launchPlayer(url, resumePositionMs)
    }

    fun onEarlyDisplayModeReady(player: ExoPlayer) {
        if (_player.value !== player) return
        if (earlyPreparationPending === player) {
            earlyPreparationPending = null
            player.prepare()
            trace("player_prepared")
        }
        player.playWhenReady = !holdAtStart && (!spanishOnly || sourceFailover.spanishChecked)
    }

    private fun launchPlayer(url: String, startPositionMs: Long) {
        if (!playbackVisible) return
        playerCreationJob?.cancel()
        val generation = ++playerGeneration
        playerCreationJob = viewModelScope.launch { createAndPlay(url, startPositionMs, generation) }
    }

    private suspend fun createAndPlay(url: String, startPositionMs: Long, generation: Long) {
        if (externalPlayer.value) {
            trace("external_player")
            _openExternally.tryEmit(ExternalPlayback(url, playbackSnapshot?.label.orEmpty(), startPositionMs))
            return
        }
        val policy = playbackPolicies.resolve(
            settings.deviceOptimization.first(),
            settings.maxBufferSeconds.first(),
            settings.seekThumbnails.first(),
        )
        if (!playbackVisible || generation != playerGeneration) return
        earlyPreparationPending = null
        earlyFrameRate = if (matchContentFrameRate) frameRateProbe.probe(url) else null
        if (matchContentFrameRate) trace("frame_rate_probe_finished", "rate=$earlyFrameRate")
        if (!playbackVisible || generation != playerGeneration) return
        // Realce de voces y ecualizador solo funcionan con el audio en PCM: con ellos no hay Dolby/DTS directo.
        forcePcmAudio = _playbackSpeed.value != 1f || audioEffectsActive
        audioSwitchJob?.cancel()
        audioOutput = AudioOutputSwitch(
            forcePcmAudio,
            preferSoftwareDecoder = softwareAudioDecoding.value || softwareAudioFallback,
            voiceGain = VoiceBoostAudioProcessor.gainFor(voiceBoost.value),
        ).apply { delayMs = settings.currentExtras.audioDelayMs }
        val player = media3Factory.createPlayer(policy, audioOutput)
        // El reproductor ya nace con su sesión de audio: onAudioSessionIdChanged solo avisa si cambia después.
        applyEqualizer(player.audioSessionId)
        if (audioEffectsActive) Log.i("PlayerVM", "Efectos de audio: voces=${voiceBoost.value} eq=${equalizerPreset.value} (PCM)")
        trace("player_created")
        if (matchContentFrameRate) {
            // PlayerScreen coordinates non-seamless Activity and surface display-mode changes.
            player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
        }
        if (!playbackVisible || generation != playerGeneration) {
            player.release()
            return
        }
        _videoInfo.value = null
        var activeDecoderName: String? = null
        val diagnostics = PlaybackDiagnostics()
        fun updateVideoInfo(format: Format? = player.videoFormat) {
            if (format != null) _videoInfo.value = VideoFormatInspector.inspect(format, activeDecoderName)
        }
        player.addAnalyticsListener(
            object : AnalyticsListener {
                override fun onVideoDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    activeDecoderName = decoderName
                    updateVideoInfo()
                }

                override fun onVideoInputFormatChanged(
                    eventTime: AnalyticsListener.EventTime,
                    format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?,
                ) {
                    _videoInfo.value = VideoFormatInspector.inspect(format, activeDecoderName)
                }

                override fun onAudioSessionIdChanged(eventTime: AnalyticsListener.EventTime, audioSessionId: Int) {
                    applyEqualizer(audioSessionId)
                }

                override fun onDroppedVideoFrames(
                    eventTime: AnalyticsListener.EventTime,
                    droppedFrames: Int,
                    elapsedMs: Long,
                ) {
                    diagnostics.onDroppedFrames(player.currentPosition, droppedFrames, elapsedMs)
                }
            },
        )
        if (spanishFirst) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguages("es", "spa")
                .build()
        }
        // Home/ON_STOP recrea el mismo recurso: conserva selección automática y manual de pistas.
        trackSelectionToRestore?.let { player.trackSelectionParameters = it }
        player.addListener(
            object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    trace("first_frame")
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_BUFFERING) {
                        diagnostics.onBuffering(player.currentPosition)
                    }
                    if (playbackState == Player.STATE_READY) {
                        diagnostics.onReady(player.currentPosition)
                        updateVideoInfo()
                        subtitleCoordinator.onPlayerReady(player, player.currentTracks)
                        applyRememberedAudio(player, player.currentTracks)
                        applyCastilianAudio(player, player.currentTracks)
                        checkSpanishAudio(player, player.currentTracks)
                        if (checkErrorSlate(player)) return
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        if (errorSlate) return
                        markCurrentFinished()
                        scrobble(ScrobbleAction.STOP, fraction = 1f)
                        if (sleepTimerControl.endsWithEpisode) {
                            sleepTimerControl.finish()
                        } else if (!nextUpDismissed && autoNext.value && nextSnapshot != null) {
                            playNextNow()
                        } else {
                            leaveAtTheEnd(player)
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.w("PlayerVM", "Error de reproducción (${error.errorCodeName})", error)
                    saveProgress()
                    // El decodificador de audio del sistema ha fallado (Dolby sin licencia, DTS...): se reintenta en el
                    // mismo punto decodificando con FFmpeg, una vez por fuente.
                    val url = player.currentMediaItem?.localConfiguration?.uri?.toString()
                    if (autoSoftwareAudio.value && !softwareAudioFallback && !softwareAudioDecoding.value &&
                        url != null && isAudioFailure(error)
                    ) {
                        softwareAudioFallback = true
                        Log.i("PlayerVM", "Audio: el decodificador del sistema falló, se pasa a FFmpeg")
                        _notice.value = texts.get(StringsR.string.player_audio_software_fallback)
                        resumePositionMs = player.currentPosition
                        player.release()
                        if (_player.value === player) _player.value = null
                        launchPlayer(url, resumePositionMs)
                        return
                    }
                    val sourceError = error.errorCode in
                        PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
                    if (sourceError) {
                        val action = sourceFailover.onSourceOpenError(error.errorCodeName)
                        if (action != null) {
                            switchSource(player, action)
                            return
                        }
                    }
                    // Los enlaces del debrid caducan: tras horas en pausa o en segundo plano se pide otro y se sigue.
                    if (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && sourceFailover.everPlayed &&
                        android.os.SystemClock.elapsedRealtime() - lastLinkRenewalMs > LINK_RENEWAL_GAP_MS
                    ) {
                        renewLink(player)
                        return
                    }
                    // Un corte de red a mitad de vídeo: se insiste unos segundos antes de rendirse.
                    val networkCut = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                    if (playbackRetries < if (networkCut) MAX_NETWORK_RETRIES else 1) {
                        val wait = NETWORK_RETRY_MS * playbackRetries
                        playbackRetries++
                        if (wait == 0L) {
                            player.prepare()
                            player.playWhenReady = !holdAtStart && (!spanishOnly || sourceFailover.spanishChecked)
                        } else {
                            _notice.value = texts.get(StringsR.string.player_reconnecting)
                            viewModelScope.launch {
                                delay(wait)
                                if (_player.value === player && player.playerError != null) player.prepare()
                            }
                        }
                    } else {
                        sourceFailed(texts.get(StringsR.string.player_playback_stopped, error.errorCodeName))
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) {
                        holdAtStart = false
                        playbackRetries = 0
                        sourceFailover.everPlayed = true
                    }
                    if (!isPlaying) saveProgress()
                    if (isPlaying) scrobble(ScrobbleAction.START)
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (!playWhenReady) scrobble(ScrobbleAction.PAUSE)
                }

                override fun onTracksChanged(tracks: Tracks) {
                    subtitleCoordinator.onTracksChanged(player, tracks)
                    applyRememberedAudio(player, tracks)
                    applyCastilianAudio(player, tracks)
                    checkSpanishAudio(player, tracks)
                    // Se eligió la velocidad antes de saber qué audio traía la fuente.
                    // (Fuera del callback: recrear libera este mismo reproductor.)
                    if (_playbackSpeed.value != 1f) {
                        viewModelScope.launch { if (_player.value === player) maybeSwitchAudioModeForSpeed(player) }
                    }
                }

            },
        )
        rememberedTracksApplied = false
        castilianAudioChecked = false
        player.setMediaItem(buildMediaItem(url), startPositionMs)
        sourceFailover.onPlayerCreated()
        if (_playbackSpeed.value != 1f) player.setPlaybackSpeed(_playbackSpeed.value) // al cambiar de fuente se mantiene
        _player.value = player
        if (earlyFrameRate != null) {
            earlyPreparationPending = player
            player.playWhenReady = false
        } else {
            player.playWhenReady = !holdAtStart && !spanishOnly
            player.prepare()
            trace("player_prepared")
        }
    }

    /**
     * Con «Castellano primero» o «Solo castellano», si el archivo trae latino y castellano se fuerza el castellano
     * (#28). Solo una vez por fuente y nunca por encima de una pista elegida antes para este título.
     */
    private fun applyCastilianAudio(player: ExoPlayer, tracks: Tracks) {
        if (castilianAudioChecked || !spanishFirst) return
        if (rememberedTracksApplied || trackMemoryKey?.let { trackMemory.audio(it) } != null) {
            castilianAudioChecked = true
            return
        }
        val candidates = tracks.groups
            .filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { group -> (0 until group.length).filter { group.isTrackSupported(it) }.map { group to it } }
        if (candidates.isEmpty()) return
        castilianAudioChecked = true
        val index = CastilianAudio.pick(
            candidates.map { (group, i) -> group.getTrackFormat(i).let { CastilianAudio.Track(it.language, it.label) } },
        ) ?: return
        val (group, trackIndex) = candidates[index]
        if (group.isTrackSelected(trackIndex)) return
        Log.i("PlayerVM", "Audio: castellano en vez de ${player.audioFormat?.language} (${group.getTrackFormat(trackIndex).label})")
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            .build()
    }

    /** Aplica una sola vez la pista de audio recordada para esta serie/película. */
    private fun applyRememberedAudio(player: ExoPlayer, tracks: Tracks) {
        if (rememberedTracksApplied) return
        val key = trackMemoryKey ?: return
        val language = trackMemory.audio(key) ?: return
        val match = tracks.groups
            .filter { it.type == C.TRACK_TYPE_AUDIO }
            .firstNotNullOfOrNull { group ->
                (0 until group.length)
                    .firstOrNull { index ->
                        group.isTrackSupported(index) &&
                            group.getTrackFormat(index).language?.let { it == language || it.startsWith("$language-") } == true
                    }
                    ?.let { group to it }
            } ?: return
        rememberedTracksApplied = true
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(match.first.mediaTrackGroup, match.second))
            .build()
    }

    private fun trace(stage: String, details: String = "") {
        val startedAtNs = playbackSnapshot?.requestedAtNs ?: return
        if (startedAtNs == 0L) return
        val totalMs = (System.nanoTime() - startedAtNs) / 1_000_000
        Log.i(STARTUP_TRACE_TAG, "stage=$stage totalMs=$totalMs" + if (details.isEmpty()) "" else " $details")
    }

    override fun onCleared() {
        playbackVisible = false
        sleepTimerControl.cancel()
        playerGeneration++
        playerCreationJob?.cancel()
        earlyPreparationPending = null
        saveProgress()
        scrobble(ScrobbleAction.STOP)
        runCatching { equalizer?.release() }
        equalizer = null
        _player.value?.release()
        _player.value = null
        _videoInfo.value = null
        super.onCleared()
    }

    private companion object {
        /** Últimos minutos (si no hay créditos marcados) en los que sale la tarjeta de puntuar. */
        const val RATING_FALLBACK_MS = 4 * 60_000L
        const val DEFAULT_RATING = 8
        const val RATING_THANKS_MS = 2_500L
        const val RATING_WAIT_MS = 60_000L
        const val MAX_NETWORK_RETRIES = 4
        const val NETWORK_RETRY_MS = 3_000L
        const val LINK_RENEWAL_GAP_MS = 5 * 60_000L
        val PLAYBACK_SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)
        const val CHAPTERS_DELAY_MS = 2_500L
        const val CARRY_VALID_MS = 3 * 60_000L
        const val AUDIO_SWITCH_GAP_MS = 120L
        const val STARTUP_TRACE_TAG = "StartupTrace"
        const val NEXT_UP_COUNTDOWN_MS = 10_000L
        const val NEXT_UP_FALLBACK_MIN_MS = 20_000L
        const val AFTER_CREDITS_SLACK_MS = 30_000L
        const val MIN_EPISODE_MS = 5 * 60_000L
        const val HANDOFF_SOURCES = 6
    }

    private fun formatTime(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}

/** Fuente para abrir en otra app: enlace directo, título y posición en la que seguir (VLC y MX la aceptan). */
data class ExternalPlayback(val url: String, val title: String, val positionMs: Long)
