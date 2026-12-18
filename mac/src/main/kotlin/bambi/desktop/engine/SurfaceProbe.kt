package bambi.desktop.engine

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.shieldstream.tv.model.VideoFit
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.awt.GraphicsEnvironment
import java.io.File

/**
 * Solo desarrollo: reproduce un vídeo en una ventana real de Compose con VideoSurface, al mayor tamaño que
 * permite la pantalla, y mide el intervalo entre fotogramas de la interfaz y los fotogramas perdidos.
 * Uso: `bash ./gradlew -p desktop runSurfaceProbe -Pmedia=ruta -Psecs=20 -Pout=carpeta`.
 */
fun main(args: Array<String>) {
    val media = args.getOrNull(0).orEmpty()
    val secs = args.getOrNull(1)?.toIntOrNull() ?: 20
    val out = args.getOrNull(2)?.takeIf { it.isNotBlank() }?.let(::File)
    require(File(media).exists()) { "No existe el vídeo: $media" }
    val bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val refresh = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode.refreshRate
    val engine = MpvEngine(hwdec = "videotoolbox", initialWidth = bounds.width, initialHeight = bounds.height)
    val intervals = ArrayList<Long>(2000)
    var uiFrames = 0
    var baseline = 0L
    var baseFrames = 0L

    application {
        val state = rememberWindowState(size = DpSize(bounds.width.dp, bounds.height.dp), position = WindowPosition(bounds.x.dp, bounds.y.dp))
        Window(onCloseRequest = ::exitApplication, state = state, title = "Bambi · sonda de superficie") {
            val layer = rememberGraphicsLayer()
            LaunchedEffect(Unit) {
                engine.load(media, 0, emptyList())
                // Fotogramas de la interfaz: el intervalo entre devoluciones de llamada del reloj de Compose.
                var last = 0L
                val t0 = System.nanoTime()
                var captured = false
                while (System.nanoTime() - t0 < secs * 1_000_000_000L) {
                    val now = withFrameNanos { it }
                    // Los primeros 5 s (carga del vídeo, arranque del render) no cuentan para el régimen estable.
                    if (System.nanoTime() - t0 < WARMUP_NS) { last = 0L; baseline = dropsOf(engine); baseFrames = engine.framesRendered.get(); continue }
                    if (last != 0L) intervals += (now - last)
                    last = now; uiFrames++
                    if (!captured && out != null && System.nanoTime() - t0 > secs * 500_000_000L) {
                        captured = true
                        out.mkdirs()
                        Image.makeFromBitmap(layer.toImageBitmap().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
                            ?.let { File(out, "ventana.png").writeBytes(it) }
                        last = 0L // la captura (lectura + PNG) bloquea la interfaz unos segundos: ese intervalo no cuenta
                    }
                }
                report(engine, intervals, uiFrames, secs, bounds.width to bounds.height, refresh, baseline, baseFrames)
                engine.close()
                exitApplication()
            }
            Box(
                Modifier.fillMaxSize().drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
            ) { VideoSurface(engine, VideoFit.FIT, Modifier.fillMaxSize()) }
        }
    }
}

private const val WARMUP_NS = 5_000_000_000L

private fun dropsOf(engine: MpvEngine): Long =
    (engine.stat("frame-drop-count")?.toLongOrNull() ?: 0) + (engine.stat("decoder-frame-drop-count")?.toLongOrNull() ?: 0)

private fun report(engine: MpvEngine, intervals: List<Long>, uiFrames: Int, secs: Int, size: Pair<Int, Int>, refresh: Int, baseline: Long, baseFrames: Long) {
    val ms = intervals.map { it / 1e6 }.sorted()
    fun pct(p: Double) = ms[((ms.size - 1) * p).toInt()]
    val expected = if (refresh > 0) 1000.0 / refresh else 16.7
    val late = ms.count { it > expected * 1.5 }
    val dropped = dropsOf(engine) - baseline
    val played = engine.framesRendered.get() - baseFrames
    val delayed = engine.stat("vo-delayed-frame-count")?.toLongOrNull() ?: 0
    println(
        "SUPERFICIE ventana=${size.first}x${size.second} pantalla=${refresh}Hz muestra=${secs}s(5s de calentamiento aparte) fotogramas_ui=$uiFrames " +
            "intervalo_medio=${"%.2f".format(ms.average())}ms p50=${"%.2f".format(pct(0.5))} p95=${"%.2f".format(pct(0.95))} " +
            "p99=${"%.2f".format(pct(0.99))} max=${"%.1f".format(ms.last())}ms tardios(>1.5x)=$late " +
            "perdidos_mpv_estable(vo+dec)=$dropped de $played fotogramas (${"%.2f".format(dropped * 100.0 / played.coerceAtLeast(1))}%) retrasados_vo=$delayed " +
            "render_medio=${"%.1f".format(engine.renderNanos.get() / 1e6 / engine.framesRendered.get().coerceAtLeast(1))}ms " +
            "render_max=${engine.renderMaxNanos.get() / 1_000_000}ms",
    )
}
