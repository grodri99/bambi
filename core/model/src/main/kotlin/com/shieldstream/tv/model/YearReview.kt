package com.shieldstream.tv.model

import java.util.Calendar
import java.util.TimeZone

/** Algo visto entero: [key] es la clave de progreso («movie:603», «tv:1399:1:2»). */
data class YearPlay(val key: String, val at: Long, val minutes: Int) {
    val isMovie: Boolean get() = key.startsWith("movie:")

    /** «movie:603» o «tv:1399»: lo mismo para todos los capítulos de una serie. */
    val titleKey: String get() = if (isMovie) key else key.split(':').take(2).joinToString(":")
}

enum class DayMoment { MORNING, AFTERNOON, EVENING, NIGHT }

/** Lo que se sabe del año solo con las fechas. */
data class YearStats(
    val year: Int,
    val minutes: Int,
    val movies: Int,
    val episodes: Int,
    val shows: Int,
    val activeDays: Int,
    /** Días seguidos viendo algo. */
    val streakDays: Int,
    val busiestDay: Long,
    val busiestDayPlays: Int,
    val busiestDayMinutes: Int,
    /** Minutos de cada mes, de enero a diciembre. */
    val months: List<Int>,
    val moment: DayMoment,
    /** Títulos ([YearPlay.titleKey]) de más a menos tiempo. */
    val titles: List<TitleTime>,
) {
    data class TitleTime(val key: String, val minutes: Int, val plays: Int)

    companion object {
        /** Menos que esto no da para un resumen. */
        const val MIN_PLAYS = 5
        private const val BULK = 4
        private const val MINUTE = 60_000L
        private const val SAME_VIEWING_MS = 90 * MINUTE

        /**
         * null si no se vio casi nada. No cuentan las tandas marcadas de golpe (una temporada entera en el mismo minuto):
         * eso es ponerse al día en Trakt, no verla.
         */
        fun of(year: Int, plays: List<YearPlay>, zone: TimeZone = TimeZone.getDefault()): YearStats? {
            val calendar = Calendar.getInstance(zone)
            fun <T> at(time: Long, read: Calendar.() -> T): T = calendar.apply { timeInMillis = time }.read()
            val bulk = plays.groupingBy { it.at / MINUTE }.eachCount().filterValues { it >= BULK }.keys
            val last = HashMap<String, Long>()
            val real = plays
                .filter { it.at / MINUTE !in bulk && at(it.at) { get(Calendar.YEAR) } == year }
                .sortedBy { it.at }
                // El mismo capítulo apuntado dos veces seguidas (al pausar y al terminar) es uno.
                .filter { play -> (last.put(play.key, play.at)?.let { play.at - it > SAME_VIEWING_MS }) ?: true }
            if (real.size < MIN_PLAYS) return null

            val byDay = real.groupBy { at(it.at) { get(Calendar.DAY_OF_YEAR) } }
            var streak = 0
            var longest = 0
            var previous = -1
            for (day in byDay.keys.sorted()) {
                streak = if (day == previous + 1) streak + 1 else 1
                longest = maxOf(longest, streak)
                previous = day
            }
            val busiest = byDay.values.maxBy { day -> day.sumOf { it.minutes } }
            val months = MutableList(12) { 0 }
            real.forEach { months[at(it.at) { get(Calendar.MONTH) }] += it.minutes }
            val moment = real.groupBy { momentOf(at(it.at) { get(Calendar.HOUR_OF_DAY) }) }
                .maxBy { (_, list) -> list.sumOf { it.minutes } }.key
            val titles = real.groupBy { it.titleKey }
                .map { (key, list) -> TitleTime(key, list.sumOf { it.minutes }, list.size) }
                .sortedByDescending { it.minutes }
            return YearStats(
                year = year,
                minutes = real.sumOf { it.minutes },
                movies = real.filter { it.isMovie }.distinctBy { it.key }.size,
                episodes = real.count { !it.isMovie },
                shows = titles.count { it.key.startsWith("tv:") },
                activeDays = byDay.size,
                streakDays = longest,
                busiestDay = busiest.first().at,
                busiestDayPlays = busiest.size,
                busiestDayMinutes = busiest.sumOf { it.minutes },
                months = months,
                moment = moment,
                titles = titles,
            )
        }

        /** La hora es la de terminar de verlo: por eso la noche empieza tarde. */
        private fun momentOf(hour: Int): DayMoment = when (hour) {
            in 6..13 -> DayMoment.MORNING
            in 14..20 -> DayMoment.AFTERNOON
            in 21..23 -> DayMoment.EVENING
            else -> DayMoment.NIGHT
        }
    }
}

data class YearTitle(val item: CatalogItem, val logoUrl: String?, val minutes: Int, val plays: Int)

data class YearGenre(val name: String, val minutes: Int)

data class YearPerson(val person: Person, val titles: List<CatalogItem>)

/** «Tu año en Bambi». */
data class YearReview(
    val stats: YearStats,
    val show: YearTitle? = null,
    val otherShows: List<YearTitle> = emptyList(),
    val movie: YearTitle? = null,
    val genres: List<YearGenre> = emptyList(),
    val person: YearPerson? = null,
    val posters: List<String> = emptyList(),
) {
    companion object {
        /** De qué año toca enseñar el resumen: en diciembre, el que acaba; en enero, el que acabó; si no, ninguno. */
        fun yearFor(now: Calendar): Int? = when (now.get(Calendar.MONTH)) {
            Calendar.DECEMBER -> now.get(Calendar.YEAR)
            Calendar.JANUARY -> now.get(Calendar.YEAR) - 1
            else -> null
        }
    }
}
