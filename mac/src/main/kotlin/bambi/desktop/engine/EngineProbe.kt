package bambi.desktop.engine

import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.time.Duration

/**
 * Sonda de la decisión mpv/VLC: reproduce un vídeo a 2560x1440 y cada 5 s escribe
 * fotogramas perdidos, CPU y memoria. Uso: `bash ./gradlew -p desktop probe -Pmedia=ruta -Psecs=120 -Pout=carpeta`.
 */
fun main(args: Array<String>) {
    val media = args.getOrNull(0).orEmpty()
    val secs = args.getOrNull(1)?.toIntOrNull() ?: 120
    val out = args.getOrNull(2)?.takeIf { it.isNotBlank() }?.let(::File)
    val hwdec = System.getProperty("probe.hwdec") ?: "videotoolbox"
    require(File(media).exists()) { "No existe el vídeo: $media" }

    val engine = MpvEngine(hwdec = hwdec, initialWidth = 2560, initialHeight = 1440)
    engine.resize(2560, 1440)
    engine.load(media, 0, emptyList())

    val pid = ProcessHandle.current().pid()
    val me = ProcessHandle.current()
    fun cpuMs() = me.info().totalCpuDuration().orElse(Duration.ZERO).toMillis()
    fun rssMb(): Long = ProcessBuilder("ps", "-o", "rss=", "-p", "$pid").start()
        .inputStream.bufferedReader().readText().trim().toLongOrNull()?.div(1024) ?: -1

    // Espera a que arranque la reproducción
    val t0 = System.currentTimeMillis()
    while (!engine.state.value.ready && System.currentTimeMillis() - t0 < 15_000) Thread.sleep(100)
    println("hwdec pedido=$hwdec actual=${engine.stat("hwdec-current")} codec=${engine.stat("video-format")} " +
        "fps=${engine.stat("container-fps")} primaries=${engine.stat("video-params/primaries")} gamma=${engine.stat("video-params/gamma")}")

    val startWall = System.currentTimeMillis()
    val startCpu = cpuMs()
    var lastCpu = startCpu
    var lastWall = startWall
    val cpuSamples = mutableListOf<Double>()
    var maxRss = 0L
    var captured = false
    while (System.currentTimeMillis() - startWall < secs * 1000L) {
        Thread.sleep(5000)
        val now = System.currentTimeMillis()
        val cpu = cpuMs()
        val pct = (cpu - lastCpu) * 100.0 / (now - lastWall)
        lastCpu = cpu; lastWall = now
        cpuSamples += pct
        val rss = rssMb(); if (rss > maxRss) maxRss = rss
        println("t=${(now - startWall) / 1000}s pos=${engine.state.value.positionMs / 1000}s cpu=${"%.0f".format(pct)}% rss=${rss}MB " +
            "vo_drop=${engine.stat("frame-drop-count")} dec_drop=${engine.stat("decoder-frame-drop-count")} " +
            "delayed=${engine.stat("vo-delayed-frame-count")} frames=${engine.framesRendered.get()} paused=${engine.state.value.paused}")
        if (!captured && out != null && now - startWall > 30_000) { save(engine, out, "captura.png"); captured = true }
    }
    val wall = (System.currentTimeMillis() - startWall) / 1000.0
    val posMs = engine.state.value.positionMs
    val vo = engine.stat("frame-drop-count")?.toLongOrNull() ?: 0
    val dec = engine.stat("decoder-frame-drop-count")?.toLongOrNull() ?: 0
    val played = (posMs / 1000.0 * (engine.stat("container-fps")?.toDoubleOrNull() ?: 24.0)).toLong()
    println("RESUMEN muestra=${"%.0f".format(wall)}s reproducido=${posMs / 1000}s fotogramas=$played " +
        "perdidos(vo+dec)=${vo + dec} (${"%.2f".format((vo + dec) * 100.0 / played.coerceAtLeast(1))}%) " +
        "cpu_media=${"%.0f".format(cpuSamples.average())}% cpu_max=${"%.0f".format(cpuSamples.max())}% rss_max=${maxRss}MB " +
        "render_medio=${"%.1f".format(engine.renderNanos.get() / 1e6 / engine.framesRendered.get().coerceAtLeast(1))}ms " +
        "render_max=${engine.renderMaxNanos.get() / 1_000_000}ms " +
        "gc=${java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().sumOf { it.collectionCount }}x/" +
        "${java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().sumOf { it.collectionTime }}ms " +
        "heap_usado=${(Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576}MB")
    if (out != null) save(engine, out, "captura-final.png")
    engine.close()
}

private fun save(engine: MpvEngine, dir: File, name: String) {
    val bmp = engine.frame.value ?: return
    dir.mkdirs()
    Image.makeFromBitmap(bmp.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        ?.let { File(dir, name).writeBytes(it) }
}
