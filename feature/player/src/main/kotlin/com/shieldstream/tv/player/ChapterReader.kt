package com.shieldstream.tv.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.shieldstream.tv.domain.SkipSegments
import com.shieldstream.tv.domain.TimeRange
import com.shieldstream.tv.media.mkv.MediaChapter
import com.shieldstream.tv.media.mkv.MkvChapters
import com.shieldstream.tv.model.Lang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/** Capítulos del vídeo que se está viendo, leídos con la misma conexión que el reproductor. */
@OptIn(UnstableApi::class)
internal object ChapterReader {
    suspend fun read(factory: DataSource.Factory, url: String): List<MediaChapter> = withTimeoutOrNull(TIMEOUT_MS) {
        runCatching {
            runInterruptible(Dispatchers.IO) {
                MkvChapters.find(if (Lang.isEnglish) "eng" else "spa") { position, length -> bytes(factory, url, position, length) }
            }
        }.onFailure { Log.i("Chapters", "Sin capítulos: ${it.javaClass.simpleName}") }.getOrNull()
    }.orEmpty()

    private fun bytes(factory: DataSource.Factory, url: String, position: Long, length: Int): ByteArray? {
        val source = factory.createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(Uri.parse(url)).setPosition(position).setLength(length.toLong()).build())
            val out = ByteArray(length)
            var filled = 0
            while (filled < length) {
                val read = source.read(out, filled, length - filled)
                if (read == C.RESULT_END_OF_INPUT) break
                filled += read
            }
            return if (filled == length) out else out.copyOf(filled)
        } finally {
            runCatching { source.close() }
        }
    }

    private const val TIMEOUT_MS = 12_000L
}

/** Intro, resumen y créditos sacados del nombre de los capítulos, para lo que IntroDB no conoce (mucho anime). */
internal object ChapterSegments {
    private val INTRO = Regex("(?i)(intro|introduction|opening|opening credits|opening theme|op|main titles?|title sequence|theme song|cabecera|introducci[oó]n)\\s*\\d{0,2}")
    private val RECAP = Regex("(?i)(recap|previously.*|resumen|anteriormente.*)")
    private val OUTRO = Regex("(?i)(credits|end credits|closing credits|ending|ending theme|ed|outro|cr[eé]ditos( finales)?)\\s*\\d{0,2}")
    private val INTRO_LENGTH = 10_000L..200_000L

    fun from(chapters: List<MediaChapter>): SkipSegments {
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
}
