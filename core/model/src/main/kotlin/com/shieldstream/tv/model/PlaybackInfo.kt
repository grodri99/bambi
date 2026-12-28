package com.shieldstream.tv.model

/** Lo que enseña el reproductor en pausa: qué se está viendo y quién sale. */
data class PlaybackInfo(
    val logoUrl: String? = null,
    /** En un capítulo, la suya; si no tiene, la de la serie. */
    val overview: String = "",
    /** En un capítulo, primero los que salen en él, también los invitados. */
    val cast: List<Person> = emptyList(),
    val creditScene: CreditScene? = null,
)

/** Escena extra al final de una película, según las etiquetas de TMDB. */
enum class CreditScene {
    /** Cuando acaban los créditos. */
    AFTER,

    /** En medio de los créditos. */
    DURING,
    ;

    companion object {
        private const val AFTER_CREDITS = 179430
        private const val DURING_CREDITS = 179431

        /** Si las hay de los dos tipos cuenta la última: es la que hay que esperar. */
        fun of(keywordIds: Collection<Int>): CreditScene? = when {
            AFTER_CREDITS in keywordIds -> AFTER
            DURING_CREDITS in keywordIds -> DURING
            else -> null
        }
    }
}
