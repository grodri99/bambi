package com.shieldstream.tv.media.mkv

/** Capítulo de un vídeo (los de los Blu-ray y muchos MKV). [title] vacío si el archivo no le pone nombre. */
data class MediaChapter(val startMs: Long, val title: String)

/**
 * Lee los capítulos de un MKV, que Media3 no expone. Solo pide el principio del archivo y, con el índice que hay ahí
 * (SeekHead), el trozo donde están los capítulos: unos KB, sin descargar el vídeo.
 */
object MkvChapters {
    private const val EBML = 0x1A45DFA3L
    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val CLUSTER = 0x1F43B675L
    private const val CHAPTERS = 0x1043A770L
    private const val EDITION = 0x45B9L
    private const val ATOM = 0xB6L
    private const val TIME_START = 0x91L
    private const val HIDDEN = 0x98L
    private const val DISPLAY = 0x80L
    private const val STRING = 0x85L
    private const val LANGUAGE = 0x437CL

    const val HEAD_BYTES = 64 * 1024
    private const val MAX_CHAPTERS_BYTES = 1024 * 1024
    private const val MAX_CHAPTERS = 300

    /** Elemento EBML: [start]..[end] es su contenido dentro del bloque leído. [end] puede pasarse de lo leído. */
    private class Element(val id: Long, val start: Int, val end: Long)

    /**
     * [read] devuelve hasta `length` bytes desde `position`, o null. [language] (ISO 639-2, "spa") elige el nombre si
     * hay varios. Vacío si no es un MKV o no trae al menos dos capítulos.
     */
    fun find(language: String, read: (position: Long, length: Int) -> ByteArray?): List<MediaChapter> {
        val head = read(0, HEAD_BYTES) ?: return emptyList()
        val ebml = element(head, 0)?.takeIf { it.id == EBML && it.end < head.size } ?: return emptyList()
        val segment = element(head, ebml.end.toInt())?.takeIf { it.id == SEGMENT } ?: return emptyList()
        var chaptersAt: Long? = null
        var at = segment.start
        while (at < head.size) {
            val e = element(head, at) ?: break
            if (e.id == CLUSTER) break
            if (e.id == CHAPTERS && e.end <= head.size) return parse(head, e.start, e.end.toInt(), language)
            if (e.id == SEEK_HEAD && e.end <= head.size) seekPosition(head, e)?.let { chaptersAt = segment.start + it }
            if (e.end > head.size) break
            at = e.end.toInt()
        }
        val position = chaptersAt ?: return emptyList()
        val header = read(position, 12) ?: return emptyList()
        val chapters = element(header, 0)?.takeIf { it.id == CHAPTERS } ?: return emptyList()
        val length = chapters.end - chapters.start
        if (length <= 0 || length > MAX_CHAPTERS_BYTES) return emptyList()
        val body = read(position + chapters.start, length.toInt())?.takeIf { it.size >= length } ?: return emptyList()
        return parse(body, 0, length.toInt(), language)
    }

    private fun seekPosition(data: ByteArray, seekHead: Element): Long? {
        for (seek in children(data, seekHead.start, seekHead.end.toInt()).filter { it.id == SEEK }) {
            val parts = children(data, seek.start, seek.end.toInt())
            val id = parts.firstOrNull { it.id == SEEK_ID }?.let { unsigned(data, it) }
            if (id == CHAPTERS) return parts.firstOrNull { it.id == SEEK_POSITION }?.let { unsigned(data, it) }
        }
        return null
    }

    private fun parse(data: ByteArray, start: Int, end: Int, language: String): List<MediaChapter> {
        val edition = children(data, start, end).firstOrNull { it.id == EDITION } ?: return emptyList()
        val chapters = children(data, edition.start, edition.end.toInt())
            .filter { it.id == ATOM }
            .take(MAX_CHAPTERS)
            .mapNotNull { atom ->
                val parts = children(data, atom.start, atom.end.toInt())
                if (parts.firstOrNull { it.id == HIDDEN }?.let { unsigned(data, it) } == 1L) return@mapNotNull null
                val time = parts.firstOrNull { it.id == TIME_START }?.let { unsigned(data, it) } ?: return@mapNotNull null
                val names = parts.filter { it.id == DISPLAY }.map { display ->
                    val inner = children(data, display.start, display.end.toInt())
                    val name = inner.firstOrNull { it.id == STRING }?.let { text(data, it) }.orEmpty()
                    val lang = inner.firstOrNull { it.id == LANGUAGE }?.let { text(data, it) } ?: "eng"
                    lang to name
                }
                MediaChapter(time / 1_000_000, (names.firstOrNull { it.first == language } ?: names.firstOrNull())?.second.orEmpty())
            }
            .sortedBy { it.startMs }
            .distinctBy { it.startMs }
        return if (chapters.size >= 2) chapters else emptyList()
    }

    private fun children(data: ByteArray, start: Int, end: Int): List<Element> {
        val result = ArrayList<Element>()
        var at = start
        while (at < end) {
            val e = element(data, at)?.takeIf { it.end <= end } ?: break
            result += e
            at = e.end.toInt()
        }
        return result
    }

    private fun element(data: ByteArray, at: Int): Element? {
        val idLength = width(data, at) ?: return null
        if (idLength > 4 || at + idLength > data.size) return null
        var id = 0L
        for (i in 0 until idLength) id = (id shl 8) or (data[at + i].toLong() and 0xFF)
        val sizeAt = at + idLength
        val sizeLength = width(data, sizeAt) ?: return null
        if (sizeAt + sizeLength > data.size) return null
        var size = data[sizeAt].toLong() and ((1L shl (8 - sizeLength)) - 1)
        var unknown = size == (1L shl (8 - sizeLength)) - 1
        for (i in 1 until sizeLength) {
            val b = data[sizeAt + i].toLong() and 0xFF
            if (b != 0xFFL) unknown = false
            size = (size shl 8) or b
        }
        val start = sizeAt + sizeLength
        return Element(id, start, if (unknown) Long.MAX_VALUE else start + size)
    }

    /** Cuántos bytes ocupa el número que empieza en [at] (los ceros de delante del primer 1). */
    private fun width(data: ByteArray, at: Int): Int? {
        if (at < 0 || at >= data.size) return null
        val first = data[at].toInt() and 0xFF
        return if (first == 0) null else Integer.numberOfLeadingZeros(first) - 24 + 1
    }

    private fun unsigned(data: ByteArray, e: Element): Long {
        var value = 0L
        for (i in e.start until e.end.toInt()) value = (value shl 8) or (data[i].toLong() and 0xFF)
        return value
    }

    private fun text(data: ByteArray, e: Element): String =
        String(data, e.start, (e.end - e.start).toInt(), Charsets.UTF_8).trimEnd('\u0000').trim()
}
