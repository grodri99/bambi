package com.shieldstream.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OpenSubtitlesHashTest {
    @Test
    fun `hash is the size plus the little endian words of both ends`() {
        val head = ByteBuffer.allocate(OpenSubtitlesHash.CHUNK).order(ByteOrder.LITTLE_ENDIAN).apply { putLong(0, 1L); putLong(8, 2L) }.array()
        val tail = ByteBuffer.allocate(OpenSubtitlesHash.CHUNK).order(ByteOrder.LITTLE_ENDIAN).apply { putLong(0, -1L) }.array()
        // 1000 + 1 + 2 − 1 = 1002, y el desbordamiento de 64 bits da la vuelta como en el algoritmo original.
        assertEquals("%016x".format(1002L), OpenSubtitlesHash.of(1000L, head, tail))
        assertEquals("0000000000000000", OpenSubtitlesHash.of(1L, head, ByteBuffer.allocate(OpenSubtitlesHash.CHUNK).order(ByteOrder.LITTLE_ENDIAN).apply { putLong(0, -4L) }.array()))
    }
}
