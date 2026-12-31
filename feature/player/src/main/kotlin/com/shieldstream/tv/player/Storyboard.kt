package com.shieldstream.tv.player

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import com.shieldstream.tv.media.mkv.LenientExtractorsFactory
import com.shieldstream.tv.media.thumbs.KeyframeCue
import com.shieldstream.tv.media.thumbs.KeyframeIndex
import com.shieldstream.tv.media.thumbs.KeyframeReader
import com.shieldstream.tv.media.thumbs.ThumbnailDecoder
import java.io.File
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Las miniaturas de un vídeo en disco (unos 12 kB cada una): al volver a verlo ya están. */
internal class StoryboardStore(root: File, key: String) {
    private val dir = File(root, key)
    private val bad = File(dir, "bad")

    init {
        dir.mkdirs()
        dir.setLastModified(System.currentTimeMillis())
        trim(root)
        // Si la app murió decodificando una, esa no se repite.
        dir.listFiles { file -> file.name.startsWith(BUSY) }.orEmpty().forEach { busy ->
            runCatching { bad.appendText(busy.readText() + "\n") }
            busy.delete()
        }
    }

    /** Los tiempos de las que hay. */
    fun ready(): List<Long> = dir.list().orEmpty().mapNotNull { it.removeSuffix(EXTENSION).toLongOrNull() }

    fun skipped(): List<Long> = runCatching { bad.readLines().mapNotNull { it.trim().toLongOrNull() } }.getOrDefault(emptyList())

    fun read(timeMs: Long): Bitmap? = BitmapFactory.decodeFile(File(dir, "$timeMs$EXTENSION").path)

    fun write(timeMs: Long, bitmap: Bitmap) {
        if (dir.usableSpace < MIN_FREE_BYTES) return
        val temp = File(dir, "$timeMs.tmp")
        runCatching {
            temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            temp.renameTo(File(dir, "$timeMs$EXTENSION"))
        }.onFailure { temp.delete() }
    }

    /** Marca, por hilo, lo que se está decodificando ahora mismo. */
    fun decoding(worker: Int, timeMs: Long) {
        runCatching { File(dir, "$BUSY$worker").writeText(timeMs.toString()) }
    }

    fun decoded(worker: Int) {
        File(dir, "$BUSY$worker").delete()
    }

    private fun trim(root: File) {
        val titles = root.listFiles().orEmpty().filter { it.isDirectory }.sortedByDescending { it.lastModified() }
        var total = 0L
        titles.forEach { title ->
            total += title.listFiles().orEmpty().sumOf { it.length() }
            if (total > MAX_BYTES && title != dir) title.deleteRecursively()
        }
    }

    companion object {
        private const val EXTENSION = ".jpg"
        private const val BUSY = "busy-"
        private const val MAX_BYTES = 150L * 1024 * 1024
        private const val MIN_FREE_BYTES = 200L * 1024 * 1024

        fun root(context: Context) = File(context.cacheDir, "storyboards")

        fun keyOf(id: String): String =
            MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
    }
}

/** De qué vídeo son: [id] no cambia aunque el enlace del debrid caduque y sea otro. */
internal data class StoryboardSource(val uri: Uri, val id: String)

/**
 * Las miniaturas de la barra. Se van haciendo mientras se ve la película, sin prisa y sin estorbarla, y se guardan; al
 * mover la barra casi todas están ya, y las que faltan pasan delante y se hacen varias a la vez. Mientras llega una se
 * enseña la más cercana.
 *
 * No toca el reproductor: lee sus propios trozos del archivo ([KeyframeReader]) y decodifica por CPU ([ThumbnailDecoder]).
 * [want], [progress], [image] y [close], desde el hilo de la interfaz.
 */
@OptIn(UnstableApi::class)
internal class Storyboard(
    private val context: Context,
    private val source: StoryboardSource,
    private val dataSourceFactory: DataSource.Factory,
) {
    private val main = Handler(Looper.getMainLooper())
    private val lock = Object()

    // Con [lock]:
    private var plan: ThumbnailPlan? = null
    private var index: KeyframeIndex? = null
    private var scrubbing = false
    private var healthy = false
    private var stopped = false
    private var released = false
    private var pending: List<Long> = emptyList()
    private var store: StoryboardStore? = null
    private var firstReader: KeyframeReader? = null

    private val readers = Collections.newSetFromMap(ConcurrentHashMap<KeyframeReader, Boolean>())
    private val threads = ArrayList<Thread>()
    private val disk = Executors.newSingleThreadExecutor { Thread(it, "thumbs-disk") }
    private val loading = HashSet<Long>()
    private val memory = object : LruCache<Long, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: Long, value: Bitmap): Int = value.byteCount
    }

    /** Sube cada vez que hay una más que enseñar. */
    var version by mutableIntStateOf(0)
        private set

    /** Este vídeo no da miniaturas: se enseñan solo los minutos. */
    var broken by mutableStateOf(false)
        private set

    private val workers = if (lowMemory()) 1 else SCRUB_WORKERS
    private val metered = runCatching {
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
    }.getOrDefault(false)
    private val local = source.uri.scheme?.startsWith("http", ignoreCase = true) != true

    /** Por dónde va la película y si va sobrada: solo entonces se adelanta trabajo. */
    fun progress(positionMs: Long, healthy: Boolean) = synchronized(lock) {
        this.healthy = healthy && (local || !metered)
        plan?.positionMs = positionMs
        if (threads.isEmpty() && this.healthy) startLocked(1)
        lock.notifyAll()
    }

    /** Los huecos que se están viendo, por orden de prisa. */
    fun want(times: List<Long>) = synchronized(lock) {
        scrubbing = true
        plan?.wanted = times
        pending = times
        startLocked(workers)
        lock.notifyAll()
    }

    fun scrubEnded() = synchronized(lock) {
        scrubbing = false
        plan?.wanted = emptyList()
        pending = emptyList()
    }

    /** Una miniatura para enseñar ya: [exact] si es la de ese momento y no la más cercana mientras llega. */
    class Shown(val bitmap: Bitmap, val exact: Boolean)

    /** La de [timeMs] o, si aún no está, la más cercana que no se aleje más de [toleranceMs]. */
    fun image(timeMs: Long, toleranceMs: Long): Shown? {
        val (own, near) = synchronized(lock) {
            val plan = plan ?: return null
            // La suya puede caer algo lejos si el vídeo tiene pocos fotogramas clave.
            val time = index?.nearest(timeMs)?.let { it.timeUs / 1_000 } ?: timeMs
            plan.closestReady(time, 0) to plan.closestReady(timeMs, toleranceMs)
        }
        if (own != null) memory.get(own)?.let { return Shown(it, exact = true) } ?: load(own)
        if (near == null || near == own) return null
        return memory.get(near)?.let { Shown(it, exact = false) } ?: null.also { load(near) }
    }

    private fun load(timeMs: Long) {
        if (!loading.add(timeMs) || disk.isShutdown) return
        disk.execute {
            val bitmap = synchronized(lock) { store }?.read(timeMs)
            main.post {
                loading -= timeMs
                if (bitmap != null) {
                    memory.put(timeMs, bitmap)
                    version++
                }
            }
        }
    }

    fun close() {
        synchronized(lock) {
            if (released) return
            released = true
            stopped = true
            lock.notifyAll()
        }
        readers.forEach { it.cancel() }
        disk.shutdown()
        main.removeCallbacksAndMessages(null)
    }

    private fun startLocked(count: Int) {
        if (stopped) return
        while (threads.size < count) {
            val number = threads.size
            threads += Thread({ work(number) }, "thumbs-$number").apply { start() }
        }
    }

    // ---------------------------------------------------------------- hilos de trabajo

    private fun work(number: Int) {
        var reader: KeyframeReader? = null
        var decoder: ThumbnailDecoder? = null
        var decoderThreads = 0
        var idleSince = SystemClock.elapsedRealtime()
        try {
            while (true) {
                if (synchronized(lock) { stopped }) return
                val opened = openIndex() ?: return
                val job = nextJob(number, idleSince)
                if (job == null) {
                    // Sin nada que hacer un rato: se devuelve la memoria (en 4K, unos 60 MB cada uno).
                    decoder?.release()
                    decoder = null
                    synchronized(lock) { if (!stopped && !hasWork(number)) lock.wait() }
                    idleSince = SystemClock.elapsedRealtime()
                    continue
                }
                val current = reader ?: (if (number == 0) opened.reader else opened.reader.fork()).also {
                    readers += it
                    reader = it
                    it.open()
                }
                val threadsNeeded = if (job.urgent) URGENT_THREADS else 1
                if (decoder != null && decoderThreads != threadsNeeded) {
                    decoder?.release()
                    decoder = null
                }
                val startedAt = SystemClock.elapsedRealtime()
                val open = decoder ?: ThumbnailDecoder.open(opened.index.format, threadsNeeded)?.also {
                    decoder = it
                    decoderThreads = threadsNeeded
                }
                if (open == null) {
                    giveUp("no se pudo abrir el decodificador")
                    return
                }
                Process.setThreadPriority(if (job.urgent) Process.THREAD_PRIORITY_DEFAULT else BACKGROUND_PRIORITY)
                val before = current.bytesRead
                val outcome = runCatching { current.read(job.cue) }
                val readAt = SystemClock.elapsedRealtime()
                val frame = outcome.getOrNull()
                val error = outcome.exceptionOrNull()
                if (synchronized(lock) { stopped }) return
                if (error != null) {
                    Log.w(TAG, "Lectura en ${job.timeMs} ms: ${error.javaClass.simpleName} ${error.message?.take(80)}")
                    if (failed(job, network = error !is InterruptedIOException)) return
                    continue
                }
                val bitmap = frame?.let {
                    store?.decoding(number, job.timeMs)
                    open.decode(it).also { store?.decoded(number) }
                }
                val endedAt = SystemClock.elapsedRealtime()
                if (bitmap == null) {
                    Log.w(TAG, "Sin imagen en ${job.timeMs} ms (${frame?.size ?: 0} bytes)")
                    if (failed(job, network = false)) return
                    continue
                }
                store?.write(job.timeMs, bitmap)
                val count = synchronized(lock) {
                    failures = 0
                    plan?.done(job.timeMs)
                    plan?.readyCount ?: 0
                }
                main.post {
                    memory.put(job.timeMs, bitmap)
                    version++
                }
                if (job.urgent || count % 20 == 0) {
                    Log.i(
                        TAG,
                        "$count listas; ${job.timeMs} ms: leer ${readAt - startedAt} ms (${(current.bytesRead - before) / 1024} kB, " +
                            "imagen ${frame.size / 1024} kB), decodificar ${endedAt - readAt} ms${if (job.urgent) " [barra]" else ""}",
                    )
                }
                // Como mucho la mitad del tiempo, para no quitarle procesador ni conexión a la película.
                if (!job.urgent) rest(maxOf(MIN_REST_MS, endedAt - startedAt))
                idleSince = SystemClock.elapsedRealtime()
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: Throwable) {
            if (!synchronized(lock) { stopped }) giveUp("${e.javaClass.simpleName}: ${e.message}")
        } finally {
            decoder?.release()
            reader?.let { readers -= it; runCatching { it.release() } }
        }
    }

    private class Opened(val index: KeyframeIndex, val reader: KeyframeReader)

    private class Job(val cue: KeyframeCue, val urgent: Boolean) {
        val timeMs: Long get() = cue.timeUs / 1_000
    }

    private var opening = false
    private var failures = 0

    /** El primer hilo lee la cabecera; los demás esperan a que la tenga. */
    private fun openIndex(): Opened? {
        synchronized(lock) {
            while (index == null && opening && !stopped) lock.wait()
            if (stopped) return null
            index?.let { return Opened(it, checkNotNull(firstReader)) }
            opening = true
        }
        val startedAt = SystemClock.elapsedRealtime()
        val opened = StoryboardStore(StoryboardStore.root(context), StoryboardStore.keyOf(source.id))
        val reader = KeyframeReader(source.uri, dataSourceFactory, LenientExtractorsFactory())
        readers += reader
        val index = try {
            reader.open()?.takeIf { ThumbnailDecoder.supports(it.format) }
        } catch (e: Exception) {
            if (synchronized(lock) { stopped }) return null
            Log.w(TAG, "Cabecera: ${e.javaClass.simpleName} ${e.message?.take(80)}")
            null
        }
        if (index == null) {
            giveUp("vídeo sin índice o de un tipo que no se decodifica")
            return null
        }
        val plan = ThumbnailPlan(index.durationMs) { index.nearest(it).timeUs / 1_000 }
        opened.ready().forEach(plan::done)
        opened.skipped().forEach(plan::failed)
        Log.i(
            TAG,
            "Índice en ${SystemClock.elapsedRealtime() - startedAt} ms (${reader.bytesRead / 1024} kB): ${index.format.sampleMimeType} " +
                "${index.format.codecs} ${index.format.width}x${index.format.height}, ${plan.readyCount} guardadas",
        )
        synchronized(lock) {
            store = opened
            this.index = index
            firstReader = reader
            this.plan = plan.also { it.wanted = pending }
            opening = false
            lock.notifyAll()
        }
        main.post { version++ }
        return Opened(index, reader)
    }

    private fun hasWork(number: Int): Boolean = scrubbing || (number == 0 && healthy)

    /** El siguiente trabajo, esperando si hace falta; null si lleva [IDLE_RELEASE_MS] sin nada. */
    private fun nextJob(number: Int, idleSince: Long): Job? = synchronized(lock) {
        while (!stopped) {
            val plan = plan ?: return null
            val index = index ?: return null
            val urgent = if (scrubbing) plan.nextWanted() else null
            val time = urgent ?: if (number == 0 && healthy) plan.nextInBackground() else null
            if (time != null) return Job(index.nearest(time), urgent != null)
            val left = IDLE_RELEASE_MS - (SystemClock.elapsedRealtime() - idleSince)
            if (left <= 0) return null
            lock.wait(left)
        }
        null
    }

    /** Espera entre dos del fondo, salvo que se empiece a buscar. */
    private fun rest(ms: Long) = synchronized(lock) {
        val until = SystemClock.elapsedRealtime() + ms
        while (!stopped && !scrubbing) {
            val left = until - SystemClock.elapsedRealtime()
            if (left <= 0) break
            lock.wait(left)
        }
    }

    /** True si ya no merece la pena seguir. */
    private fun failed(job: Job, network: Boolean): Boolean {
        val total = synchronized(lock) {
            // Si ha sido la conexión se puede repetir más tarde; si no, ese fotograma no sale.
            if (network) plan?.dropped(job.timeMs) else plan?.failed(job.timeMs)
            ++failures
        }
        if (total >= MAX_FAILURES) {
            giveUp("$total fallos seguidos")
            return true
        }
        // Si el servidor falla se le deja respirar, cada vez más.
        if (network) SystemClock.sleep(NETWORK_RETRY_MS shl minOf(total, 5))
        return false
    }

    private fun giveUp(reason: String) {
        Log.w(TAG, "Sin miniaturas para este vídeo: $reason")
        synchronized(lock) {
            opening = false
            // Las que ya hay se siguen viendo.
            stopped = true
            lock.notifyAll()
        }
        main.post { broken = true }
    }

    private fun lowMemory(): Boolean {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return manager.isLowRamDevice || info.totalMem < LOW_MEMORY_BYTES
    }

    private companion object {
        const val TAG = "Miniaturas"
        const val MEMORY_BYTES = 24 * 1024 * 1024
        const val SCRUB_WORKERS = 3
        const val URGENT_THREADS = 2
        const val BACKGROUND_PRIORITY = 8
        const val MIN_REST_MS = 250L
        const val IDLE_RELEASE_MS = 8_000L
        const val NETWORK_RETRY_MS = 1_000L
        const val MAX_FAILURES = 8
        const val LOW_MEMORY_BYTES = 2_300L * 1024 * 1024
    }
}
