package bambi.desktop.engine

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.sun.jna.Pointer
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/** Saca imágenes sueltas de un vídeo. Bloquea: se usa entero desde un mismo hilo. */
interface Thumbnailer : AutoCloseable {
    /**
     * El fotograma clave de [timeMs] o el anterior más cercano; null si no sale o si [cancelled] pasa a ser cierto.
     * @throws IllegalStateException si el vídeo no se puede abrir: ya no dará ninguna.
     */
    fun grab(timeMs: Long, cancelled: () -> Boolean): ImageBitmap?
}

/**
 * Un segundo mpv sin sonido ni ventana, siempre en pausa, que solo salta de fotograma clave en fotograma clave. Abre su
 * propia conexión y no guarda nada por delante, para no quitarle ancho de banda al vídeo que se está viendo.
 */
class MpvThumbnailer(private val url: String) : Thumbnailer {
    private val mpv = Mpv.load()
    private var handle: Pointer? = null
    private var renderCtx: Pointer? = null
    private var cgl: Pointer? = null
    private var fbo = 0
    private var tex = 0
    private val pixels = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4).order(ByteOrder.nativeOrder())
    private var loaded = false

    override fun grab(timeMs: Long, cancelled: () -> Boolean): ImageBitmap? {
        if (handle == null) open()
        if (!loaded) {
            if (!await(OPEN_TIMEOUT_MS, cancelled) { it == Mpv.EVENT_PLAYBACK_RESTART }) return null
            loaded = true
        }
        // Lo que quede de un salto anterior abandonado.
        await(0, { false }) { false }
        val at = String.format(Locale.ROOT, "%.3f", timeMs / 1000.0)
        if (mpv.mpv_command(handle!!, arrayOf("seek", at, "absolute+keyframes", null)) < 0) return null
        var seeking = false
        val arrived = await(SEEK_TIMEOUT_MS, cancelled) {
            if (it == Mpv.EVENT_SEEK) seeking = true
            seeking && it == Mpv.EVENT_PLAYBACK_RESTART
        }
        // Con la conexión caída mpv se queda donde estaba: esa imagen no es la de este momento.
        val off = timeMs / 1000.0 - (position() ?: return null)
        return if (arrived && off in -2.0..MAX_KEYFRAME_GAP_SECONDS) draw() else null
    }

    private fun position(): Double? {
        val p = mpv.mpv_get_property_string(handle!!, "time-pos") ?: return null
        return try { p.getString(0).toDoubleOrNull() } finally { mpv.mpv_free(p) }
    }

    private fun open() {
        LibC.instance.setlocale(LibC.LC_NUMERIC, "C")
        cgl = MpvRender.createGlContext()
        val h = mpv.mpv_create() ?: error("mpv_create falló")
        handle = h
        OPTIONS.forEach { (k, v) -> check(mpv.mpv_set_option_string(h, k, v) >= 0) { "mpv no admite $k=$v" } }
        check(mpv.mpv_initialize(h) >= 0) { "mpv_initialize falló" }
        renderCtx = MpvRender.createRenderContext(mpv, h)
        MpvRender.createFbo(WIDTH, HEIGHT).let { (f, t) -> fbo = f; tex = t }
        check(mpv.mpv_command(h, arrayOf("loadfile", url, null)) >= 0) { "loadfile falló" }
    }

    /** Atiende a mpv hasta que [done] acepte un evento; false si se cancela o se acaba el tiempo. */
    private fun await(timeoutMs: Long, cancelled: () -> Boolean, done: (Int) -> Boolean): Boolean {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            // El vídeo no avanza si nadie recoge los fotogramas.
            if (mpv.mpv_render_context_update(renderCtx!!) and Mpv.UPDATE_FRAME != 0L) MpvRender.render(mpv, renderCtx!!, fbo, WIDTH, HEIGHT)
            val left = (end - System.nanoTime()) / 1e9
            val id = mpv.mpv_wait_event(handle!!, left.coerceIn(0.0, 0.01)).getInt(0)
            check(id != Mpv.EVENT_END_FILE && id != Mpv.EVENT_SHUTDOWN) { "el vídeo no se puede abrir" }
            if (done(id)) return true
            if (id == 0 && left <= 0 || cancelled()) return false
        }
    }

    private fun draw(): ImageBitmap {
        MpvRender.render(mpv, renderCtx!!, fbo, WIDTH, HEIGHT)
        val gl = Gl.instance
        gl.glBindFramebuffer(Gl.FRAMEBUFFER, fbo)
        pixels.clear()
        gl.glReadPixels(0, 0, WIDTH, HEIGHT, Gl.BGRA, Gl.UNSIGNED_INT_8_8_8_8_REV, pixels)
        val bytes = ByteArray(WIDTH * HEIGHT * 4).also { pixels.get(it) }
        return Image.makeRaster(ImageInfo(WIDTH, HEIGHT, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), bytes, WIDTH * 4).toComposeImageBitmap()
    }

    override fun close() {
        runCatching {
            renderCtx?.let { mpv.mpv_render_context_free(it) }
            handle?.let { mpv.mpv_terminate_destroy(it) }
            if (fbo != 0) {
                Gl.instance.glDeleteFramebuffers(1, intArrayOf(fbo))
                Gl.instance.glDeleteTextures(1, intArrayOf(tex))
            }
            Cgl.instance.CGLSetCurrentContext(null)
            cgl?.let { Cgl.instance.CGLDestroyContext(it) }
        }
        renderCtx = null; handle = null; cgl = null; fbo = 0
    }

    companion object {
        const val WIDTH = 384
        const val HEIGHT = 216
        private const val OPEN_TIMEOUT_MS = 15_000L
        private const val SEEK_TIMEOUT_MS = 8_000L
        private const val MAX_KEYFRAME_GAP_SECONDS = 60.0

        private val OPTIONS = mapOf(
            "vo" to "libmpv", "config" to "no", "ytdl" to "no", "terminal" to "no", "input-default-bindings" to "no",
            "pause" to "yes", "keep-open" to "yes", "audio" to "no", "sub" to "no", "sub-auto" to "no", "audio-file-auto" to "no",
            "osd-level" to "0", "hr-seek" to "no", "cache" to "no", "demuxer-readahead-secs" to "0", "demuxer-max-bytes" to "8MiB",
            "demuxer-max-back-bytes" to "0", "hwdec" to "videotoolbox",
        )
    }
}
