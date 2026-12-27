package com.shieldstream.tv.media.mkv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MkvChaptersTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Tamaño siempre en 4 bytes, como hacen muchos programas. */
    private fun el(id: String, body: ByteArray): ByteArray {
        val n = body.size
        return hex(id) + byteArrayOf((0x10 or (n shr 24)).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte()) + body
    }

    private fun num(v: Long) = ByteArray(8) { (v shr (56 - 8 * it)).toByte() }
    private fun display(lang: String, name: String) = el("80", el("85", name.toByteArray()) + el("437C", lang.toByteArray()))
    private fun atom(ms: Long, vararg names: ByteArray, hidden: Boolean = false) =
        el("B6", el("91", num(ms * 1_000_000)) + (if (hidden) el("98", byteArrayOf(1)) else ByteArray(0)) + names.fold(ByteArray(0)) { a, b -> a + b })

    private val chapters = el(
        "1043A770",
        el(
            "45B9",
            atom(0, display("eng", "Opening"), display("spa", "Cabecera")) + atom(5_000, hidden = true) + atom(90_000, display("eng", "Part A")),
        ),
    )

    private fun reader(file: ByteArray) = { position: Long, length: Int ->
        if (position >= file.size) null else file.copyOfRange(position.toInt(), minOf(file.size, position.toInt() + length))
    }

    @Test fun `capitulos lejos del principio, por el indice`() {
        val gap = el("EC", ByteArray(MkvChapters.HEAD_BYTES + 100))
        fun seekHead(position: Long) = el("114D9B74", el("4DBB", el("53AB", hex("1043A770")) + el("53AC", num(position))))
        val at = seekHead(0).size + gap.size
        val file = el("1A45DFA3", ByteArray(4)) + el("18538067", seekHead(at.toLong()) + gap + chapters)
        assertEquals(
            listOf(MediaChapter(0, "Cabecera"), MediaChapter(90_000, "Part A")),
            MkvChapters.find("spa", reader(file)),
        )
        assertEquals("Opening", MkvChapters.find("eng", reader(file)).first().title)
    }

    @Test fun `archivos raros no rompen`() {
        assertTrue(MkvChapters.find("spa", reader(ByteArray(200))).isEmpty())
        assertTrue(MkvChapters.find("spa") { _, _ -> null }.isEmpty())
        val cut = (el("1A45DFA3", ByteArray(4)) + el("18538067", chapters)).copyOf(60)
        assertTrue(MkvChapters.find("spa", reader(cut)).isEmpty())
    }
}
