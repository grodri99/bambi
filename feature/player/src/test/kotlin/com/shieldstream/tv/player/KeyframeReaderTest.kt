package com.shieldstream.tv.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.shieldstream.tv.media.mkv.LenientExtractorsFactory
import com.shieldstream.tv.media.thumbs.KeyframeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Cuarenta segundos con un fotograma clave cada cuatro. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class KeyframeReaderTest {

    /** Un servidor con rangos, como el de un debrid; apunta lo que se le pide. */
    private class Server(name: String) : DataSource.Factory {
        val file: ByteArray = checkNotNull(javaClass.classLoader!!.getResourceAsStream("thumbs/$name")).readBytes()
        val requests = mutableListOf<LongRange>()

        override fun createDataSource(): DataSource = object : DataSource {
            private var position = 0
            private var end = 0
            private var uri: Uri? = null

            override fun addTransferListener(transferListener: TransferListener) = Unit

            override fun open(dataSpec: DataSpec): Long {
                uri = dataSpec.uri
                position = dataSpec.position.toInt()
                end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) file.size else minOf(file.size, position + dataSpec.length.toInt())
                requests += position.toLong() until end.toLong()
                return (end - position).toLong()
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (position >= end) return C.RESULT_END_OF_INPUT
                val count = minOf(length, end - position)
                file.copyInto(buffer, offset, position, position + count)
                position += count
                return count
            }

            override fun getUri(): Uri? = uri

            override fun getResponseHeaders() = mapOf("Content-Range" to listOf("bytes 0-1/${file.size}"))

            override fun close() = Unit
        }
    }

    private fun reader(server: Server) = KeyframeReader(Uri.parse("https://example.com/${server.hashCode()}"), server, LenientExtractorsFactory())

    private fun check(name: String) {
        val server = Server(name)
        val reader = reader(server)
        val index = checkNotNull(reader.open())
        assertEquals(40_000.0, index.durationMs.toDouble(), 200.0)
        assertEquals("video/avc", index.format.sampleMimeType)
        // El más cercano, por detrás o por delante.
        assertEquals(8_000.0, index.nearest(9_000L).timeUs / 1_000.0, 50.0)
        assertEquals(12_000.0, index.nearest(11_000L).timeUs / 1_000.0, 50.0)
        val sizes = listOf(0L, 20_000L, 8_000L, 36_000L).map { time ->
            val frame = checkNotNull(reader.read(index.nearest(time))) { "$name $time" }
            assertStartsWithSlice(frame.data, "$name $time")
            frame.size
        }
        assertTrue("$sizes", sizes.all { it > 500 })
    }

    private fun assertStartsWithSlice(data: java.nio.ByteBuffer, message: String) {
        // El extractor pasa a códigos de inicio lo que en el archivo son longitudes.
        assertEquals(message, listOf(0, 0, 0, 1), List(4) { data.get(it).toInt() })
    }

    @Test
    fun `finds the keyframes of an mkv`() = check("clip.mkv")

    /** Un remux: un solo clúster de varios megas con subtítulos, que también salen en el índice. */
    @Test
    fun `goes straight to a keyframe in the middle of its cluster`() {
        val server = Server("remux.mkv")
        val reader = reader(server)
        val index = checkNotNull(reader.open())
        // En 14 s hay un punto del índice, pero es de los subtítulos.
        val cue = index.nearest(13_900L)
        assertEquals(12_000L, cue.timeUs / 1_000)
        assertTrue("$cue", cue.blockOffset > 128 * 1024)
        server.requests.clear()
        val frame = checkNotNull(reader.read(cue))
        assertStartsWithSlice(frame.data, "remux")
        assertTrue("${server.requests}", server.requests.all { it.first >= cue.position + cue.blockOffset })
    }

    /** El reproductor ya ha leído el índice de ese mismo vídeo: solo hacen falta las pistas. */
    @Test
    fun `an index that was already read is not asked for again`() {
        val server = Server("clip.mkv")
        val uri = Uri.parse("https://example.com/shared")
        val first = checkNotNull(KeyframeReader(uri, server, LenientExtractorsFactory()).open())
        val reader = KeyframeReader(uri, server, LenientExtractorsFactory())
        val index = checkNotNull(reader.open())
        assertEquals("video/avc", index.format.sampleMimeType)
        assertEquals(first.nearest(20_000L), index.nearest(20_000L))
        assertTrue("${reader.bytesRead}", reader.bytesRead < 8 * 1024)
        assertStartsWithSlice(checkNotNull(reader.read(index.nearest(20_000L))).data, "shared")
        assertStartsWithSlice(checkNotNull(reader.read(index.nearest(0L))).data, "shared")
    }

    @Test
    fun `finds the keyframes of an mp4`() = check("clip.mp4")

    @Test
    fun `a second reader does not ask for the header again`() {
        val server = Server("clip.mkv")
        val first = reader(server)
        val index = checkNotNull(first.open())
        val second = first.fork()
        server.requests.clear()
        assertNotNull(second.open())
        assertTrue("${server.requests}", server.requests.isEmpty())
        assertNotNull(second.read(index.nearest(20_000L)))
    }

    @Test
    fun `cancelling stops the reading`() {
        val reader = reader(Server("clip.mkv"))
        val index = checkNotNull(reader.open())
        reader.cancel()
        assertTrue(runCatching { reader.read(index.nearest(20_000L)) }.isFailure)
    }

    @Test
    fun `something that is not a video gives nothing`() {
        val junk = object : DataSource.Factory by Server("clip.mkv") {
            override fun createDataSource(): DataSource = androidx.media3.datasource.ByteArrayDataSource(ByteArray(4_000) { it.toByte() })
        }
        assertNull(KeyframeReader(Uri.parse("https://example.com/v"), junk, LenientExtractorsFactory()).open())
    }
}
