package com.shieldstream.tv.model

/** «¿Qué vemos?»: de qué hay ganas. */
enum class WatchMood { LAUGH, THRILL, ACTION, CRY, LOVE, FEAR, MYSTERY, THINK, ESCAPE, REAL, CLASSIC, ANYTHING }

/** Cuánto tiempo hay. */
enum class WatchTime {
    ANY,

    /** Un capítulo de una serie. */
    EPISODE,

    /** Película de hasta hora y media. */
    SHORT,

    /** Película de unas dos horas. */
    MEDIUM,

    /** Película larga, sin mirar el reloj. */
    LONG,
}

/** Quién está en el sofá. */
enum class WatchCompany { ALONE, COUPLE, FRIENDS, FAMILY }

data class WatchPick(
    val mood: WatchMood = WatchMood.LAUGH,
    val time: WatchTime = WatchTime.ANY,
    val company: WatchCompany = WatchCompany.ALONE,
    /** Cada «Otras ideas» suma uno. */
    val round: Int = 0,
)
