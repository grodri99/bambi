package com.shieldstream.tv.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Huella de OpenSubtitles de un archivo: identifica la release exacta, así que sus subtítulos van a tiempo. */
data class VideoHash(val hash: String, val size: Long)

@OptIn(UnstableApi::class)
internal object OpenSubtitlesHash {
    const val CHUNK = 64 * 1024

    /** Tamaño + suma (64 bits, little-endian) de los primeros y los últimos 64 KB. */
    fun of(size: Long, head: ByteArray, tail: ByteArray): String {
        var hash = size
        for (chunk in listOf(head, tail)) {
            val buffer = ByteBuffer.wrap(chunk, 0, chunk.size / 8 * 8).order(ByteOrder.LITTLE_ENDIAN)
            while (buffer.remaining() >= 8) hash += buffer.long
        }
        return "%016x".format(hash)
    }

    /** Lee solo 128 KB del vídeo (principio y final) con la misma conexión que el reproductor. */
    suspend fun read(factory: DataSource.Factory, url: String): VideoHash? = withTimeoutOrNull(TIMEOUT_MS) {
        withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(url)
                val first = factory.createDataSource()
                val (size, head) = try {
                    val length = first.open(DataSpec(uri))
                    length to readFully(first, CHUNK)
                } finally {
                    first.close()
                }
                if (size == C.LENGTH_UNSET.toLong() || size < 2L * CHUNK || head == null) return@runCatching null
                val last = factory.createDataSource()
                val tail = try {
                    last.open(DataSpec.Builder().setUri(uri).setPosition(size - CHUNK).setLength(CHUNK.toLong()).build())
                    readFully(last, CHUNK)
                } finally {
                    last.close()
                }
                tail?.let { VideoHash(of(size, head, it), size) }
            }.getOrNull()
        }
    }

    private fun readFully(source: DataSource, count: Int): ByteArray? {
        val out = ByteArray(count)
        var filled = 0
        while (filled < count) {
            val read = source.read(out, filled, count - filled)
            if (read == C.RESULT_END_OF_INPUT) return null
            filled += read
        }
        return out
    }

    private const val TIMEOUT_MS = 8_000L
}
