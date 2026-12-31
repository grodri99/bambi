package bambi.desktop.engine

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.shieldstream.tv.model.SubtitleAppearance
import com.shieldstream.tv.model.SubtitleColor
import com.shieldstream.tv.model.SubtitleEdge
import com.shieldstream.tv.model.SubtitleFont
import com.shieldstream.tv.model.VideoFit
import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.File
import java.lang.ref.Reference
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Motor sobre libmpv. Un único hilo ("mpv-render") crea el contexto CGL, el contexto de mpv y
 * hace todas las llamadas JNA; el resto de hilos solo encolan tareas.
 */
class MpvEngine(
    private val hwdec: String = "videotoolbox",
    initialWidth: Int = 1280,
    initialHeight: Int = 720,
) : VideoEngine, FitAware {

    private val _state = MutableStateFlow(EngineState())
    private val _frame = MutableStateFlow<ImageBitmap?>(null)
    override val state: StateFlow<EngineState> = _state.asStateFlow()
    override val frame: StateFlow<ImageBitmap?> = _frame.asStateFlow()

    /** Fotogramas publicados (para la sonda). */
    val framesRendered = AtomicLong()
    val renderNanos = AtomicLong()
    val renderMaxNanos = AtomicLong()

    private val tasks = LinkedBlockingQueue<() -> Unit>()

    @Volatile private var running = true
    @Volatile private var width = initialWidth
    @Volatile private var height = initialHeight

    private lateinit var mpv: Mpv
    private var handle: Pointer? = null
    private var renderCtx: Pointer? = null
    private var cgl: Pointer? = null
    private var fboId = 0
    private var texId = 0
    private var fboW = 0
    private var fboH = 0
    private val pbo = IntArray(2)
    private var cur = 0
    private var prevValid = false
    private var lagging = false
    private var lagSince = 0L
    private var dirty = true
    private var fileLoaded = false
    private var lastPoll = 0L
    private var lastTracks = 0L
    private val getProc = object : GetProc {
        override fun invoke(ctx: Pointer?, name: String): Pointer? =
            try { Cgl.lib.getFunction(name) as Pointer } catch (_: Throwable) { null }
    }

    private val thread = Thread(::run, "mpv-render").apply { isDaemon = true }
    private val ready = CompletableFuture<Unit>()

    init {
        thread.start()
        ready.get(15, TimeUnit.SECONDS)
    }

    // --- API pública: solo encola ---

    private val loads = java.util.concurrent.atomic.AtomicInteger()

    override fun load(url: String, startMs: Long, audioLanguages: List<String>) {
        val id = loads.incrementAndGet()
        post { loadNow(id, url, startMs, audioLanguages) }
    }

    private companion object { const val HIGH_FPS_MAX_WIDTH = 1920; const val MAX_CHAPTERS = 300 }

    private fun loadNow(id: Int, url: String, startMs: Long, audioLanguages: List<String>) {
        fileLoaded = false
        _state.value = EngineState(paused = false, loadId = id)
        set("alang", audioLanguages.joinToString(","))
        set("start", sec(startMs))
        set("pause", "no")
        val rc = cmd("loadfile", url, "replace")
        if (rc < 0) _state.update { it.copy(error = mpv.mpv_error_string(rc) ?: "loadfile $rc") }
    }

    override fun setPaused(paused: Boolean) = post {
        set("pause", if (paused) "yes" else "no")
        // Ya, sin esperar a la siguiente lectura: un vídeo que se abre en pausa no debe constar como en marcha ni un momento.
        _state.update { it.copy(paused = paused) }
    }
    override fun seekTo(positionMs: Long) = post {
        cmd("seek", sec(positionMs), "absolute+exact")
        dirty = true
    }
    override fun setSpeed(speed: Float) = post { set("speed", String.format(Locale.ROOT, "%.3f", speed)) }
    override fun setVolume(percent: Int) = post { set("volume", percent.coerceIn(0, 130).toString()) }
    override fun selectTrack(kind: TrackKind, id: Int?) = post {
        set(if (kind == TrackKind.AUDIO) "aid" else "sid", id?.toString() ?: "no")
        lastTracks = 0
    }
    override fun addSubtitle(file: File) = post {
        cmd("sub-add", file.absolutePath, "select")
        lastTracks = 0
    }
    override fun setSubtitleDelay(ms: Long) = post { set("sub-delay", sec(ms)) }

    override fun setSubtitleStyle(a: SubtitleAppearance) = post {
        fun argb(c: SubtitleColor) = String.format("#%08X", c.argb and 0xFFFFFFFFL)
        set("sub-scale", String.format(Locale.ROOT, "%.2f", a.sizePercent / 100.0))
        set("sub-pos", (100 - a.verticalPositionPercent).toString())
        set("sub-color", argb(a.textColor))
        set("sub-border-color", argb(a.outlineColor))
        set("sub-back-color", argb(a.backgroundColor))
        set("sub-border-size", if (a.edge == SubtitleEdge.OUTLINE) "3" else "0")
        set("sub-shadow-offset", if (a.edge == SubtitleEdge.SHADOW) "2" else "0")
        set("sub-font", when (a.font) { SubtitleFont.SERIF -> "Georgia"; SubtitleFont.MONOSPACE -> "Menlo"; SubtitleFont.CONDENSED -> "Avenir Next Condensed"; else -> "Helvetica Neue" })
        set("sub-bold", if (a.font == SubtitleFont.BOLD) "yes" else "no")
        set("sub-ass-override", if (a.applyEmbeddedStyles) "no" else "force")
        // «Zona de subtítulos → Toda la pantalla»: el margen se mide desde el borde, también en las franjas negras.
        set("sub-use-margins", if (a.screenEdge) "yes" else "no")
        set("sub-ass-force-margins", if (a.screenEdge) "yes" else "no")
    }
    override fun setAudioFilter(filter: String) = post { set("af", filter) }
    override fun setAudioDelay(ms: Int) = post { set("audio-delay", sec(ms.toLong())) }

    override fun resize(widthPx: Int, heightPx: Int) {
        width = widthPx.coerceAtLeast(2)
        height = heightPx.coerceAtLeast(2)
        post { dirty = true }
    }

    override fun setFit(fit: VideoFit) = post {
        set("keepaspect", if (fit == VideoFit.STRETCH) "no" else "yes")
        set("panscan", if (fit == VideoFit.ZOOM) "1.0" else "0.0")
        dirty = true
    }

    /** Lee una propiedad de mpv (para la sonda); bloquea hasta 2 s. */
    fun stat(name: String): String? {
        val f = CompletableFuture<String?>()
        post { f.complete(prop(name)) }
        return try { f.get(2, TimeUnit.SECONDS) } catch (_: Exception) { null }
    }

    override fun close() {
        if (!running) return
        running = false
        tasks.offer { }
        thread.join(5000)
    }

    // --- Hilo de render ---

    private fun post(t: () -> Unit) { if (running) tasks.offer(t) }

    private fun run() {
        try {
            init()
            ready.complete(Unit)
            loop()
        } catch (t: Throwable) {
            _state.update { it.copy(error = t.message ?: t.toString()) }
            ready.completeExceptionally(t)
        } finally {
            running = false
            cleanup()
        }
    }

    private fun init() {
        // mpv exige separador decimal "." en el proceso
        LibC.instance.setlocale(LibC.LC_NUMERIC, "C")
        mpv = Mpv.load()

        val c = Cgl.instance
        val attrs = intArrayOf(99, 0x3200, 73, 8, 24, 0) // perfil 3.2 core, acelerado, 24 bits
        val pix = PointerByReference()
        val n = IntByReference()
        check(c.CGLChoosePixelFormat(attrs, pix, n) == 0 && pix.value != null) { "CGL: sin formato de píxel" }
        val ctx = PointerByReference()
        check(c.CGLCreateContext(pix.value, null, ctx) == 0) { "CGL: no se pudo crear el contexto" }
        c.CGLDestroyPixelFormat(pix.value)
        cgl = ctx.value
        c.CGLSetCurrentContext(cgl)

        val h = mpv.mpv_create() ?: error("mpv_create falló")
        handle = h
        mapOf(
            "vo" to "libmpv", "hwdec" to hwdec, "config" to "no", "ytdl" to "no",
            "sub-auto" to "no", "cache" to "yes", "demuxer-max-bytes" to "150MiB",
            "keep-open" to "yes", "terminal" to "no", "input-default-bindings" to "no",
        ).forEach { (k, v) -> mpv.mpv_set_option_string(h, k, v) }
        check(mpv.mpv_initialize(h) >= 0) { "mpv_initialize falló" }

        val api = Memory(7).also { it.setString(0, "opengl") }
        val init = OpenGLInitParams().also { it.getProcAddress = getProc; it.write() }
        val params = params(PARAM_ENTRY(Mpv.PARAM_API_TYPE, api), PARAM_ENTRY(Mpv.PARAM_OPENGL_INIT, init.pointer))
        val rc = PointerByReference()
        check(mpv.mpv_render_context_create(rc, h, params.first) >= 0) { "mpv_render_context_create falló" }
        Reference.reachabilityFence(params); Reference.reachabilityFence(api); Reference.reachabilityFence(init)
        renderCtx = rc.value
    }

    private fun loop() {
        while (running) {
            tasks.poll(3, TimeUnit.MILLISECONDS)?.let { runCatching(it) }
            while (true) runCatching(tasks.poll() ?: break)
            events()
            val now = System.nanoTime()
            if (now - lastPoll > 100_000_000L) { lastPoll = now; poll(now) }
            val flags = mpv.mpv_render_context_update(renderCtx!!)
            if (flags and Mpv.UPDATE_FRAME != 0L || dirty) { dirty = false; render() } else flushLag()
        }
    }

    private fun events() {
        val h = handle!!
        while (true) {
            val ev = mpv.mpv_wait_event(h, 0.0)
            when (ev.getInt(0)) {
                0 -> return
                Mpv.EVENT_FILE_LOADED -> { fileLoaded = true; fpsPending = true; lastTracks = 0; _state.update { it.copy(ready = true) } }
                Mpv.EVENT_END_FILE -> {
                    val data = ev.getPointer(16)
                    if (data != null && data.getInt(0) == Mpv.END_ERROR) {
                        val msg = mpv.mpv_error_string(data.getInt(4))
                        _state.update { it.copy(error = msg, buffering = false) }
                    }
                }
                Mpv.EVENT_SHUTDOWN -> { running = false; return }
            }
        }
    }

    @Volatile private var highFps = false
    private var fpsPending = false

    private fun poll(now: Long) {
        if (fpsPending && fileLoaded) {
            prop("container-fps")?.toDoubleOrNull()?.let { highFps = it > 30.0; fpsPending = false; dirty = true }
        }
        val pos = prop("time-pos")?.toDoubleOrNull()
        val dur = prop("duration")?.toDoubleOrNull()
        val paused = prop("pause") == "yes"
        val cache = prop("paused-for-cache") == "yes"
        val eof = prop("eof-reached") == "yes"
        var tracks: List<MediaTrack>? = null
        var chapters: List<Chapter>? = null
        if (fileLoaded && now - lastTracks > 1_000_000_000L) { lastTracks = now; tracks = readTracks(); chapters = readChapters() }
        _state.update {
            it.copy(
                positionMs = pos?.let { p -> (p * 1000).toLong() } ?: it.positionMs,
                durationMs = dur?.let { d -> (d * 1000).toLong() } ?: it.durationMs,
                paused = paused, buffering = cache, ended = eof,
                tracks = tracks ?: it.tracks,
                chapters = chapters ?: it.chapters,
            )
        }
    }

    private fun readTracks(): List<MediaTrack> {
        val count = prop("track-list/count")?.toIntOrNull() ?: return emptyList()
        return (0 until count).mapNotNull { i ->
            val kind = when (prop("track-list/$i/type")) {
                "audio" -> TrackKind.AUDIO
                "sub" -> TrackKind.SUBTITLE
                else -> return@mapNotNull null
            }
            MediaTrack(
                id = prop("track-list/$i/id")?.toIntOrNull() ?: return@mapNotNull null,
                kind = kind,
                language = prop("track-list/$i/lang"),
                title = prop("track-list/$i/title"),
                codec = prop("track-list/$i/codec"),
                selected = prop("track-list/$i/selected") == "yes",
            )
        }
    }

    /** Los capítulos no cambian mientras suena el archivo: se leen una vez por carga. */
    private fun readChapters(): List<Chapter>? {
        if (_state.value.chapters.isNotEmpty()) return null
        val count = prop("chapter-list/count")?.toIntOrNull()?.coerceAtMost(MAX_CHAPTERS) ?: return null
        return (0 until count).mapNotNull { i ->
            val start = prop("chapter-list/$i/time")?.toDoubleOrNull() ?: return@mapNotNull null
            Chapter((start * 1000).toLong().coerceAtLeast(0), prop("chapter-list/$i/title").orEmpty())
        }
    }

    private fun render() {
        val t0 = System.nanoTime()
        // Con más de 30 fps se dibuja como mucho a 1920 px de ancho: el coste de copiar cada fotograma crece con los píxeles.
        val scale = if (highFps && width > HIGH_FPS_MAX_WIDTH) HIGH_FPS_MAX_WIDTH.toDouble() / width else 1.0
        val w = (width * scale).toInt().coerceAtLeast(2)
        val h = (height * scale).toInt().coerceAtLeast(2)
        ensureFbo(w, h)
        val gl = Gl.instance
        val fbo = OpenGLFbo().also { it.fbo = fboId; it.w = w; it.h = h; it.internalFormat = Gl.RGBA8; it.write() }
        val flip = Memory(4).also { it.setInt(0, 0) } // con 0 la fila 0 del FBO queda arriba (comprobado en captura)
        val pr = params(PARAM_ENTRY(Mpv.PARAM_OPENGL_FBO, fbo.pointer), PARAM_ENTRY(Mpv.PARAM_FLIP_Y, flip))
        mpv.mpv_render_context_render(renderCtx!!, pr.first)
        Reference.reachabilityFence(pr); Reference.reachabilityFence(fbo); Reference.reachabilityFence(flip)
        // Lectura asíncrona con dos PBO: se lanza la de este fotograma y se publica la anterior
        gl.glBindFramebuffer(Gl.FRAMEBUFFER, fboId)
        gl.glBindBuffer(Gl.PIXEL_PACK_BUFFER, pbo[cur])
        gl.glReadPixels(0, 0, w, h, Gl.BGRA, Gl.UNSIGNED_INT_8_8_8_8_REV, null as Pointer?)
        gl.glBindBuffer(Gl.PIXEL_PACK_BUFFER, 0)
        if (prevValid) { publish(pbo[1 - cur]); lagging = true } else { publish(pbo[cur]); lagging = false }
        prevValid = true
        cur = 1 - cur
        lagSince = System.nanoTime()
        val dt = System.nanoTime() - t0
        renderNanos.addAndGet(dt)
        renderMaxNanos.accumulateAndGet(dt) { a, b -> maxOf(a, b) }
    }

    /** Copia el PBO a un Skia Image y lo publica. */
    private fun publish(id: Int) {
        val gl = Gl.instance
        gl.glBindBuffer(Gl.PIXEL_PACK_BUFFER, id)
        val ptr = gl.glMapBuffer(Gl.PIXEL_PACK_BUFFER, Gl.READ_ONLY)
        if (ptr != null) {
            val arr = ByteArray(fboW * fboH * 4)
            ptr.read(0, arr, 0, arr.size)
            gl.glUnmapBuffer(Gl.PIXEL_PACK_BUFFER)
            val img = Image.makeRaster(ImageInfo(fboW, fboH, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), arr, fboW * 4)
            _frame.value = img.toComposeImageBitmap()
            framesRendered.incrementAndGet()
        }
        gl.glBindBuffer(Gl.PIXEL_PACK_BUFFER, 0)
    }

    /** Si el último fotograma quedó sin publicar (vídeo en pausa), lo publica pasado un momento. */
    private fun flushLag() {
        if (lagging && System.nanoTime() - lagSince > 40_000_000L) { publish(pbo[1 - cur]); lagging = false }
    }

    private fun ensureFbo(w: Int, h: Int) {
        if (w == fboW && h == fboH && fboId != 0) return
        val gl = Gl.instance
        if (fboId != 0) {
            gl.glDeleteFramebuffers(1, intArrayOf(fboId)); gl.glDeleteTextures(1, intArrayOf(texId))
            gl.glDeleteBuffers(2, pbo)
        }
        val t = IntArray(1); gl.glGenTextures(1, t); texId = t[0]
        gl.glBindTexture(Gl.TEXTURE_2D, texId)
        gl.glTexImage2D(Gl.TEXTURE_2D, 0, Gl.RGBA8, w, h, 0, Gl.RGBA, Gl.UNSIGNED_BYTE, null)
        val f = IntArray(1); gl.glGenFramebuffers(1, f); fboId = f[0]
        gl.glBindFramebuffer(Gl.FRAMEBUFFER, fboId)
        gl.glFramebufferTexture2D(Gl.FRAMEBUFFER, Gl.COLOR_ATTACHMENT0, Gl.TEXTURE_2D, texId, 0)
        fboW = w; fboH = h
        gl.glGenBuffers(2, pbo)
        for (b in pbo) {
            gl.glBindBuffer(Gl.PIXEL_PACK_BUFFER, b)
            gl.glBufferData(Gl.PIXEL_PACK_BUFFER, w.toLong() * h * 4, null, Gl.STREAM_READ)
        }
        gl.glBindBuffer(Gl.PIXEL_PACK_BUFFER, 0)
        prevValid = false; lagging = false; cur = 0
    }

    private fun cleanup() {
        runCatching {
            renderCtx?.let { mpv.mpv_render_context_free(it) }
            handle?.let { mpv.mpv_terminate_destroy(it) }
            if (fboId != 0) {
                Gl.instance.glDeleteBuffers(2, pbo)
                Gl.instance.glDeleteFramebuffers(1, intArrayOf(fboId))
                Gl.instance.glDeleteTextures(1, intArrayOf(texId))
            }
            Cgl.instance.CGLSetCurrentContext(null)
            cgl?.let { Cgl.instance.CGLDestroyContext(it) }
        }
    }

    // --- Utilidades mpv ---

    private class PARAM_ENTRY(val type: Int, val data: Pointer)

    /** Array contiguo de `mpv_render_param` terminado en tipo 0. Devuelve también el array para mantenerlo vivo. */
    private fun params(vararg entries: PARAM_ENTRY): Pair<Pointer, Array<Structure>> {
        val arr = RenderParam().toArray(entries.size + 1)
        entries.forEachIndexed { i, e -> (arr[i] as RenderParam).also { it.type = e.type; it.data = e.data } }
        (arr[entries.size] as RenderParam).also { it.type = 0; it.data = null }
        arr.forEach { it.write() }
        return arr[0].pointer to arr
    }

    private fun prop(name: String): String? {
        val p = mpv.mpv_get_property_string(handle!!, name) ?: return null
        return try { p.getString(0) } finally { mpv.mpv_free(p) }
    }

    private fun set(name: String, value: String) { mpv.mpv_set_property_string(handle!!, name, value) }

    private fun cmd(vararg args: String): Int = mpv.mpv_command(handle!!, arrayOf(*args, null))

    private fun sec(ms: Long) = String.format(Locale.ROOT, "%.3f", ms / 1000.0)
}
