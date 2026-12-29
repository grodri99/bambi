package com.shieldstream.tv.desktop

import androidx.compose.ui.graphics.toAwtImage
import com.shieldstream.tv.domain.Handoff
import com.shieldstream.tv.domain.HandoffResult
import com.shieldstream.tv.domain.NearbyTv
import com.shieldstream.tv.domain.NextEpisode
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.PlaybackMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Las miniaturas de la barra de tiempo, una cada diez segundos como en la tele: un segundo mpv, sin ventana ni sonido,
 * abierto en el mismo vídeo, que va dejando el fotograma de cada momento en un archivo y el script de Bambi lo pinta.
 * Se arranca la primera vez que se usan.
 */
class ThumbServer(
    private val mpv: String,
    private val url: String,
    private val dir: File,
    /** Esquinas de las tarjetas, en dp de la tele. */
    private val radius: Int,
    private val onReady: (second: Int, file: File) -> Unit,
    private val onGone: (second: Int) -> Unit,
) {
    private val pipe = if (File.separatorChar == '\\') "\\\\.\\pipe\\bambi-thumb-${java.util.UUID.randomUUID()}" else File(dir, "thumb.sock").absolutePath
    private val frame = File(dir, "thumb.bgra")
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "bambi-miniaturas").apply { isDaemon = true } }
    private val wanted = AtomicReference<List<Int>>(emptyList())
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    private val done = LinkedHashMap<Int, File>(64, 0.75f, true)
    private val failed = HashSet<Int>()
    private var last = 0
    private var process: Process? = null
    private var session: MpvSession? = null
    @Volatile private var closed = false

    /** Hacen falta las de alrededor de [second]; las que falten van llegando a [onReady], primero la del centro. */
    fun request(second: Int) {
        if (closed) return
        val center = second / SLOT
        wanted.set(around(center, if (center >= last) 1 else -1))
        last = center
        if (busy.compareAndSet(false, true)) io.execute {
            try {
                while (!closed) {
                    val slot = synchronized(done) { wanted.get().firstOrNull { it !in done && it !in failed } } ?: break
                    val file = runCatching { grab(slot) }.onFailure { System.err.println("miniaturas: $it") }.getOrNull()
                    if (closed) break
                    if (file == null) failed += slot else {
                        val old = synchronized(done) {
                            done[slot] = file
                            wanted.get().forEach { done[it] } // las que se están viendo, las últimas en irse
                            done.keys.take((done.size - KEEP).coerceAtLeast(0)).map { it to done.remove(it)!! }
                        }
                        onReady(slot * SLOT, file)
                        old.forEach { (gone, f) -> onGone(gone * SLOT); f.delete(); dimmed(f).delete() }
                    }
                }
            } finally {
                busy.set(false)
            }
        }
    }

    private fun grab(slot: Int): File? {
        val second = slot * SLOT
        val before = frame.lastModified()
        val size = WIDTH * HEIGHT * 4L
        if (process?.isAlive != true) {
            if (process != null) return null // Se cerró solo: este vídeo no las admite.
            process = ProcessBuilder(
                mpv, "--no-config", "--msg-level=all=error", "--idle=yes", "--pause", "--keep-open=always", "--no-terminal", "--load-scripts=no", "--osc=no", "--ytdl=no",
                "--no-sub", "--no-audio", "--start=$second", "--hr-seek=no", "--demuxer-readahead-secs=0", "--demuxer-max-bytes=512KiB", "--vd-lavc-skiploopfilter=all", "--vd-lavc-fast",
                "--vd-lavc-threads=2", "--hwdec=auto-copy-safe",
                "--vf=scale=w=$WIDTH:h=$HEIGHT:force_original_aspect_ratio=decrease:flags=fast_bilinear,format=bgra,pad=$WIDTH:$HEIGHT:-1:-1:color=black@0",
                "--ovc=rawvideo", "--of=image2", "--ofopts=update=1", "--o=${frame.absolutePath}", "--input-ipc-server=$pipe", url,
            ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            session = MpvSession(process!!, pipe)
            waitFor(20_000) { frame.length() == size } || return null
        } else {
            session?.commands("[\"seek\",$second,\"absolute+keyframes\"]")
            waitFor(6_000) { frame.lastModified() != before && frame.length() == size } || return null
        }
        val pixels = frame.readBytes()
        round(pixels, WIDTH, HEIGHT, radius * WIDTH / 236.0)
        val shown = File(dir, "thumb-$slot.bgra")
        shown.writeBytes(pixels)
        // Apagada, para enseñarla mientras llega la de al lado.
        for (i in pixels.indices) if (i % 4 != 3) pixels[i] = ((pixels[i].toInt() and 0xFF) / 2).toByte()
        dimmed(shown).writeBytes(pixels)
        return shown
    }

    private fun dimmed(file: File) = File(file.path.removeSuffix(".bgra") + "-dim.bgra")

    private inline fun waitFor(ms: Long, ready: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (ready()) return true
            if (closed || process?.isAlive != true) return false
            Thread.sleep(12)
        }
        return false
    }

    fun close() {
        closed = true
        io.shutdownNow()
        process?.destroyForcibly()
        runCatching { process?.waitFor(2, TimeUnit.SECONDS) }
    }

    companion object {
        const val WIDTH = 480
        const val HEIGHT = 270
        const val SLOT = 10
        private const val KEEP = 60

        /** La del centro, las dos de cada lado y, hacia donde se va, algunas más de las que se ven. */
        internal fun around(center: Int, direction: Int): List<Int> =
            (listOf(0, direction, -direction, 2 * direction, -2 * direction) + (3..5).map { it * direction }).map { center + it }.filter { it >= 0 }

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

/** Logo y sinopsis para la pausa: el script no sabe bajar imágenes, así que se lo deja hecho en la carpeta del vídeo. */
object PauseCard {
    suspend fun write(dir: File, request: PlayRequest) {
        val info = request.info
        val fields = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        fields["title"] = JsonPrimitive(request.item.title)
        fields["upper"] = JsonPrimitive(request.item.title.uppercase()) // sin logo, en la letra de los titulares
        request.episode?.let { fields["episode"] = JsonPrimitive("T${it.season} E${it.number}" + it.title.takeIf { t -> t.isNotBlank() }?.let { t -> " · $t" }.orEmpty()) }
        fields["overview"] = JsonPrimitive(info?.overview?.ifBlank { null } ?: request.item.overview)
        info?.logoUrl?.let { url -> logo(url, File(dir, "logo.bgra")) }?.let { (w, h) ->
            fields["logo"] = JsonPrimitive(File(dir, "logo.bgra").absolutePath)
            fields["w"] = JsonPrimitive(w)
            fields["h"] = JsonPrimitive(h)
        }
        val tmp = File(dir, "info.tmp")
        tmp.writeText(JsonObject(fields).toString())
        tmp.renameTo(File(dir, "info.json"))
    }

    /** El logo como lo quiere mpv: BGRA con el alfa ya aplicado, como mucho de 900×228. */
    private suspend fun logo(url: String, target: File): Pair<Int, Int>? = runCatching {
        val bitmap = ImageCache.load(url) ?: return null
        val dark = LogoTone.isDark(bitmap)
        val scale = minOf(900.0 / bitmap.width, 228.0 / bitmap.height, 1.0)
        val w = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE)
        image.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            drawImage(bitmap.toAwtImage(), 0, 0, w, h, null)
            dispose()
        }
        val pixels = (image.raster.dataBuffer as java.awt.image.DataBufferInt).data
        val out = java.nio.ByteBuffer.allocate(w * h * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        pixels.forEach { p ->
            val a = p ushr 24
            // Un logo oscuro se pinta en blanco, como en las fichas.
            out.putInt(if (dark) (a shl 24) or (a shl 16) or (a shl 8) or a else p)
        }
        target.writeBytes(out.array())
        w to h
    }.getOrNull()
}

/** «Pasar a otra tele» desde el reproductor: el script enseña la lista y aquí se busca y se manda. */
class HandoffFromPlayer(private val nearby: DesktopNearby, private val request: PlayRequest, private val session: MpvSession, private val scope: CoroutineScope) {
    private var listing: Job? = null
    private var shown: List<NearbyTv> = emptyList()

    fun open() {
        nearby.look()
        listing?.cancel()
        listing = scope.launch {
            nearby.tvs.collect { tvs ->
                shown = tvs
                val list = JsonArray(tvs.map { JsonObject(mapOf("name" to JsonPrimitive(it.name), "ready" to JsonPrimitive(it.state == NearbyTv.State.FREE), "state" to JsonPrimitive(label(it.state)))) })
                session.setProperty("user-data/bambi/tvs", list.toString())
            }
        }
    }

    fun close() {
        listing?.cancel()
        listing = null
        nearby.stopLooking()
    }

    /** «tv:2:1234.5:7200»: a la segunda de la lista, por ese segundo; la 0 es dejarla esperando. */
    fun send(what: String) {
        val parts = what.split(':')
        val index = parts.getOrNull(1)?.toIntOrNull() ?: return
        val handoff = handoff(parts.getOrNull(2)?.toDoubleOrNull() ?: return, parts.getOrNull(3)?.toDoubleOrNull() ?: 0.0)
        scope.launch {
            if (index == 0) {
                nearby.leaveWaiting(handoff)
                PlayerPrefs.handedTo = ""
                PlayerControl.quit(session)
                return@launch
            }
            val tv = shown.getOrNull(index - 1) ?: return@launch
            when (nearby.send(tv, handoff)) {
                HandoffResult.SENT -> {
                    PlayerPrefs.handedTo = tv.name
                    PlayerControl.quit(session)
                }
                HandoffResult.BUSY -> say("${tv.name} está viendo otra cosa")
                HandoffResult.FAILED -> say("No contesta. Vuelve a intentarlo")
            }
        }
    }

    private fun say(text: String) = session.commands("[\"script-message\",\"bambi-say\",${JsonPrimitive(text)}]")

    private fun label(state: NearbyTv.State) = when (state) {
        NearbyTv.State.FREE -> "Lista"
        NearbyTv.State.WATCHING -> "Está viendo otra cosa"
        NearbyTv.State.KIDS -> "Tiene abierto un perfil infantil"
        NearbyTv.State.OTHER_ACCOUNT -> "Usa otras claves. Pásale la configuración desde Ajustes"
    }

    private fun handoff(position: Double, duration: Double): Handoff {
        val r = request
        val ep = r.episode
        val type = if (r.item.type == MediaType.TV) "tv" else "movie"
        return Handoff(
            item = r.item,
            progressKey = if (ep != null) "tv:${r.item.id}:${ep.season}:${ep.number}" else "$type:${r.item.id}",
            label = if (ep != null) "T${ep.season}:E${ep.number}" + ep.title.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty() else "",
            media = PlaybackMedia(r.item.type, r.item.imdbId, r.item.title, null, r.item.year, ep?.season, ep?.number),
            // Si viene de una descarga no hay fuente que mandar: la otra busca la suya.
            sources = (listOf(r.source) + r.alternatives.take(12)).mapNotNull { it.stream },
            next = r.next?.let { NextEpisode(r.item.id, it.season, it.number, "T${it.season}:E${it.number} · ${it.title}") },
            positionMs = (position * 1000).toLong(),
            durationMs = (duration * 1000).toLong(),
            audio = r.audioLang,
            subtitle = r.subLang,
        )
    }
}
