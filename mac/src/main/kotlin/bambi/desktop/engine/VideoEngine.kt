package bambi.desktop.engine

import androidx.compose.ui.graphics.ImageBitmap
import com.shieldstream.tv.model.SubtitleAppearance
import com.shieldstream.tv.model.VideoFit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

enum class TrackKind { AUDIO, SUBTITLE }

data class MediaTrack(
    val id: Int,
    val kind: TrackKind,
    val language: String?,
    val title: String?,
    val codec: String?,
    val selected: Boolean,
)

/** Capítulo del propio archivo; [title] vacío si no tiene nombre. */
data class Chapter(val startMs: Long, val title: String)

data class EngineState(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val paused: Boolean = true,
    val buffering: Boolean = false,
    val ready: Boolean = false,
    val ended: Boolean = false,
    val error: String? = null,
    val tracks: List<MediaTrack> = emptyList(),
    val chapters: List<Chapter> = emptyList(),
    /** Nº de la carga a la que pertenece este estado: la sesión descarta los de cargas anteriores. */
    val loadId: Int = 0,
)

/** Motor de vídeo: la sesión de reproducción solo habla con esta interfaz. */
interface VideoEngine : AutoCloseable {
    val state: StateFlow<EngineState>
    val frame: StateFlow<ImageBitmap?>
    fun load(url: String, startMs: Long, audioLanguages: List<String>)
    fun setPaused(paused: Boolean)
    fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float)
    fun setVolume(percent: Int)
    fun selectTrack(kind: TrackKind, id: Int?)
    fun addSubtitle(file: File)
    fun setSubtitleDelay(ms: Long)
    fun setSubtitleStyle(appearance: SubtitleAppearance)
    fun resize(widthPx: Int, heightPx: Int)
    /** Filtros de audio de mpv (`af`); vacío los quita. */
    fun setAudioFilter(filter: String) {}
    /** Retardo del audio respecto a la imagen (positivo = el audio suena después). */
    fun setAudioDelay(ms: Int) {}
}

/** Motores que saben encajar la imagen por sí mismos (mpv dibuja ya con las bandas). */
interface FitAware {
    fun setFit(fit: VideoFit)
}

/** Cuando libmpv no está o no arranca: no hace nada, y la sesión enseña el error. */
object NoEngine : VideoEngine {
    override val state: StateFlow<EngineState> = MutableStateFlow(EngineState())
    override val frame: StateFlow<ImageBitmap?> = MutableStateFlow(null)
    override fun load(url: String, startMs: Long, audioLanguages: List<String>) = Unit
    override fun setPaused(paused: Boolean) = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun setSpeed(speed: Float) = Unit
    override fun setVolume(percent: Int) = Unit
    override fun selectTrack(kind: TrackKind, id: Int?) = Unit
    override fun addSubtitle(file: File) = Unit
    override fun setSubtitleDelay(ms: Long) = Unit
    override fun setSubtitleStyle(appearance: SubtitleAppearance) = Unit
    override fun resize(widthPx: Int, heightPx: Int) = Unit
    override fun close() = Unit
}
