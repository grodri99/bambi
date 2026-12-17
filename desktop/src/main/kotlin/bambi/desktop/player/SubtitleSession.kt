package bambi.desktop.player

import bambi.desktop.engine.VideoEngine
import com.shieldstream.tv.domain.SubtitleRepository
import com.shieldstream.tv.model.*
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

sealed interface SubtitleState {
    data object Idle : SubtitleState
    data class Searching(val language: String) : SubtitleState
    data class Results(val language: String, val items: List<ExternalSubtitle>) : SubtitleState
    data class Downloading(val language: String, val item: ExternalSubtitle) : SubtitleState
    data class Attached(val label: String) : SubtitleState
    data class Error(val language: String, val message: String) : SubtitleState
}

/** Subtítulos externos: buscar, descargar y cargar en el motor, desfase manual (pasos de 250 ms) y apariencia. */
class SubtitleSession(
    private val scope: CoroutineScope,
    private val repo: SubtitleRepository,
    private val engine: VideoEngine,
    private val texts: Texts,
    private val media: () -> PlaybackMedia?,
    private val fileName: () -> String?,
    initialAppearance: SubtitleAppearance,
    private val saveAppearance: (SubtitleAppearance) -> Unit = {},
) {
    private val _state = MutableStateFlow<SubtitleState>(SubtitleState.Idle)
    val state: StateFlow<SubtitleState> = _state.asStateFlow()
    private val _offset = MutableStateFlow(0L)
    val offsetMs: StateFlow<Long> = _offset.asStateFlow()
    private val _appearance = MutableStateFlow(initialAppearance.normalized())
    val appearance: StateFlow<SubtitleAppearance> = _appearance.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()
    private var job: Job? = null
    private var generation = 0
    private var attachedLabel: String? = null

    init { engine.setSubtitleStyle(_appearance.value) }

    private fun query(language: String) = media()?.let { SubtitleQuery(it, language, fileName()) }

    fun search(language: String) {
        val q = query(language) ?: run { _state.value = SubtitleState.Error(language, texts.get(StringsR.string.player_unknown_what_s_playing)); return }
        job?.cancel()
        val g = ++generation
        _state.value = SubtitleState.Searching(language)
        job = scope.launch {
            runCatching { repo.search(q) }
                .onSuccess { if (g == generation) _state.value = SubtitleState.Results(language, it) }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (g == generation) _state.value = SubtitleState.Error(language, it.message ?: texts.get(StringsR.string.player_error_searching_subtitles))
                }
        }
    }

    fun download(item: ExternalSubtitle) {
        val q = query(item.language) ?: return
        val previous = _state.value
        job?.cancel()
        val g = ++generation
        _state.value = SubtitleState.Downloading(item.language, item)
        job = scope.launch {
            runCatching {
                val file = repo.download(item, q)
                val f = File(file.path)
                check(!f.exists() || f.length() > 0) { texts.get(StringsR.string.player_the_subtitle_is_empty_or_unreadable) }
                file
            }.onSuccess { file ->
                if (g != generation) return@onSuccess
                engine.addSubtitle(File(file.path))
                if (_offset.value != 0L) engine.setSubtitleDelay(_offset.value)
                attachedLabel = file.label
                _state.value = SubtitleState.Attached(file.label)
            }.onFailure { e ->
                if (e is CancellationException) throw e
                if (g != generation) return@onFailure
                // Se queda el subtítulo que ya había (o la lista) y se avisa.
                _notice.value = e.message ?: texts.get(StringsR.string.player_couldn_t_download)
                _state.value = attachedLabel?.let { SubtitleState.Attached(it) } ?: previous.takeIf { it is SubtitleState.Results }
                    ?: SubtitleState.Error(item.language, e.message ?: texts.get(StringsR.string.player_couldn_t_download))
            }
        }
    }

    fun later() = nudge(OFFSET_STEP_MS)
    fun earlier() = nudge(-OFFSET_STEP_MS)
    private fun nudge(delta: Long) {
        if (attachedLabel == null) return
        _offset.value += delta
        engine.setSubtitleDelay(_offset.value)
    }

    /** Fuente nueva: el desfase y el subtítulo externo de la anterior no valen. */
    fun onNewSource() {
        job?.cancel(); generation++
        attachedLabel = null
        _offset.value = 0
        engine.setSubtitleDelay(0)
        _state.value = SubtitleState.Idle
    }

    fun reset() { job?.cancel(); generation++; _state.value = attachedLabel?.let { SubtitleState.Attached(it) } ?: SubtitleState.Idle }
    fun clearNotice() { _notice.value = null }

    fun setAppearance(a: SubtitleAppearance) {
        val n = a.normalized()
        _appearance.value = n
        engine.setSubtitleStyle(n)
        saveAppearance(n)
    }

    companion object { const val OFFSET_STEP_MS = 250L }
}
