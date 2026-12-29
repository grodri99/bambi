package com.shieldstream.tv.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/** Búsqueda escrita en el móvil; [id] distingue dos envíos iguales. */
data class RemoteSearch(val id: Long, val text: String)

/** Lo que pide el móvil cuando hace de mando y no es una tecla. */
class RemoteBridge {
    private val ids = AtomicLong()
    private val _search = MutableStateFlow<RemoteSearch?>(null)
    val search: StateFlow<RemoteSearch?> = _search.asStateFlow()

    fun search(text: String) {
        _search.value = RemoteSearch(ids.incrementAndGet(), text)
    }

    private var takenId = 0L

    /** True la primera vez que alguien recoge [search]: al volver a crear el buscador no se repite la última. */
    @Synchronized
    fun take(search: RemoteSearch): Boolean = (search.id > takenId).also { if (it) takenId = search.id }
}
