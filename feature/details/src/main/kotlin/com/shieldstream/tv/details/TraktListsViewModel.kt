package com.shieldstream.tv.details

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.TraktListsRepository
import com.shieldstream.tv.domain.TraktPersonalList
import com.shieldstream.tv.model.MediaType
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Listas personales de Trakt en el menú «Más» de la ficha: ver en cuáles está el título y añadirlo o quitarlo. */
@HiltViewModel
class TraktListsViewModel @Inject constructor(
    private val repository: TraktListsRepository,
) : ViewModel() {
    val lists: StateFlow<List<TraktPersonalList>> = repository.lists

    /** Listas con un cambio en curso (para no repetirlo y enseñar que se está guardando). */
    private val _busy = MutableStateFlow<Set<Long>>(emptySet())
    val busy: StateFlow<Set<Long>> = _busy.asStateFlow()

    private val _failed = MutableStateFlow<Set<Long>>(emptySet())
    val failed: StateFlow<Set<Long>> = _failed.asStateFlow()

    fun contains(list: TraktPersonalList, type: MediaType, id: String): Boolean =
        list.entries.any { it.type == type && it.id == id }

    fun toggle(list: TraktPersonalList, type: MediaType, id: String) {
        if (list.id in _busy.value) return
        val listed = !contains(list, type, id)
        _busy.value = _busy.value + list.id
        _failed.value = _failed.value - list.id
        viewModelScope.launch {
            val ok = repository.setListed(list.id, type, id, listed)
            _busy.value = _busy.value - list.id
            if (!ok) _failed.value = _failed.value + list.id
        }
    }
}
