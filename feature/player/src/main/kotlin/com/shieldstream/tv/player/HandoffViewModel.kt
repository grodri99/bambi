package com.shieldstream.tv.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.Handoff
import com.shieldstream.tv.domain.HandoffResult
import com.shieldstream.tv.domain.NearbyTv
import com.shieldstream.tv.domain.NearbyTvs
import com.shieldstream.tv.domain.NextEpisode
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.PlaybackMedia
import com.shieldstream.tv.model.StreamSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Cómo va lo de pasar el vídeo a otra tele. */
internal sealed interface HandoffState {
    data object Choosing : HandoffState
    data class Sending(val tvId: String) : HandoffState

    /** No ha podido ser con [tvId]; se puede elegir otra. */
    data class Refused(val tvId: String, val busy: Boolean) : HandoffState

    /** Ya está en la otra ([tvName]), o esperando a la primera que se abra (null). */
    data class Done(val tvName: String?) : HandoffState
}

/** Lo que el reproductor sabe de lo que está sonando. */
internal data class PlaybackSnapshot(
    val progressKey: String,
    val label: String,
    val media: PlaybackMedia?,
    val sources: List<StreamSource>,
    val next: NextEpisode?,
    val positionMs: Long,
    val durationMs: Long,
    val trackKey: String?,
    val audio: String?,
    val subtitle: String?,
)

/** Pasar lo que se ve a otra tele de casa. */
@HiltViewModel
class HandoffViewModel @Inject constructor(
    private val holder: SelectedContentHolder,
    private val nearby: NearbyTvs,
    private val catalog: CatalogRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val tvs: StateFlow<List<NearbyTv>> = nearby.tvs
    val ownName: StateFlow<String> = nearby.ownName

    private val _state = MutableStateFlow<HandoffState>(HandoffState.Choosing)
    internal val state: StateFlow<HandoffState> = _state.asStateFlow()

    init {
        // Con el reproductor abierto esta tele no recibe nada de otra.
        nearby.setWatching(true)
    }

    fun look() {
        _state.value = HandoffState.Choosing
        nearby.look()
    }

    fun stopLooking() = nearby.stopLooking()

    fun rename(name: String) {
        viewModelScope.launch { settings.updateExtras { it.copy(tvName = name) } }
    }

    internal fun send(tv: NearbyTv, snapshot: PlaybackSnapshot, onDone: () -> Unit) {
        if (_state.value is HandoffState.Sending || _state.value is HandoffState.Done) return
        _state.value = HandoffState.Sending(tv.id)
        viewModelScope.launch {
            val result = handoff(snapshot)?.let { nearby.send(tv, it) } ?: HandoffResult.FAILED
            if (result == HandoffResult.SENT) finish(tv.name, onDone) else _state.value = HandoffState.Refused(tv.id, busy = result == HandoffResult.BUSY)
        }
    }

    internal fun leaveWaiting(snapshot: PlaybackSnapshot, onDone: () -> Unit) {
        if (_state.value is HandoffState.Sending || _state.value is HandoffState.Done) return
        viewModelScope.launch {
            val handoff = handoff(snapshot) ?: return@launch
            // Antes de esperar: dejar de ver algo aquí es lo que quita lo que estuviera esperando.
            nearby.setWatching(false)
            nearby.leaveWaiting(handoff)
            finish(null, onDone)
        }
    }

    private suspend fun finish(name: String?, onDone: () -> Unit) {
        _state.value = HandoffState.Done(name)
        delay(DONE_VISIBLE_MS)
        onDone()
    }

    private suspend fun handoff(snapshot: PlaybackSnapshot): Handoff? {
        val target = playbackTarget(snapshot.progressKey) ?: return null
        val item = holder.details.value?.item?.takeIf { it.type == target.type && it.id == target.id } ?: try {
            catalog.getItem(target.type, target.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        return with(snapshot) {
            Handoff(item, progressKey, label, media, sources, next, positionMs, durationMs, trackKey, audio, subtitle)
        }
    }

    override fun onCleared() {
        nearby.stopLooking()
        nearby.setWatching(false)
    }

    private companion object {
        const val DONE_VISIBLE_MS = 1_700L
    }
}
