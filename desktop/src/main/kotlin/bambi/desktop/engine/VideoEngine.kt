package bambi.desktop.engine

import androidx.compose.ui.graphics.ImageBitmap
import com.shieldstream.tv.model.SubtitleAppearance
import com.shieldstream.tv.model.VideoFit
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

data class EngineState(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val paused: Boolean = true,
    val buffering: Boolean = false,
    val ready: Boolean = false,
    val ended: Boolean = false,
    val error: String? = null,
    val tracks: List<MediaTrack> = emptyList(),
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
}

/** Motores que saben encajar la imagen por sí mismos (mpv dibuja ya con las bandas). */
interface FitAware {
    fun setFit(fit: VideoFit)
}
