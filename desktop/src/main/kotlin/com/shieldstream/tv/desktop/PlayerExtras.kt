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
 * Miniaturas al pasar por la barra de tiempo: un segundo mpv, sin ventana ni sonido, abierto en el mismo vídeo, que deja
 * el fotograma clave de cada momento en un archivo y el script de Bambi lo pinta. Se arranca la primera vez que se usan.
 */
class ThumbServer(private val mpv: String, private val url: String, private val dir: File) {
    private val pipe = if (File.separatorChar == '\\') "\\\\.\\pipe\\bambi-thumb-${java.util.UUID.randomUUID()}" else File(dir, "thumb.sock").absolutePath
    private val frame = File(dir, "thumb.bgra")
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "bambi-miniaturas").apply { isDaemon = true } }
    private val wanted = AtomicReference<Int?>(null)
    private var process: Process? = null
    private var session: MpvSession? = null
    private var turn = 0
    @Volatile private var closed = false

    /** Pide el momento [second]; si llegan varios seguidos, solo cuenta el último. [onReady] recibe el archivo. */
    fun request(second: Int, onReady: (second: Int, file: File) -> Unit) {
        if (closed) return
        if (wanted.getAndSet(second) != null) return
        io.execute {
            val at = wanted.getAndSet(null) ?: return@execute
            runCatching { grab(at) }.onFailure { System.err.println("miniaturas: $it") }.getOrNull()?.let { if (!closed) onReady(at, it) }
        }
    }

    private fun grab(second: Int): File? {
        val before = frame.lastModified()
        val size = WIDTH * HEIGHT * 4L
        if (process?.isAlive != true) {
            if (process != null) return null // Se cerró solo: este vídeo no las admite.
            process = ProcessBuilder(
                mpv, "--no-config", "--msg-level=all=error", "--idle=yes", "--pause", "--keep-open=always", "--no-terminal", "--load-scripts=no", "--osc=no", "--ytdl=no",
                "--no-sub", "--no-audio", "--start=$second", "--hr-seek=no", "--demuxer-readahead-secs=0", "--demuxer-max-bytes=512KiB", "--vd-lavc-skiploopfilter=all", "--vd-lavc-fast",
                "--vd-lavc-threads=2", "--hwdec=auto-copy-safe", "--vf=scale=w=$WIDTH:h=$HEIGHT:force_original_aspect_ratio=decrease:flags=fast_bilinear,pad=$WIDTH:$HEIGHT:-1:-1,format=bgra",
                "--ovc=rawvideo", "--of=image2", "--ofopts=update=1", "--o=${frame.absolutePath}", "--input-ipc-server=$pipe", url,
            ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            session = MpvSession(process!!, pipe)
            waitFor(20_000) { frame.length() == size } || return null
        } else {
            session?.commands("[\"seek\",$second,\"absolute+keyframes\"]")
            waitFor(6_000) { frame.lastModified() != before && frame.length() == size } || return null
        }
        // Dos archivos por turnos: el que está pintando el reproductor no se toca.
        turn = 1 - turn
        val shown = File(dir, "thumb-$turn.bgra")
        frame.copyTo(shown, overwrite = true)
        return shown
    }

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
        const val WIDTH = 320
        const val HEIGHT = 180
    }
}

/** Logo y sinopsis para la pausa: el script no sabe bajar imágenes, así que se lo deja hecho en la carpeta del vídeo. */
object PauseCard {
    suspend fun write(dir: File, request: PlayRequest) {
        val info = request.info
        val fields = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        fields["title"] = JsonPrimitive(request.item.title)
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

    /** El logo como lo quiere mpv: BGRA con el alfa ya aplicado, como mucho de 640×220. */
    private suspend fun logo(url: String, target: File): Pair<Int, Int>? = runCatching {
        val bitmap = ImageCache.load(url) ?: return null
        val dark = LogoTone.isDark(bitmap)
        val scale = minOf(640.0 / bitmap.width, 220.0 / bitmap.height, 1.0)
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
        NearbyTv.State.KIDS -> "Tiene un perfil infantil"
        NearbyTv.State.OTHER_ACCOUNT -> "Usa otras claves"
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
