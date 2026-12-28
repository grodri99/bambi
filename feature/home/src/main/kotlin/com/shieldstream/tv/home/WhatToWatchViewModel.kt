package com.shieldstream.tv.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.WatchCompany
import com.shieldstream.tv.model.WatchMood
import com.shieldstream.tv.model.WatchPick
import com.shieldstream.tv.model.WatchProgress
import com.shieldstream.tv.model.WatchTime
import com.shieldstream.tv.ui.component.CardFacts
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

/** Lo que hay debajo de las preguntas. */
internal sealed interface WatchIdeas {
    data object Loading : WatchIdeas

    /** Vacía si nada encaja con esas respuestas. [pick]: a cuáles contesta. */
    data class Ready(val pick: WatchPick, val items: List<CatalogItem>) : WatchIdeas
    data object Failed : WatchIdeas
}

@HiltViewModel
class WhatToWatchViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    private val myList: MyListRepository,
    private val progress: WatchProgressRepository,
) : ViewModel() {
    private val _pick = MutableStateFlow(WatchPick(time = timeFor(Calendar.getInstance())))
    val pick: StateFlow<WatchPick> = _pick.asStateFlow()

    private val _ideas = MutableStateFlow<WatchIdeas>(WatchIdeas.Loading)
    internal val ideas: StateFlow<WatchIdeas> = _ideas.asStateFlow()

    internal val facts = CardFacts { catalog.titleFacts(it) }
    val listed: Set<String> get() = myList.entries.value.mapTo(HashSet()) { it.key }

    private val found = HashMap<WatchPick, List<CatalogItem>>()
    private var job: Job? = null

    init {
        search(wait = false)
    }

    fun mood(mood: WatchMood) = change { it.copy(mood = mood, round = 0) }
    fun time(time: WatchTime) = change { it.copy(time = time, round = 0) }
    fun company(company: WatchCompany) = change { it.copy(company = company, round = 0) }

    fun otherIdeas() {
        _pick.value = _pick.value.let { it.copy(round = it.round + 1) }
        search(wait = false)
    }

    fun retry() = search(wait = false)

    private fun change(transform: (WatchPick) -> WatchPick) {
        val next = transform(_pick.value)
        // Volver a pasar por la que ya estaba elegida no cambia las ideas.
        if (next.copy(round = 0) == _pick.value.copy(round = 0)) return
        _pick.value = next
        search(wait = true)
    }

    private fun search(wait: Boolean) {
        val pick = _pick.value
        job?.cancel()
        found[pick]?.let {
            _ideas.value = WatchIdeas.Ready(pick, it)
            return
        }
        job = viewModelScope.launch {
            // Pasando deprisa por las respuestas solo se busca en la que se para.
            if (wait) delay(SETTLE_MS)
            if (_ideas.value !is WatchIdeas.Ready) _ideas.value = WatchIdeas.Loading
            val seen = seenKeys(progress.progress.value)
            try {
                val items = catalog.whatToWatch(pick, listed) { it.key in seen }
                // Se han acabado las ideas: se vuelve a las primeras.
                if (items.isEmpty() && pick.round > 0) {
                    _pick.value = pick.copy(round = 0)
                    search(wait = false)
                    return@launch
                }
                found[pick] = items
                _ideas.value = WatchIdeas.Ready(pick, items)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _ideas.value = WatchIdeas.Failed
            }
        }
    }

    private companion object {
        const val SETTLE_MS = 260L
    }
}

/** Con qué tiempo se abre: entre semana por la noche, un capítulo; el resto, lo que sea. */
internal fun timeFor(now: Calendar): WatchTime {
    val day = now.get(Calendar.DAY_OF_WEEK)
    val weekday = day != Calendar.FRIDAY && day != Calendar.SATURDAY && day != Calendar.SUNDAY
    return if (weekday && now.get(Calendar.HOUR_OF_DAY) >= 22) WatchTime.EPISODE else WatchTime.ANY
}

/** Títulos vistos o empezados, por su clave de catálogo («MOVIE_603»). */
internal fun seenKeys(progress: Map<String, WatchProgress>): Set<String> = progress.keys.mapNotNullTo(HashSet()) { key ->
    val parts = key.split(':')
    val id = parts.getOrNull(1) ?: return@mapNotNullTo null
    when (parts[0]) {
        "movie" -> "${MediaType.MOVIE.name}_$id"
        "tv" -> "${MediaType.TV.name}_$id"
        else -> null
    }
}
