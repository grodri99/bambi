package bambi.desktop.player

import androidx.compose.ui.graphics.ImageBitmap
import bambi.desktop.engine.EngineState
import bambi.desktop.engine.MediaTrack
import bambi.desktop.engine.TrackKind
import bambi.desktop.engine.VideoEngine
import com.shieldstream.tv.domain.*
import com.shieldstream.tv.model.*
import kotlinx.coroutines.flow.*
import java.io.File

/** Motor de mentira: el test pone el estado y mira qué se le ha pedido. */
class FakeEngine : VideoEngine {
    data class Load(val url: String, val startMs: Long, val langs: List<String>)

    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state
    override val frame: StateFlow<ImageBitmap?> = MutableStateFlow(null)
    val loads = mutableListOf<Load>()
    val seeks = mutableListOf<Long>()
    val selected = mutableListOf<Pair<TrackKind, Int?>>()
    val pauses = mutableListOf<Boolean>()
    val subtitles = mutableListOf<File>()
    val delays = mutableListOf<Long>()
    val styles = mutableListOf<SubtitleAppearance>()
    val audioFilters = mutableListOf<String>()
    var closed = false

    /** Cambia el estado manteniendo el id de la última carga, como hace el motor real. */
    fun set(block: EngineState.() -> EngineState) { _state.value = _state.value.block() }

    fun playing(positionMs: Long, durationMs: Long, tracks: List<MediaTrack> = _state.value.tracks) =
        set { copy(ready = true, paused = false, positionMs = positionMs, durationMs = durationMs, tracks = tracks, error = null, ended = false) }

    override fun load(url: String, startMs: Long, audioLanguages: List<String>) {
        loads += Load(url, startMs, audioLanguages)
        _state.value = EngineState(paused = false, loadId = loads.size)
    }
    override fun setPaused(paused: Boolean) { pauses += paused; set { copy(paused = paused) } }
    override fun seekTo(positionMs: Long) { seeks += positionMs; set { copy(positionMs = positionMs) } }
    override fun setSpeed(speed: Float) {}
    override fun setVolume(percent: Int) {}
    override fun selectTrack(kind: TrackKind, id: Int?) { selected += kind to id }
    override fun addSubtitle(file: File) { subtitles += file }
    override fun setSubtitleDelay(ms: Long) { delays += ms }
    override fun setSubtitleStyle(appearance: SubtitleAppearance) { styles += appearance }
    override fun resize(widthPx: Int, heightPx: Int) {}
    override fun setAudioFilter(filter: String) { audioFilters += filter }
    val audioDelays = mutableListOf<Int>()
    override fun setAudioDelay(ms: Int) { audioDelays += ms }
    override fun close() { closed = true }
}

fun audio(id: Int, lang: String?, selected: Boolean = false, title: String? = null) = MediaTrack(id, TrackKind.AUDIO, lang, title, "aac", selected)

class FakeProgress : WatchProgressRepository {
    val saves = mutableListOf<List<Any?>>()
    val map = mutableMapOf<String, WatchProgress>()
    override val progress = MutableStateFlow<Map<String, WatchProgress>>(emptyMap())
    override fun get(key: String) = map[key]
    override fun save(key: String, positionMs: Long, durationMs: Long, sourceId: String?) {
        saves += listOf(key, positionMs, durationMs, sourceId)
        map[key] = WatchProgress(positionMs, durationMs, 0L, sourceId)
    }
    override fun clear(key: String) { map.remove(key) }
    override val cleared = MutableSharedFlow<WatchProgressClear>()
    override fun importRemote(entries: Map<String, WatchProgress>) {}
    override fun removeRemote(keys: Collection<String>) {}
}

class FakeTrakt : TraktRepository {
    val scrobbles = mutableListOf<Triple<String, Float, ScrobbleAction>>()
    override val isConfigured = true
    override val isConnected = true
    override suspend fun requestDeviceCode(): Result<TraktDeviceCode> = TODO()
    override suspend fun pollDeviceToken(profileId: String, code: TraktDeviceCode): TraktAuthPoll = TODO()
    override suspend fun disconnect(profileId: String) {}
    override suspend fun recommendations(profileId: String, type: MediaType, limit: Int) = emptyList<String>()
    override suspend fun getRating(target: TraktRatingTarget): Int? = null
    override suspend fun setRating(target: TraktRatingTarget, rating: Int?) {}
    override fun syncActive(force: Boolean) {}
    override fun scrobble(progressKey: String, fraction: Float, action: ScrobbleAction) { scrobbles += Triple(progressKey, fraction, action) }
    override fun setWatched(progressKeys: Collection<String>, watched: Boolean) {}
}

class FakeMemory : TrackMemoryRepository {
    val audioMap = mutableMapOf<String, String>()
    val subMap = mutableMapOf<String, String>()
    override fun audio(mediaKey: String) = audioMap[mediaKey]
    override fun subtitle(mediaKey: String) = subMap[mediaKey]
    override fun saveAudio(mediaKey: String, language: String) { audioMap[mediaKey] = language }
    override fun saveSubtitle(mediaKey: String, language: String) { subMap[mediaKey] = language }
    override fun saveSubtitlesOff(mediaKey: String) { subMap[mediaKey] = TrackMemoryRepository.SUBTITLES_OFF }
    val sources = mutableMapOf<String, String>()
    override fun source(mediaKey: String) = sources[mediaKey]
    override fun saveSource(mediaKey: String, signature: String) { sources[mediaKey] = signature }
}

class FakeSegments(var segments: SkipSegments = SkipSegments.NONE) : SkipSegmentsRepository {
    override suspend fun episode(imdbId: String, season: Int, episode: Int) = segments
}

fun source(id: String, title: String = "Serie.1080p", sizeBytes: Long = 2_000_000_000, resolveUrl: String? = null) = StreamSource(
    id = id, title = title, infoHash = id, fileIdx = null, magnet = "", quality = Quality.FHD_1080, hdrType = HdrType.SDR,
    sizeBytes = sizeBytes, seeders = 1, isCached = true, resolveUrl = resolveUrl,
)
