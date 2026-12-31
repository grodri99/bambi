package bambi.desktop.player

import com.shieldstream.tv.domain.ResolveState
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed interface QueueEvent {
    data class Resolving(val message: String, val attempt: Int, val total: Int) : QueueEvent
    data class Ready(val url: String, val index: Int, val source: StreamSource) : QueueEvent
    data class Fallback(val index: Int, val notice: String) : QueueEvent
    data class Error(val message: String) : QueueEvent
}

sealed interface QueueAction {
    data object Ignored : QueueAction
    data object AudioAccepted : QueueAction
    data class Notice(val message: String) : QueueAction
    data class FatalError(val message: String) : QueueAction
    data class SwitchSource(val index: Int, val notice: String? = null) : QueueAction
}

/** Cola de fuentes con los mismos límites que el original: 8 intentos y 3 saltos por idioma. */
class SourceQueue(
    private val queue: List<StreamSource>,
    private val resolve: (StreamSource) -> Flow<ResolveState>,
    private val texts: Texts,
    private val spanishOnly: Boolean,
    private val spanishFirst: Boolean,
) {
    var queueIndex = 0
        private set
    var everPlayed = false
    var slateChecked = false
        private set
    var spanishChecked = false
        private set
    private var spanishSkips = 0
    private var spanishFallback: Int? = null
    private var lastQueueError = ""
    private var allNotCached = true

    fun resolve(from: Int): Flow<QueueEvent> = flow {
        var attempts = 0
        for (index in from until queue.size) {
            if (attempts >= MAX_ATTEMPTS) break
            val source = queue[index]
            var outcome: ResolveState? = null
            resolve(source).collect { state ->
                when (state) {
                    is ResolveState.Progress -> {
                        val prefix = if (index > 0) texts.get(StringsR.string.player_queue_source, index + 1, queue.size) else ""
                        emit(QueueEvent.Resolving(prefix + state.message, index + 1, queue.size))
                    }
                    is ResolveState.Ready, is ResolveState.Failed -> outcome = state
                }
            }
            when (val result = outcome) {
                is ResolveState.Ready -> {
                    queueIndex = index
                    everPlayed = false
                    slateChecked = false
                    spanishChecked = false
                    emit(QueueEvent.Ready(result.url, index, source))
                    return@flow
                }
                is ResolveState.Failed -> {
                    if (!result.blocked) attempts++
                    lastQueueError = result.message
                    if (!result.notCached) allNotCached = false
                }
                else -> Unit
            }
        }
        spanishFallback?.let { back ->
            spanishFallback = null
            spanishSkips = MAX_SPANISH_SKIPS
            emit(QueueEvent.Fallback(back, texts.get(StringsR.string.player_no_other_working_spanish_source_back_to)))
            return@flow
        }
        emit(
            QueueEvent.Error(
                if (allNotCached) {
                    texts.get(StringsR.string.player_none_of_the_sources_tried_is_cached) +
                        "${queue.firstNotNullOfOrNull { it.debrid } ?: "Real-Debrid"}.\n$lastQueueError"
                } else {
                    texts.get(StringsR.string.player_none_of_the_sources_tried_worked) + "\n$lastQueueError"
                },
            ),
        )
    }

    /** [audio]: idiomas de las pistas de audio (null = sin etiqueta). Solo se mira una vez por fuente. */
    fun checkSpanishAudio(audio: List<String?>): QueueAction {
        if (spanishChecked || !spanishFirst) return QueueAction.Ignored
        spanishChecked = true
        val source = queue.getOrNull(queueIndex) ?: return QueueAction.Ignored
        if (!spanishOnly && source.spanishAudioScore == 0) return QueueAction.Ignored
        val known = audio.filterNot { SegmentRules.isUnknown(it) }
        if (known.any { SegmentRules.isSpanish(it) } || (!spanishOnly && known.isEmpty())) return QueueAction.AudioAccepted
        // Primero una que diga castellano de verdad; si no hay, cualquiera que apunte a español.
        val next = (queueIndex + 1 until queue.size).firstOrNull { queue[it].advertisesSpanishAudio }
            ?: (queueIndex + 1 until queue.size).firstOrNull { queue[it].spanishAudioScore > 0 }
        if (next == null || spanishSkips >= MAX_SPANISH_SKIPS) {
            return if (spanishOnly) QueueAction.FatalError(texts.get(StringsR.string.player_no_sources_with_verified_spanish_audio_available))
            else QueueAction.Notice(texts.get(StringsR.string.player_this_source_has_no_spanish_audio))
        }
        spanishSkips++
        if (!spanishOnly && spanishFallback == null) spanishFallback = queueIndex
        return QueueAction.SwitchSource(next, texts.get(StringsR.string.player_no_spanish_audio_trying_another_source))
    }

    /** Otra fuente, o error si no queda ninguna y es imposible que el vídeo sea lo que dice. */
    fun checkErrorSlate(durationMs: Long): QueueAction? {
        if (slateChecked || durationMs <= 0) return null
        slateChecked = true
        val source = queue.getOrNull(queueIndex) ?: return null
        if (source.resolveUrl == null || !SegmentRules.isErrorSlate(durationMs, source.sizeBytes)) return null
        val hasNext = queueIndex + 1 < queue.size
        if (!hasNext && !SegmentRules.isImpossibleSize(durationMs, source.sizeBytes)) return null
        lastQueueError = texts.get(StringsR.string.player_the_addon_couldn_t_find_this_source)
        allNotCached = false
        if (!hasNext) return QueueAction.FatalError(lastQueueError)
        return QueueAction.SwitchSource(queueIndex + 1, texts.get(StringsR.string.player_that_source_doesn_t_have_the_episode))
    }

    fun onSourceOpenError(message: String): QueueAction.SwitchSource? {
        if (everPlayed || queueIndex + 1 >= queue.size) return null
        lastQueueError = texts.get(StringsR.string.player_source_open_error, message)
        allNotCached = false
        return QueueAction.SwitchSource(queueIndex + 1)
    }

    fun onLoaded() { spanishChecked = false }

    private companion object {
        const val MAX_ATTEMPTS = 8
        const val MAX_SPANISH_SKIPS = 3
    }
}
