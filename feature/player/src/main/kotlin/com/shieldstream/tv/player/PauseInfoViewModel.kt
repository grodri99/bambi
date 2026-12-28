package com.shieldstream.tv.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.MyListEntry
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.media.mkv.MediaChapter
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Person
import com.shieldstream.tv.model.PersonDetails
import com.shieldstream.tv.model.PlaybackInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Panel de un actor sin salir del vídeo. */
internal data class PersonPanelState(
    val person: Person,
    /** null mientras carga. */
    val details: PersonDetails? = null,
    val failed: Boolean = false,
)

/** Qué se está viendo y quién sale, para la pantalla de pausa y el aviso de escena poscréditos. */
@HiltViewModel
class PauseInfoViewModel @Inject constructor(
    holder: SelectedContentHolder,
    private val catalog: CatalogRepository,
    private val myList: MyListRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val playback = holder.playback.value
    private val target = playbackTarget(playback?.progressKey)

    val title: String = playback?.media?.title ?: playback?.label.orEmpty()

    /** «T2:E5 · Título del capítulo»; null en películas. */
    val chapter: String? = playback?.label?.removePrefix(title)?.removePrefix(" · ")?.takeIf { it.isNotBlank() && target?.season != null }

    /** De qué tele viene, si se ha pasado desde otra. */
    val from: String? = playback?.from

    val enabled: StateFlow<Boolean> = settings.extras.map { it.pauseInfo }
        .stateIn(viewModelScope, SharingStarted.Eagerly, settings.currentExtras.pauseInfo)

    private val _info = MutableStateFlow<PlaybackInfo?>(null)
    val info: StateFlow<PlaybackInfo?> = _info.asStateFlow()
    private var loading: Job? = null

    private val _person = MutableStateFlow<PersonPanelState?>(null)
    internal val person: StateFlow<PersonPanelState?> = _person.asStateFlow()

    val listed: StateFlow<Set<String>> = myList.entries.map { list -> list.mapTo(HashSet()) { it.key } as Set<String> }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Se puede llamar cuantas veces haga falta: solo se pide una vez, salvo que fallara. */
    fun load() {
        val what = target ?: return
        if (_info.value != null || loading?.isActive == true) return
        loading = viewModelScope.launch {
            _info.value = orNull { catalog.playbackInfo(what.type, what.id, what.season, what.episode) }
        }
    }

    fun openPerson(person: Person) {
        _person.value = PersonPanelState(person)
        viewModelScope.launch {
            val details = orNull { catalog.getPerson(person.id) }
            // Se ha podido cerrar o abrir otro mientras tanto.
            if (_person.value?.person?.id != person.id) return@launch
            // Lo que se está viendo no se ofrece otra vez.
            val others = details?.copy(knownFor = details.knownFor.filterNot { it.id == target?.id && it.type == target.type })
            _person.value = PersonPanelState(person, others, failed = details == null)
        }
    }

    fun closePerson() {
        _person.value = null
    }

    fun toggleMyList(item: CatalogItem) {
        if (MyListEntry.keyOf(item.type, item.id) in listed.value) myList.remove(item.type, item.id) else myList.add(item.type, item.id)
    }

    private suspend fun <T> orNull(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

internal data class PlaybackTarget(val type: MediaType, val id: String, val season: Int? = null, val episode: Int? = null)

/** «movie:603» o «tv:1399:1:2» → de qué título y capítulo se trata. */
internal fun playbackTarget(progressKey: String?): PlaybackTarget? {
    val parts = progressKey?.split(':') ?: return null
    val id = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
    return when (parts[0]) {
        "movie" -> PlaybackTarget(MediaType.MOVIE, id)
        "tv" -> PlaybackTarget(MediaType.TV, id, parts.getOrNull(2)?.toIntOrNull() ?: return null, parts.getOrNull(3)?.toIntOrNull() ?: return null)
        else -> null
    }
}

private val CREDITS_CHAPTER = Regex("""\bcredits?\b|cr[eé]ditos|end title""", RegexOption.IGNORE_CASE)

/**
 * Cuándo empiezan los créditos de una película: donde diga el archivo o, si no lo dice, unos minutos antes del final. Se
 * tira por lo bajo: avisar tarde es mejor que hacerlo con la película todavía en marcha.
 */
internal fun creditsStart(durationMs: Long, chapters: List<MediaChapter>): Long? {
    if (durationMs < 20 * 60_000L) return null
    val marked = chapters.lastOrNull { it.startMs in durationMs * 3 / 4 until durationMs && CREDITS_CHAPTER.containsMatchIn(it.title) }
    return marked?.startMs ?: (durationMs - (durationMs * 4 / 100).coerceIn(3 * 60_000L, 6 * 60_000L))
}
