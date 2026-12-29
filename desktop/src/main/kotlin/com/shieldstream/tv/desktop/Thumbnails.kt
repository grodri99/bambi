package com.shieldstream.tv.desktop

import com.shieldstream.tv.player.THUMB_SLOT_MS
import com.shieldstream.tv.player.ThumbnailPlan
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Las miniaturas de un vídeo en disco (unos 15 kB cada una): al volver a verlo ya están. */
internal class ThumbStore(root: File, key: String) {
    private val dir = File(root, key)

    init {
        dir.mkdirs()
        dir.setLastModified(System.currentTimeMillis())
        var total = 0L
        root.listFiles().orEmpty().filter { it.isDirectory }.sortedByDescending { it.lastModified() }.forEach { title ->
            total += title.listFiles().orEmpty().sumOf { it.length() }
            if (total > MAX_BYTES && title != dir) title.deleteRecursively()
        }
    }

    fun ready(): List<Int> = dir.list().orEmpty().mapNotNull { it.removeSuffix(".jpg").toIntOrNull() }

    fun read(slot: Int): ByteArray? = runCatching { File(dir, "$slot.jpg").readBytes() }.getOrNull()

    fun write(slot: Int, jpg: ByteArray) {
        val temp = File(dir, "$slot.tmp")
        runCatching {
            temp.writeBytes(jpg)
            temp.renameTo(File(dir, "$slot.jpg"))
        }.onFailure { temp.delete() }
    }

    companion object {
        private const val MAX_BYTES = 150L * 1024 * 1024

        val root: File get() = File(ConfigStore.defaultFile().parentFile, "miniaturas")

        /** No cambia aunque el enlace del debrid caduque y sea otro; en un pack cuenta también qué capítulo es. */
        fun keyOf(request: PlayRequest): String {
            val source = request.source
            val stream = source.stream
            val id = listOf(
                stream?.infoHash?.lowercase()?.ifBlank { null } ?: stream?.id ?: source.title, stream?.fileIdx, stream?.fileName, source.sizeBytes,
                request.item.type, request.item.id, request.episode?.season, request.episode?.number,
            ).joinToString("|")
            return MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
        }
    }
}

/**
 * Las miniaturas de la barra de tiempo, como en la tele (Storyboard): se van haciendo mientras se ve la película, sin prisa y
 * sin estorbarla, y se guardan; al buscar casi todas están ya, y las que faltan pasan delante y se hacen tres a la vez.
 *
 * Cada una la saca un mpv aparte, sin ventana ni sonido, abierto en el mismo vídeo ([RangeProxy]); el script del
 * reproductor las pinta desde un archivo.
 */
class ThumbServer internal constructor(
    private val mpv: String,
    private val url: String,
    private val dir: File,
    /** Esquinas de las tarjetas, en dp de la tele. */
    private val radius: Int,
    private val store: ThumbStore,
    private val onReady: (second: Int, file: File) -> Unit,
    private val onGone: (second: Int) -> Unit,
) {
    private val lock = Object()

    // Con [lock]:
    private var plan: ThumbnailPlan? = null
    private var scrubbing = false
    private var healthy = false
    @Volatile private var stopped = false
    private var failures = 0
    private var center = -1
    private var askedAt = 0L
    private val threads = ArrayList<Thread>()

    /** 0 SDR, 1 PQ, 2 HLG. */
    @Volatile private var transfer = 0
    private val remote = url.startsWith("http", ignoreCase = true)
    private val opened = lazy { if (remote) RangeProxy.open(url, client, budget) else null }
    private val grabbers = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Grabber, Boolean>())

    /** Deja en archivos sin comprimir, para mpv, las que se están viendo. */
    private val shower = Executors.newSingleThreadExecutor { r -> Thread(r, "bambi-miniaturas").apply { isDaemon = true } }
    private val shown = LinkedHashMap<Int, File>(64, 0.75f, true)

    /** Por dónde va la película y si va sobrada: solo entonces se adelanta trabajo. */
    fun progress(positionSec: Double, durationSec: Double, healthy: Boolean, transfer: Int) = synchronized(lock) {
        this.transfer = transfer
        this.healthy = healthy
        planFor(durationSec)?.positionMs = (positionSec * 1000).toLong()
        if (threads.isEmpty() && healthy) start(1)
        lock.notifyAll()
    }

    /** Se está mirando el momento [second]: hacen falta la suya, las de los lados y alguna más hacia donde se va. */
    fun request(second: Int, durationSec: Double, transfer: Int) = synchronized(lock) {
        this.transfer = transfer
        val slot = second / SLOT
        val plan = planFor(durationSec) ?: return
        plan.wanted = around(slot, if (slot >= center) 1 else -1).map { it * THUMB_SLOT_MS }
        if (slot != center) askedAt = System.nanoTime()
        center = slot
        scrubbing = true
        start(WORKERS)
        lock.notifyAll()
        show()
    }

    fun scrubEnded() = synchronized(lock) {
        scrubbing = false
        plan?.wanted = emptyList()
    }

    private fun planFor(durationSec: Double): ThumbnailPlan? {
        if (plan == null && durationSec > 0) {
            plan = ThumbnailPlan((durationSec * 1000).toLong()) { it / THUMB_SLOT_MS * THUMB_SLOT_MS }.also { p -> store.ready().forEach { p.done(it * THUMB_SLOT_MS) } }
        }
        return plan
    }

    private fun start(count: Int) {
        while (!stopped && threads.size < count) {
            val number = threads.size
            threads += Thread({ work(number) }, "bambi-miniaturas-$number").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 2; start() }
        }
    }

    // ------------------------------------------------------------------------------------------------ enseñar

    private fun show() {
        if (!shower.isShutdown) runCatching { shower.execute { runCatching { refresh() }.onFailure { System.err.println("miniaturas: $it") } } }
    }

    private fun refresh() {
        val (slots, near) = synchronized(lock) {
            val plan = plan ?: return
            val c = center
            val ready = listOf(c, c + 1, c - 1, c + 2, c - 2).filter { it >= 0 && plan.closestReady(it * THUMB_SLOT_MS, 0) != null }
            // Mientras llega la del centro, la más cercana (el script la enseña apagada).
            ready to if (c in ready) null else plan.closestReady(c * THUMB_SLOT_MS, NEAR_MS)?.let { (it / THUMB_SLOT_MS).toInt() }
        }
        for (slot in listOfNotNull(near) + slots) {
            if (shown[slot] != null) continue
            val file = expand(slot) ?: continue
            shown[slot] = file
            onReady(slot * SLOT, file)
            trace { "${slot * SLOT} s a la vista ${(System.nanoTime() - askedAt) / 1_000_000} ms después de pedirse${if (slot == near) " (la más cercana)" else ""}" }
        }
        while (shown.size > KEEP) {
            val (slot, file) = shown.entries.first().toPair()
            shown.remove(slot)
            onGone(slot * SLOT)
            file.delete()
            dimmed(file).delete()
        }
    }

    /** De la guardada a los píxeles que quiere mpv, en su hueco de 16:9 y con las esquinas redondas. */
    private fun expand(slot: Int): File? {
        val image = store.read(slot)?.let { ImageIO.read(it.inputStream()) } ?: return null
        val canvas = BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB_PRE)
        canvas.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(image, (WIDTH - image.width) / 2, (HEIGHT - image.height) / 2, null)
            dispose()
        }
        val buffer = java.nio.ByteBuffer.allocate(WIDTH * HEIGHT * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buffer.asIntBuffer().put((canvas.raster.dataBuffer as java.awt.image.DataBufferInt).data)
        val pixels = buffer.array()
        round(pixels, WIDTH, HEIGHT, radius * WIDTH / 236.0)
        val file = File(dir, "thumb-$slot.bgra")
        file.writeBytes(pixels)
        for (i in pixels.indices) if (i % 4 != 3) pixels[i] = ((pixels[i].toInt() and 0xFF) / 2).toByte()
        dimmed(file).writeBytes(pixels)
        return file
    }

    /** Solo en el recorrido de prueba. */
    private inline fun trace(text: () -> String) {
        if (System.getProperty("bambi.tour") != null) System.err.println("miniaturas: " + text())
    }

    private fun dimmed(file: File) = File(file.path.removeSuffix(".bgra") + "-dim.bgra")

    // ------------------------------------------------------------------------------------------------ sacar

    private class Job(val slot: Int, val urgent: Boolean)

    private fun work(number: Int) {
        var grabber: Grabber? = null
        var idleSince = System.nanoTime()
        try {
            while (true) {
                val job = nextJob(number, idleSince)
                if (job == null) {
                    // Sin nada que hacer un rato: fuera, que en 4K cada uno ocupa lo suyo.
                    grabber?.let { grabbers -= it; it.close() }
                    grabber = null
                    synchronized(lock) {
                        if (!stopped) lock.wait(500)
                        while (!stopped && !scrubbing && !(number == 0 && healthy)) lock.wait()
                        if (stopped) return
                    }
                    idleSince = System.nanoTime()
                    continue
                }
                val started = System.nanoTime()
                val open = grabber ?: runCatching { Grabber(number, opened.value?.url ?: url) }.getOrNull()?.also { grabber = it; grabbers += it }
                if (open == null) {
                    // El servidor no contesta: vuelve a la cola, y nextJob espera a que haya pasado un rato.
                    synchronized(lock) { plan?.dropped(job.slot * THUMB_SLOT_MS) }
                    continue
                }
                val pixels = runCatching { open.grab(job.slot * SLOT) }.getOrNull()
                if (synchronized(lock) { stopped }) return
                val jpg = pixels?.let { runCatching { compress(it) }.getOrNull() }
                val ms = (System.nanoTime() - started) / 1_000_000
                idleSince = System.nanoTime()
                if (jpg == null) {
                    if (!open.alive) {
                        grabbers -= open
                        open.close()
                        grabber = null
                    }
                    // Si ha sido la conexión se repite más tarde; si no, ese fotograma no sale.
                    val network = remote && !budget.allows(urgent = true)
                    val total = synchronized(lock) {
                        if (network) plan?.dropped(job.slot * THUMB_SLOT_MS) else plan?.failed(job.slot * THUMB_SLOT_MS)
                        ++failures
                    }
                    System.err.println("miniaturas: sin imagen en ${job.slot * SLOT} s ($ms ms)")
                    if (total >= MAX_FAILURES) {
                        synchronized(lock) { stopped = true; lock.notifyAll() }
                        return
                    }
                    continue
                }
                store.write(job.slot, jpg)
                val (count, visible) = synchronized(lock) {
                    failures = 0
                    plan?.done(job.slot * THUMB_SLOT_MS)
                    (plan?.readyCount ?: 0) to scrubbing
                }
                if (visible) show()
                trace { "$count listas · ${job.slot * SLOT} s en $ms ms${if (job.urgent) " [barra]" else ""}" }
                // Como mucho la mitad del tiempo, para no quitarle procesador ni conexión a la película.
                if (!job.urgent) rest(maxOf(MIN_REST_MS, ms))
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            grabber?.let { grabbers -= it; it.close() }
        }
    }

    /** El siguiente, esperando si hace falta; null si lleva un rato sin nada. */
    private fun nextJob(number: Int, idleSince: Long): Job? = synchronized(lock) {
        while (true) {
            if (stopped) throw InterruptedException()
            val plan = plan
            val urgent = if (scrubbing && (!remote || budget.allows(urgent = true))) plan?.nextWanted() else null
            val time = urgent ?: if (number == 0 && healthy && (!remote || budget.allows(urgent = false))) plan?.nextInBackground() else null
            if (time != null) return Job((time / THUMB_SLOT_MS).toInt(), urgent != null)
            val left = IDLE_MS - (System.nanoTime() - idleSince) / 1_000_000
            if (left <= 0) return null
            // De vez en cuando se mira si ya se le puede volver a pedir al servidor.
            lock.wait(minOf(left, 500))
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }

    /** Espera entre dos del fondo, salvo que se empiece a buscar. */
    private fun rest(ms: Long) = synchronized(lock) {
        val until = System.nanoTime() + ms * 1_000_000
        while (!stopped && !scrubbing) {
            val left = (until - System.nanoTime()) / 1_000_000
            if (left <= 0) break
            lock.wait(left)
        }
    }

    /** Sin las franjas que añade mpv para llenar 16:9, con los colores del HDR pasados a normales, en JPEG. */
    private fun compress(pixels: ByteArray): ByteArray {
        fun opaque(x: Int, y: Int) = pixels[(y * WIDTH + x) * 4 + 3].toInt() != 0
        val x1 = (0 until WIDTH / 2).firstOrNull { opaque(it, HEIGHT / 2) } ?: 0
        val y1 = (0 until HEIGHT / 2).firstOrNull { opaque(WIDTH / 2, it) } ?: 0
        val w = WIDTH - 2 * x1
        val h = HEIGHT - 2 * y1
        if (transfer != 0) ToneMap.apply(pixels, transfer)
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val line = IntArray(w)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val at = ((y + y1) * WIDTH + x + x1) * 4
                line[x] = (pixels[at + 2].toInt() and 0xFF shl 16) or (pixels[at + 1].toInt() and 0xFF shl 8) or (pixels[at].toInt() and 0xFF)
            }
            image.raster.setDataElements(0, y, w, 1, line)
        }
        val out = ByteArrayOutputStream(24_000)
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        try {
            ImageIO.createImageOutputStream(out).use { stream ->
                writer.output = stream
                writer.write(null, IIOImage(image, null, null), writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.82f })
            }
        } finally {
            writer.dispose()
        }
        return out.toByteArray()
    }

    /** Un mpv que deja en un archivo el fotograma clave del momento que se le pida. */
    private inner class Grabber(number: Int, private val input: String) {
        private val name = "${System.nanoTime() / 1_000_000 % 1_000_000}-$number"
        private val pipe = if (File.separatorChar == '\\') "\\\\.\\pipe\\bambi-thumb-${java.util.UUID.randomUUID()}" else File(dir, "thumb-$name.sock").absolutePath
        private val frame = File(dir, "thumb-$name.raw")
        private var process: Process? = null
        private var session: MpvSession? = null

        val alive: Boolean get() = process?.isAlive == true

        fun grab(second: Int): ByteArray? {
            // Sin el intermediario, mpv abre sus propias conexiones.
            if (remote && input == url) repeat(2) { budget.note() }
            val before = frame.lastModified()
            val size = WIDTH * HEIGHT * 4L
            val running = process
            if (running == null) {
                val command = buildList {
                    addAll(listOf(mpv, "--no-config", "--msg-level=all=error", "--idle=yes", "--pause", "--keep-open=always", "--no-terminal", "--load-scripts=no", "--osc=no", "--ytdl=no"))
                    addAll(listOf("--no-sub", "--no-audio", "--start=$second", "--hr-seek=no", "--cache=no", "--demuxer-thread=no", "--demuxer-readahead-secs=0"))
                    // Con hilos por fotograma no suelta el primero hasta tener varios: por franjas, sale en cuanto está.
                    addAll(listOf("--vd-lavc-skiploopfilter=all", "--vd-lavc-fast", "--vd-lavc-threads=4", "--vd-lavc-o=thread_type=slice", "--hwdec=auto-copy-safe"))
                    add("--stream-lavf-o=recv_buffer_size=65536")
                    add("--vf=scale=w=$WIDTH:h=$HEIGHT:force_original_aspect_ratio=decrease:flags=fast_bilinear,format=bgra,pad=$WIDTH:$HEIGHT:-1:-1:color=black@0")
                    addAll(listOf("--ovc=rawvideo", "--of=image2", "--ofopts=update=1", "--o=${frame.absolutePath}", "--input-ipc-server=$pipe"))
                    if (SecretStore.WINDOWS) add("--priority=belownormal")
                    add(input)
                }
                val started = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                process = started
                session = MpvSession(started, pipe)
                waitFor(20_000) { frame.length() == size } || return null
            } else {
                session?.commands("[\"seek\",$second,\"absolute+keyframes\"]")
                waitFor(8_000) { frame.lastModified() != before && frame.length() == size } || return null
            }
            return frame.readBytes().takeIf { it.size.toLong() == size }
        }

        private inline fun waitFor(ms: Long, ready: () -> Boolean): Boolean {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                if (ready()) return true
                if (stopped || !alive) return false
                Thread.sleep(5)
            }
            return false
        }

        fun close() {
            process?.destroyForcibly()
            runCatching { process?.waitFor(2, TimeUnit.SECONDS) }
            frame.delete()
        }
    }

    fun close() {
        synchronized(lock) {
            stopped = true
            lock.notifyAll()
        }
        shower.shutdownNow()
        grabbers.forEach { it.close() }
        if (threads.isNotEmpty()) Thread({ if (opened.isInitialized()) opened.value?.close() }, "bambi-miniaturas-fin").apply { isDaemon = true; start() }
    }

    companion object {
        const val WIDTH = 480
        const val HEIGHT = 270
        const val SLOT = (THUMB_SLOT_MS / 1000).toInt()
        private const val WORKERS = 3
        private const val KEEP = 40
        private const val NEAR_MS = 150_000L
        private const val MIN_REST_MS = 250L
        private const val IDLE_MS = 15_000L
        private const val MAX_FAILURES = 8

        private val client by lazy { DesktopHttp.client.newBuilder().connectionPool(okhttp3.ConnectionPool(4, 60, TimeUnit.SECONDS)).build() }

        /** Una para todos los vídeos: el límite del servidor es por conexión de casa. */
        private val budget = RequestBudget()

        /** La del centro, las dos de cada lado y, hacia donde se va, algunas más de las que se ven. */
        internal fun around(center: Int, direction: Int): List<Int> =
            (listOf(0, direction, -direction, 2 * direction, -2 * direction) + (3..6).map { it * direction }).map { center + it }.filter { it >= 0 }

        /** Recorta las esquinas de una imagen BGRA (con el alfa ya aplicado). */
        internal fun round(pixels: ByteArray, width: Int, height: Int, radius: Double) {
            val r = Math.ceil(radius).toInt()
            for (y in 0 until height) for (x in 0 until width) {
                if ((x >= r && x < width - r) || (y >= r && y < height - r)) continue
                val cx = if (x < r) radius else width - radius
                val cy = if (y < r) radius else height - radius
                val inside = (radius + 0.5 - Math.hypot(x + 0.5 - cx, y + 0.5 - cy)).coerceIn(0.0, 1.0)
                if (inside >= 1.0) continue
                val at = (y * width + x) * 4
                for (k in 0..3) pixels[at + k] = ((pixels[at + k].toInt() and 0xFF) * inside).toInt().toByte()
            }
        }
    }
}

/** De HDR a colores normales, con las cuentas de la tele (thumb_decoder.c): sin esto las miniaturas salen lavadas. */
internal object ToneMap {
    private val pq = FloatArray(256) { i ->
        val p = Math.pow(i / 255.0, 1 / 78.84375)
        (Math.pow(maxOf(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p), 1 / 0.1593017578125) * 10_000).toFloat()
    }
    private val hlg = FloatArray(256) { i ->
        val v = i / 255.0
        (if (v <= 0.5) v * v / 3 else (Math.exp((v - 0.55991073) / 0.17883277) + 0.28466892) / 12).toFloat()
    }
    private val gamma = ByteArray(4096) { (Math.pow(it / 4095.0, 1 / 2.2) * 255 + 0.5).toInt().toByte() }

    /** [pixels], BGRA; [transfer], 1 PQ y 2 HLG. */
    fun apply(pixels: ByteArray, transfer: Int) {
        val table = if (transfer == 1) pq else hlg
        for (at in pixels.indices step 4) {
            if (pixels[at + 3].toInt() == 0) continue
            var b = table[pixels[at].toInt() and 0xFF]
            var g = table[pixels[at + 1].toInt() and 0xFF]
            var r = table[pixels[at + 2].toInt() and 0xFF]
            if (transfer == 2) {
                val gain = 1000f * Math.pow(maxOf(0.2627f * r + 0.6780f * g + 0.0593f * b, 1e-6f).toDouble(), 0.2).toFloat()
                r *= gain; g *= gain; b *= gain
            }
            // Reinhard extendido sobre la luminancia, con el blanco de papel en 100 nits y el tope en 1000.
            val x = (0.2627f * r + 0.6780f * g + 0.0593f * b) / 100f
            val scale = if (x > 0) (1 + x / 100f) / (1 + x) / 100f else 0f
            r *= scale; g *= scale; b *= scale
            pixels[at + 2] = out(1.6605f * r - 0.5876f * g - 0.0728f * b)
            pixels[at + 1] = out(-0.1246f * r + 1.1329f * g - 0.0083f * b)
            pixels[at] = out(-0.0182f * r - 0.1006f * g + 1.1187f * b)
        }
    }

    private fun out(v: Float): Byte = gamma[(v.coerceIn(0f, 1f) * 4095 + 0.5f).toInt()]
}
