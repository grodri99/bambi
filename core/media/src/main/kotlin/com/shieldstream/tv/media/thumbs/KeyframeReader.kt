package com.shieldstream.tv.media.thumbs

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import com.shieldstream.tv.media.mkv.KeyframeCues
import com.shieldstream.tv.media.mkv.LenientMatroskaExtractor
import com.shieldstream.tv.media.mkv.SharedCues
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer

/**
 * Un punto del índice del vídeo: el fotograma clave de [timeUs] está a partir del byte [position]. En un MKV, eso es el
 * principio de su clúster, y [blockOffset] (si no es -1) lo que hay que saltarse dentro para dar con él.
 */
data class KeyframeCue(val timeUs: Long, val position: Long, val blockOffset: Long = -1)

/** Un fotograma clave sin decodificar. Los datos valen hasta la siguiente lectura. */
class Keyframe(val data: ByteBuffer, val size: Int)

/** Lo que se sabe del vídeo tras leer su cabecera. */
@OptIn(UnstableApi::class)
class KeyframeIndex(val format: Format, private val seekMap: SeekMap) {
    val durationMs: Long get() = if (seekMap.durationUs == C.TIME_UNSET) 0L else seekMap.durationUs / 1_000

    /** El fotograma clave más cercano a [timeMs]. */
    fun nearest(timeMs: Long): KeyframeCue {
        val timeUs = timeMs * 1_000
        val cues = (seekMap as? KeyframeCues)?.video.orEmpty()
        if (cues.isNotEmpty()) {
            val found = cues.binarySearchBy(timeUs) { it.timeUs }
            val cue = if (found >= 0) {
                cues[found]
            } else {
                val after = cues.getOrNull(-found - 1)
                val before = cues.getOrNull(-found - 2)
                if (before == null || (after != null && after.timeUs - timeUs < timeUs - before.timeUs)) checkNotNull(after) else before
            }
            return KeyframeCue(cue.timeUs, cue.clusterPosition, cue.blockOffset)
        }
        val points = seekMap.getSeekPoints(timeUs)
        val point = if (points.second.timeUs - timeUs < timeUs - points.first.timeUs) points.second else points.first
        return KeyframeCue(point.timeUs, point.position)
    }
}

/** Las lecturas de la cabecera, para que los demás lectores del mismo vídeo no la vuelvan a pedir. */
internal class HeaderCache {
    private class Segment(val start: Long) {
        val bytes = ByteArrayOutputStream()
    }

    private val segments = ArrayList<Segment>()
    private var size = 0L

    /** Lo que mide el archivo entero, en cuanto lo diga el servidor. */
    @Volatile
    var total = C.LENGTH_UNSET.toLong()

    /** Lo que suele ocupar un fotograma clave de este vídeo: cuánto pedir de una vez. */
    @Volatile
    var averageSize = 0
        private set

    fun learn(size: Int) {
        averageSize = if (averageSize == 0) size else (averageSize * 3 + size) / 4
    }

    @Synchronized
    fun record(position: Long, buffer: ByteArray, offset: Int, length: Int) {
        if (size + length > MAX_BYTES) return
        val segment = segments.lastOrNull()?.takeIf { it.start + it.bytes.size() == position } ?: Segment(position).also { segments += it }
        segment.bytes.write(buffer, offset, length)
        size += length
    }

    /** Lo guardado a partir de [position], o null. */
    @Synchronized
    fun from(position: Long): ByteArray? = segments.firstOrNull { position >= it.start && position < it.start + it.bytes.size() }
        ?.let { it.bytes.toByteArray().copyOfRange((position - it.start).toInt(), it.bytes.size()) }

    private companion object {
        const val MAX_BYTES = 24L * 1024 * 1024
    }
}

/**
 * Saca fotogramas clave sueltos de un vídeo, leyendo solo sus bytes: el índice del archivo dice dónde empieza cada uno.
 * Buscar con un reproductor entero, como se hacía antes, descargaba y decodificaba también lo que va detrás.
 *
 * Todo bloquea: va en su propio hilo. [cancel] se puede llamar desde cualquiera.
 */
@OptIn(UnstableApi::class)
class KeyframeReader internal constructor(
    private val uri: Uri,
    dataSourceFactory: DataSource.Factory,
    private val extractorsFactory: ExtractorsFactory,
    private val header: HeaderCache,
) {
    constructor(uri: Uri, dataSourceFactory: DataSource.Factory, extractorsFactory: ExtractorsFactory) :
        this(uri, dataSourceFactory, extractorsFactory, HeaderCache())

    private val factory = dataSourceFactory
    private val source = RangeDataSource(dataSourceFactory.createDataSource())
    private val output = KeyframeOutput()
    private var extractor: Extractor? = null
    private var index: KeyframeIndex? = null
    private val holder = PositionHolder()

    /** Bytes pedidos en total, para los registros. */
    val bytesRead: Long get() = source.bytesRead

    /** Otro lector del mismo vídeo para trabajar en paralelo; la cabecera ya está leída. */
    fun fork(): KeyframeReader = KeyframeReader(uri, factory, extractorsFactory, header)

    fun cancel() {
        source.cancelled = true
    }

    /** Lee la cabecera y el índice. Null si el vídeo no se puede recorrer o no es de un tipo conocido. */
    fun open(): KeyframeIndex? {
        index?.let { return it }
        source.header = header
        var input = openAt(0)
        val found = extractorsFactory.createExtractors(uri, source.responseHeaders).firstOrNull { candidate ->
            val matches = try {
                candidate.sniff(input)
            } catch (_: EOFException) {
                false
            } finally {
                input.resetPeekPosition()
            }
            if (!matches) candidate.release()
            matches
        } ?: return null
        extractor = found
        found.init(output)
        if (found is LenientMatroskaExtractor) {
            SharedCues.get(uri)?.let {
                found.skipCues()
                output.seekMap(it)
            }
        }
        while (!output.ready) {
            when (found.read(input, holder)) {
                Extractor.RESULT_END_OF_INPUT -> break
                Extractor.RESULT_SEEK -> input = openAt(holder.position)
                else -> if (source.bytesRead > MAX_HEADER_BYTES) break
            }
        }
        source.header = null
        source.close()
        val map = output.seekMap ?: return null
        val format = output.format ?: return null
        if (!map.isSeekable) return null
        return KeyframeIndex(format, map).also { index = it }
    }

    /** El fotograma clave de [cue], o null si ahí no hay ninguno entero. */
    fun read(cue: KeyframeCue): Keyframe? {
        val extractor = extractor ?: return null
        source.expect(header.averageSize)
        output.start()
        var input = openAtBlock(cue) ?: openAt(cue.position).also { extractor.seek(cue.position, cue.timeUs) }
        val limit = source.bytesRead + MAX_KEYFRAME_BYTES
        try {
            while (output.frame == null && source.bytesRead < limit) {
                when (extractor.read(input, holder)) {
                    Extractor.RESULT_END_OF_INPUT -> break
                    Extractor.RESULT_SEEK -> input = openAt(holder.position)
                }
            }
        } finally {
            source.close()
        }
        return output.frame?.also { header.learn(it.size) }
    }

    /**
     * Con el clúster a medio empezar: delante del fotograma puede haber varios megas de audio y de los fotogramas de
     * antes. El índice cuenta desde el final de la cabecera del clúster, que ocupa de 5 a 12 bytes: se busca el bloque en
     * ese margen. Null si no se encuentra o si hay tan poco delante que no compensa.
     */
    private fun openAtBlock(cue: KeyframeCue): DefaultExtractorInput? {
        val matroska = extractor as? LenientMatroskaExtractor ?: return null
        if (cue.blockOffset < MIN_SKIP_BYTES) return null
        val from = cue.position + MIN_CLUSTER_HEADER + cue.blockOffset
        val input = openAt(from)
        val bytes = ByteArray(BLOCK_SEARCH_BYTES)
        if (!input.peekFully(bytes, 0, bytes.size, true)) return null
        input.resetPeekPosition()
        val start = (0..MAX_CLUSTER_HEADER - MIN_CLUSTER_HEADER).firstOrNull { isBlock(bytes, it) } ?: return null
        input.skipFully(start)
        matroska.seekToBlock(from + start, cue.timeUs)
        return input
    }

    fun release() {
        source.close()
        extractor?.release()
        extractor = null
    }

    private fun openAt(position: Long): DefaultExtractorInput {
        source.close()
        val length = source.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
        return DefaultExtractorInput(source, position, if (length == C.LENGTH_UNSET.toLong()) length else position + length)
    }

    internal companion object {
        /** Aquí empieza un SimpleBlock marcado como fotograma clave, o un BlockGroup con su Block dentro. */
        fun isBlock(bytes: ByteArray, at: Int): Boolean {
            fun byte(i: Int) = bytes[i].toInt() and 0xFF
            fun vintLength(i: Int) = Integer.numberOfLeadingZeros(byte(i)) - 24 + 1
            val id = byte(at)
            if (id != SIMPLE_BLOCK && id != BLOCK_GROUP) return false
            val sizeLength = vintLength(at + 1)
            if (sizeLength > 8) return false
            val content = at + 1 + sizeLength
            if (id == BLOCK_GROUP) return byte(content) == BLOCK
            val trackLength = vintLength(content)
            return trackLength <= 2 && byte(content + trackLength + 2) and KEYFRAME_FLAG != 0
        }

        private const val SIMPLE_BLOCK = 0xA3
        private const val BLOCK_GROUP = 0xA0
        private const val BLOCK = 0xA1
        private const val KEYFRAME_FLAG = 0x80
        private const val MIN_CLUSTER_HEADER = 5
        private const val MAX_CLUSTER_HEADER = 12
        private const val BLOCK_SEARCH_BYTES = 32
        private const val MIN_SKIP_BYTES = 128L * 1024

        /** Un MP4 larguísimo lleva unos cuantos megas de índice. */
        private const val MAX_HEADER_BYTES = 48L * 1024 * 1024
        private const val MAX_KEYFRAME_BYTES = 32L * 1024 * 1024
    }
}

/** Se queda con la pista de vídeo y tira lo demás. */
@OptIn(UnstableApi::class)
private class KeyframeOutput : ExtractorOutput {
    var seekMap: SeekMap? = null
        private set
    private var tracksEnded = false
    private var video: VideoTrack? = null
    private val tracks = HashMap<Int, TrackOutput>()

    val format: Format? get() = video?.format

    /** Sin esperar a las demás pistas: alguna de audio no se sabe cómo es hasta leer varios megas de película. */
    val ready: Boolean get() = seekMap != null && (video?.format != null || (tracksEnded && video == null))
    val frame: Keyframe? get() = video?.frame

    fun start() {
        video?.start()
    }

    // El extractor vuelve a pedir las mismas pistas después de buscar.
    override fun track(id: Int, type: Int): TrackOutput = tracks.getOrPut(id) {
        if (type == C.TRACK_TYPE_VIDEO && video == null) VideoTrack().also { video = it } else SkipTrack()
    }

    override fun endTracks() {
        tracksEnded = true
    }

    override fun seekMap(seekMap: SeekMap) {
        this.seekMap = seekMap
    }
}

@OptIn(UnstableApi::class)
private class SkipTrack : TrackOutput {
    private val scratch = ByteArray(16 * 1024)

    override fun format(format: Format) = Unit

    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
        val read = input.read(scratch, 0, minOf(length, scratch.size))
        if (read == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw EOFException()
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) = Unit
}

@OptIn(UnstableApi::class)
private class VideoTrack : TrackOutput {
    var format: Format? = null
        private set
    var frame: Keyframe? = null
        private set
    private val scratch = ByteArray(32 * 1024)
    private var data: ByteBuffer = ByteBuffer.allocateDirect(1024 * 1024)

    fun start() {
        frame = null
        data.clear()
    }

    override fun format(format: Format) {
        this.format = format
    }

    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
        val read = input.read(scratch, 0, minOf(length, scratch.size))
        if (read == C.RESULT_END_OF_INPUT) {
            if (allowEndOfInput) return read
            throw EOFException()
        }
        append(read) { put(scratch, 0, read) }
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        append(length) { put(data.data, data.position, length) }
        data.skipBytes(length)
    }

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
        if (frame != null) return
        val end = data.position() - offset
        val start = end - size
        if (start >= 0 && size > 0 && flags and C.BUFFER_FLAG_KEY_FRAME != 0 && flags and C.BUFFER_FLAG_ENCRYPTED == 0) {
            reserve(ThumbnailDecoder.PADDING)
            val sample = data.duplicate().apply { position(start); limit(data.capacity()) }.slice()
            frame = Keyframe(sample, size)
            return
        }
        // Lo que ya haya llegado del siguiente, al principio.
        val rest = ByteArray(maxOf(offset, 0))
        if (rest.isNotEmpty()) data.duplicate().apply { position(end); get(rest) }
        data.clear()
        data.put(rest)
    }

    private inline fun append(count: Int, write: ByteBuffer.() -> Unit) {
        // Con el fotograma ya entero, lo que llegue detrás no interesa (y no puede moverlo de sitio).
        if (frame != null) return
        reserve(count)
        data.write()
    }

    private fun reserve(count: Int) {
        if (data.remaining() >= count) return
        val bigger = ByteBuffer.allocateDirect(maxOf(data.capacity() * 2, data.position() + count))
        data.flip()
        bigger.put(data)
        data = bigger
    }
}

/**
 * Pide el archivo por trozos del tamaño que se espera necesitar. Pedirlo «hasta el final» y colgar al tener el fotograma
 * obliga a abrir otra conexión para cada uno, y el servidor ya ha mandado de más.
 */
@OptIn(UnstableApi::class)
internal class RangeDataSource(private val upstream: DataSource) : DataSource {
    /** Mientras se lee la cabecera: guarda lo leído y sirve lo que ya se leyó. */
    var header: HeaderCache? = null

    @Volatile
    var cancelled = false

    @Volatile
    var bytesRead = 0L
        private set

    private var uri: Uri? = null
    private var position = 0L
    private var total = C.LENGTH_UNSET.toLong()
    private var firstChunk = DEFAULT_CHUNK

    // Si hace falta seguir leyendo se piden cada vez más de golpe: cada petición son décimas de segundo de espera.
    private var nextChunk = NEXT_CHUNK
    private var remaining = 0L
    private var opened = false
    private var remote = false
    private var cached: ByteArray? = null
    private var cachedAt = 0
    private var headers: Map<String, List<String>> = emptyMap()

    fun expect(averageSize: Int) {
        firstChunk = if (averageSize <= 0) DEFAULT_CHUNK else (averageSize * 3L / 2 + 64 * 1024).coerceIn(MIN_CHUNK, MAX_CHUNK)
    }

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        remote = dataSpec.uri.scheme.equals("http", true) || dataSpec.uri.scheme.equals("https", true)
        position = dataSpec.position
        nextChunk = NEXT_CHUNK
        if (total == C.LENGTH_UNSET.toLong()) header?.let { total = it.total }
        if (!useCached()) openChunk(firstChunk)
        return if (total == C.LENGTH_UNSET.toLong()) total else total - dataSpec.position
    }

    private fun useCached(): Boolean {
        // Sin saber cuánto mide el archivo el extractor no puede buscar el índice, que suele ir al final.
        if (total == C.LENGTH_UNSET.toLong() && remote) return false
        cached = header?.from(position) ?: return false
        cachedAt = 0
        return true
    }

    private fun openNextChunk() {
        openChunk(nextChunk)
        nextChunk = minOf(nextChunk * 2, MAX_CHUNK)
    }

    private fun openChunk(length: Long) {
        if (cancelled) throw InterruptedIOException()
        closeUpstream()
        val spec = DataSpec.Builder().setUri(checkNotNull(uri)).setPosition(position)
        if (remote) spec.setLength(length)
        val resolved = upstream.open(spec.build())
        opened = true
        headers = upstream.responseHeaders
        if (remote) {
            totalOf(headers)?.let { total = it; header?.total = it }
            remaining = if (resolved == C.LENGTH_UNSET.toLong()) length else resolved
        } else {
            if (resolved != C.LENGTH_UNSET.toLong()) total = position + resolved
            remaining = Long.MAX_VALUE
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (cancelled) throw InterruptedIOException()
        cached?.let { bytes ->
            if (cachedAt < bytes.size) {
                val count = minOf(length, bytes.size - cachedAt)
                bytes.copyInto(buffer, offset, cachedAt, cachedAt + count)
                cachedAt += count
                position += count
                return count
            }
            cached = null
            if (atEnd()) return C.RESULT_END_OF_INPUT
            openNextChunk()
        }
        if (remaining == 0L) {
            if (atEnd()) return C.RESULT_END_OF_INPUT
            openNextChunk()
        }
        var read = upstream.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (read == C.RESULT_END_OF_INPUT) {
            // El último trozo se queda corto; si no era el último, el servidor ha cortado.
            if (!remote || atEnd() || total == C.LENGTH_UNSET.toLong()) return read
            openNextChunk()
            read = upstream.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
            if (read == C.RESULT_END_OF_INPUT) throw IOException("Sin datos en $position")
        }
        header?.record(position, buffer, offset, read)
        position += read
        if (remote) remaining -= read
        bytesRead += read
        return read
    }

    private fun atEnd() = total != C.LENGTH_UNSET.toLong() && position >= total

    override fun close() {
        // Se termina el trozo: así la misma conexión sirve para el siguiente y no se le abren cientos al servidor.
        if (opened && remote && !cancelled && remaining in 1..DRAIN_BYTES) {
            runCatching {
                val trash = ByteArray(16 * 1024)
                while (remaining > 0) {
                    val read = upstream.read(trash, 0, minOf(trash.size.toLong(), remaining).toInt())
                    if (read <= 0) break
                    remaining -= read
                }
            }
        }
        cached = null
        closeUpstream()
    }

    private fun closeUpstream() {
        if (opened) runCatching { upstream.close() }
        opened = false
        remaining = 0
    }

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = headers

    override fun addTransferListener(transferListener: TransferListener) = Unit

    companion object {
        private const val MIN_CHUNK = 192L * 1024
        private const val MAX_CHUNK = 4L * 1024 * 1024
        private const val DEFAULT_CHUNK = 768L * 1024
        private const val NEXT_CHUNK = 1024L * 1024
        private const val DRAIN_BYTES = 768L * 1024

        /** «bytes 0-99/12345» → 12345. */
        internal fun totalOf(headers: Map<String, List<String>>): Long? =
            headers.entries.firstOrNull { it.key?.equals("Content-Range", ignoreCase = true) == true }
                ?.value?.firstOrNull()?.substringAfterLast('/', "")?.trim()?.toLongOrNull()
    }
}
