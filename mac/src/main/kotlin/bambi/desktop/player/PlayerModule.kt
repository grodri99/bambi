package bambi.desktop.player

import androidx.lifecycle.ViewModel
import bambi.desktop.engine.MpvEngine
import bambi.desktop.engine.VideoEngine
import com.shieldstream.tv.domain.*
import com.shieldstream.tv.strings.Texts
import dagger.Module
import dagger.Provides
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** Crea el motor de vídeo; las pruebas del grafo no lo tocan (no carga libmpv hasta abrir un vídeo). */
fun interface EngineFactory { fun create(): VideoEngine }

class PlayerSessionFactory @Inject constructor(
    private val holder: SelectedContentHolder,
    private val watchProgress: WatchProgressRepository,
    private val trakt: TraktRepository,
    private val skipSegments: SkipSegmentsRepository,
    private val trackMemory: TrackMemoryRepository,
    private val texts: Texts,
    private val resolveStream: ResolveStreamUseCase,
    private val settings: SettingsRepository,
    private val profiles: ProfileRepository,
    private val subtitles: SubtitleRepository,
) {
    var engineFactory = EngineFactory { MpvEngine() }

    fun create(): PlayerSession {
        val profile = profiles.active.value
        val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val options = runBlocking {
            PlayerOptions(
                spanishOnly = profile.spanishOnlySources,
                spanishFirst = profile.spanishFirst || profile.spanishOnlySources,
                subtitlePreference = profile.subtitlePreference,
                autoNext = settings.autoNextEpisode.first(),
                autoSkipIntro = settings.autoSkipIntro.first(),
                voiceBoost = settings.voiceBoost.first(),
                equalizer = settings.equalizerPreset.first(),
                resumeRewindMs = settings.currentExtras.resumeRewindSeconds * 1_000L,
                audioDelayMs = settings.currentExtras.audioDelayMs,
                saveAudioDelay = { ms -> io.launch { settings.updateExtras { it.copy(audioDelayMs = ms) } } },
                videoFit = settings.videoFit.first(),
                subtitleAppearance = profile.subtitleAppearance,
                saveVideoFit = { fit -> io.launch { settings.setVideoFit(fit) } },
                saveSubtitleAppearance = { a -> io.launch { settings.setSubtitleAppearance(a) } },
            )
        }
        return PlayerSession(
            engineFactory = { engineFactory.create() }, resolve = { resolveStream(it) }, holder = holder,
            watchProgress = watchProgress, trakt = trakt, skipSegments = skipSegments, trackMemory = trackMemory,
            texts = texts, options = options, subtitleRepo = subtitles,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        )
    }
}

@Module
object PlayerModule {
    @Provides @IntoMap @ClassKey(PlayerSession::class)
    fun playerSession(factory: PlayerSessionFactory): ViewModel = factory.create()
}
