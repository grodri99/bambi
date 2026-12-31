package com.shieldstream.tv.domain

import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.PlaybackMedia
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.flow.StateFlow

/** Otra tele de casa con Bambi abierta. */
data class NearbyTv(val id: String, val name: String, val state: State) {
    enum class State {
        FREE,

        /** Ya está viendo algo: no se le quita. */
        WATCHING,

        /** Con un perfil infantil abierto. */
        KIDS,

        /** Usa otras claves: no es de la misma casa, o le falta la configuración. */
        OTHER_ACCOUNT,
    }
}

/** Lo que se está viendo, con todo lo que hace falta para seguir en otra tele. */
data class Handoff(
    val item: CatalogItem,
    val progressKey: String,
    val label: String,
    val media: PlaybackMedia?,
    /** La que suena, la primera; luego las siguientes de la cola. Vacía si es una descarga: la otra tele busca. */
    val sources: List<StreamSource>,
    val next: NextEpisode?,
    val positionMs: Long,
    val durationMs: Long,
    /** Clave con la que se recuerdan las pistas elegidas, y cuáles son. */
    val trackKey: String? = null,
    val audio: String? = null,
    val subtitle: String? = null,
    /** Nombre de la tele de la que viene. */
    val from: String = "",
)

enum class HandoffResult { SENT, BUSY, FAILED }

/** Pasar lo que se ve de una tele a otra por la red de casa. */
interface NearbyTvs {
    /** Nombre con el que las demás ven a esta. */
    val ownName: StateFlow<String>

    /** Las encontradas desde [look]. */
    val tvs: StateFlow<List<NearbyTv>>

    fun look()

    fun stopLooking()

    suspend fun send(tv: NearbyTv, handoff: Handoff): HandoffResult

    /** Se queda esperando un rato: la primera tele de casa que abra Bambi pregunta si se sigue en ella. */
    fun leaveWaiting(handoff: Handoff)

    /** Recién llegado de otra tele: hay que abrirlo. */
    val incoming: StateFlow<Handoff?>

    /** Otra tele lo dejó esperando: hay que preguntar. */
    val waiting: StateFlow<Handoff?>

    /** Ya se ha abierto [incoming]. */
    fun opened()

    /** Respuesta a [waiting]: al aceptar pasa a [incoming]. */
    fun answerWaiting(accept: Boolean)

    /** Esta tele está viendo algo y no puede recibir nada. */
    fun setWatching(watching: Boolean)

    /** Bambi está a la vista: solo entonces la encuentran las demás. */
    fun setVisible(visible: Boolean)
}
