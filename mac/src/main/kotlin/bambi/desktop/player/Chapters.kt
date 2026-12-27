package bambi.desktop.player

import bambi.desktop.engine.Chapter
import com.shieldstream.tv.domain.SkipSegments
import com.shieldstream.tv.domain.TimeRange

/** Capítulos del propio archivo: intro, resumen y créditos sacados de sus nombres (como ChapterSegments en la tele). */
object Chapters {
    private val INTRO = Regex("(?i)(intro|introduction|opening|opening credits|opening theme|op|main titles?|title sequence|theme song|cabecera|introducci[oó]n)\\s*\\d{0,2}")
    private val RECAP = Regex("(?i)(recap|previously.*|resumen|anteriormente.*)")
    private val OUTRO = Regex("(?i)(credits|end credits|closing credits|ending|ending theme|ed|outro|cr[eé]ditos( finales)?)\\s*\\d{0,2}")
    private val INTRO_LENGTH = 10_000L..200_000L
    private val CLOCK_NAME = Regex("[\\d:.,\\s]+")

    fun segments(chapters: List<Chapter>): SkipSegments {
        fun range(pattern: Regex): TimeRange? {
            val index = chapters.indexOfFirst { pattern.matches(it.title) }
            if (index < 0) return null
            return TimeRange(chapters[index].startMs, chapters.getOrNull(index + 1)?.startMs ?: Long.MAX_VALUE)
        }
        fun TimeRange.skippable() = takeIf { endMs != Long.MAX_VALUE && endMs - startMs in INTRO_LENGTH }
        return SkipSegments(intro = range(INTRO)?.skippable(), recap = range(RECAP)?.skippable(), outro = range(OUTRO))
    }

    /** Lo de IntroDB manda; los capítulos rellenan lo que falte. */
    fun merge(database: SkipSegments, chapters: SkipSegments) = SkipSegments(
        intro = database.intro ?: chapters.intro,
        recap = database.recap ?: chapters.recap,
        outro = database.outro ?: chapters.outro,
        postCredits = database.postCredits,
    )

    fun indexAt(chapters: List<Chapter>, positionMs: Long): Int = chapters.indexOfLast { it.startMs <= positionMs }

    /** Nombre del capítulo, o null si no tiene (o el archivo solo repite la hora, como hacen muchos). */
    fun nameOf(chapter: Chapter): String? = chapter.title.takeIf { it.isNotBlank() && !CLOCK_NAME.matches(it) }
}
