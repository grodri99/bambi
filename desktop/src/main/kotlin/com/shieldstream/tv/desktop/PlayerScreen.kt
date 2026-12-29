package com.shieldstream.tv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Canvas
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent

/** Ajustes que usa el reproductor (los copia BambiApp de los ajustes al abrir un vídeo). */
object PlayerPrefs {
    @Volatile
    var autoSubtitles = false

    @Volatile
    var subtitleScale = 1f

    @Volatile
    var subtitleStyle = SubtitleStyle()

    @Volatile
    var config = DesktopConfig()

    /** Las teles de casa, para pasarles el vídeo; null si está apagado. */
    @Volatile
    var nearby: DesktopNearby? = null

    /** A qué tele se acaba de pasar el vídeo («» = se queda esperando). */
    @Volatile
    var handedTo: String? = null

    fun load(config: DesktopConfig, nearby: DesktopNearby?) {
        this.config = config
        this.nearby = nearby?.takeIf { config.nearby }
    }

    /** Al cambiar el estilo en el editor del reproductor: se guarda en los ajustes. */
    @Volatile
    var onStyleChanged: (SubtitleStyle) -> Unit = {}

    /** «Zona de subtítulos», en el mismo editor: toda la pantalla o dentro de la imagen. */
    @Volatile
    var onBarsChanged: (Boolean) -> Unit = {}
}

/** El reproductor en marcha (para que la ventana le pase las teclas). */
object PlayerControl {
    @Volatile
    var session: MpvSession? = null

    /** Si la ventana está a pantalla completa y cómo cambiarlo (lo pone la ventana de Bambi). */
    @Volatile
    var isFullscreen: () -> Boolean = { false }

    @Volatile
    var applyFullscreen: (Boolean) -> Unit = {}

    @Volatile
    private var lastToggle = 0L

    @Volatile
    private var lastEscape = 0L

    @Volatile
    private var lastUiKey = 0L

    /** El script tiene algo abierto (un panel, la búsqueda, el siguiente episodio): Escape es para cerrarlo. */
    @Volatile
    var overlayOpen = false

    /** Tamaño del vídeo en píxeles de la pantalla (para la prueba con datos reales). */
    @Volatile
    var videoSize = 0 to 0

    /** F, F11, doble clic o el botón: pantalla completa sí/no, como en Netflix. */
    fun toggleFullscreen() {
        val now = System.currentTimeMillis()
        if (now - lastToggle < 400) return
        lastToggle = now
        setFullscreen(!isFullscreen())
    }

    fun setFullscreen(full: Boolean) {
        applyFullscreen(full)
        send { it.setProperty("user-data/bambi/fs", full.toString()) }
    }

    // El vídeo de mpv va dentro de la ventana de Bambi y Windows le da el ratón a Bambi, no a mpv: se le pasa por la
    // tubería (los movimientos, como mucho 30 por segundo; los clics, en orden).
    private val mouseIo = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "mpv-mouse").apply { isDaemon = true } }
    private val moveQueued = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var lastMouse = 0 to 0

    fun mouseMove(x: Int, y: Int) {
        lastMouse = x to y
        if (moveQueued.compareAndSet(false, true)) {
            mouseIo.schedule({
                moveQueued.set(false)
                val (mx, my) = lastMouse
                session?.commands("[\"mouse\",$mx,$my]")
            }, 33, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    fun mouseButton(x: Int, y: Int, down: Boolean) {
        lastMouse = x to y
        mouseIo.execute { session?.commands("[\"mouse\",$x,$y]", "[\"${if (down) "keydown" else "keyup"}\",\"MBTN_LEFT\"]") }
    }

    fun mouseWheel(up: Boolean) = mouseIo.execute { session?.key(if (up) "WHEEL_UP" else "WHEEL_DOWN") }

    fun mouseLeft() = mouseIo.execute { session?.commands("[\"script-message\",\"bambi-mouse-leave\"]") }

    /**
     * Todo lo que se le manda a mpv va por este hilo, en orden y sin parar nunca la ventana (si mpv tarda en
     * contestar o se está cerrando, la interfaz sigue respondiendo).
     */
    private fun send(action: (MpvSession) -> Unit) {
        val s = session ?: return
        mouseIo.execute { if (s.alive) runCatching { action(s) } }
    }

    /** Cerrar un mpv concreto (guardando por dónde iba) sin parar la ventana. */
    fun quit(s: MpvSession) = mouseIo.execute { runCatching { s.quit() } }

    /** Escape: primero sale de pantalla completa; si no lo está, sale del vídeo (guardando por dónde vas). */
    fun escape() {
        if (isFullscreen()) setFullscreen(false) else session?.let { quit(it) }
    }

    /** Las que abren algo en el script. */
    private val OPENS = setOf("c", "e", "o", "DOWN", "LEFT", "RIGHT")

    /** Teclas de la ventana → mpv. Escape sale (guardando por dónde vas). */
    fun handleKey(code: Int, char: Char): Boolean {
        val s = session ?: return false
        val name = when (code) {
            // Escape lo decide el script (cierra el editor o el panel); si mpv aún no contesta, sale Bambi.
            KeyEvent.VK_ESCAPE -> {
                // Escape mantenido o pulsado muy seguido cuenta una vez.
                val now = System.currentTimeMillis()
                if (now - lastEscape < 150) return true
                lastEscape = now
                // Se decide en orden con las teclas anteriores: si justo se ha pulsado una que abre algo (▼, ◀ ▶, C…),
                // se espera a que el script diga si está abierto.
                send {
                    val sinceUiKey = System.currentTimeMillis() - lastUiKey
                    if (sinceUiKey < 400) Thread.sleep(400 - sinceUiKey)
                    if (overlayOpen) it.key("ESC")
                    else javax.swing.SwingUtilities.invokeLater { if (session === it) escape() }
                }
                return true
            }
            KeyEvent.VK_BACK_SPACE -> { quit(s); return true }
            KeyEvent.VK_F, KeyEvent.VK_F11 -> { toggleFullscreen(); return true }
            KeyEvent.VK_SPACE -> "SPACE"
            KeyEvent.VK_ENTER -> "ENTER"
            KeyEvent.VK_LEFT -> "LEFT"
            KeyEvent.VK_RIGHT -> "RIGHT"
            KeyEvent.VK_UP -> "UP"
            KeyEvent.VK_DOWN -> "DOWN"
            KeyEvent.VK_PAGE_UP -> "PGUP"
            KeyEvent.VK_PAGE_DOWN -> "PGDWN"
            else -> char.takeIf { it.isLetterOrDigit() || it in "#[]{}<>+-=*/." }?.toString() ?: return false
        }
        if (name in OPENS) lastUiKey = System.currentTimeMillis()
        send { it.key(name) }
        return true
    }
}

/**
 * Reproductor dentro de la ventana de Bambi: mpv se dibuja en una zona negra de la propia ventana (--wid) con los
 * controles de Bambi encima (los de la tele). No se pone solo a pantalla completa: F, F11, doble clic o el
 * botón. Escape sale de pantalla completa y, si no lo está, vuelve a la ficha guardando por dónde vas.
 */
@Composable
fun PlayerScreen(
    request: PlayRequest,
    mpvPath: String,
    onError: (String) -> Unit,
    onExit: (PlaybackResult) -> Unit,
) {
    val canvas = remember {
        Canvas().apply {
            background = java.awt.Color.BLACK
            // Si se hace clic en el vídeo, las teclas siguen llegando a mpv.
            addKeyListener(object : KeyAdapter() {
                override fun keyPressed(e: KeyEvent) {
                    if (PlayerControl.handleKey(e.keyCode, e.keyChar)) e.consume()
                }
            })
            // El ratón, a mpv (con los píxeles reales de la pantalla), y el puntero se esconde a los 3 s sin moverse.
            val canvas = this
            val blank = java.awt.Toolkit.getDefaultToolkit().createCustomCursor(
                java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "bambi-sin-puntero",
            )
            val hide = javax.swing.Timer(3_000) { canvas.cursor = blank }.apply { isRepeats = false }
            fun px(e: java.awt.event.MouseEvent): Pair<Int, Int> {
                val t = canvas.graphicsConfiguration?.defaultTransform
                PlayerControl.videoSize = Math.round(canvas.width * (t?.scaleX ?: 1.0)).toInt() to Math.round(canvas.height * (t?.scaleY ?: 1.0)).toInt()
                return Math.round(e.x * (t?.scaleX ?: 1.0)).toInt() to Math.round(e.y * (t?.scaleY ?: 1.0)).toInt()
            }
            fun activity() {
                canvas.cursor = java.awt.Cursor.getDefaultCursor()
                hide.restart()
            }
            val mouse = object : java.awt.event.MouseAdapter() {
                override fun mouseMoved(e: java.awt.event.MouseEvent) { activity(); px(e).let { PlayerControl.mouseMove(it.first, it.second) } }
                override fun mouseDragged(e: java.awt.event.MouseEvent) { activity(); px(e).let { PlayerControl.mouseMove(it.first, it.second) } }
                override fun mousePressed(e: java.awt.event.MouseEvent) {
                    canvas.requestFocus()
                    activity()
                    if (e.button == java.awt.event.MouseEvent.BUTTON1) px(e).let { PlayerControl.mouseButton(it.first, it.second, down = true) }
                }
                override fun mouseReleased(e: java.awt.event.MouseEvent) {
                    if (e.button == java.awt.event.MouseEvent.BUTTON1) px(e).let { PlayerControl.mouseButton(it.first, it.second, down = false) }
                }
                override fun mouseExited(e: java.awt.event.MouseEvent) = PlayerControl.mouseLeft()
                override fun mouseWheelMoved(e: java.awt.event.MouseWheelEvent) { activity(); PlayerControl.mouseWheel(e.wheelRotation < 0) }
            }
            addMouseListener(mouse)
            addMouseMotionListener(mouse)
            addMouseWheelListener(mouse)
        }
    }
    val accent = BambiColors.Accent
    val host = remember { VideoHost(canvas) }
    // La zona del vídeo es una ventana de Windows: se coloca con la densidad real de la pantalla, no con la escalada
    // de la interfaz (si no, mpv se quedaba en una esquina).
    val density = LocalBaseDensity.current ?: androidx.compose.ui.platform.LocalDensity.current
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides density) {
            SwingPanel(factory = { host }, modifier = Modifier.fillMaxSize(), background = Color.Black)
        }
    }
    val subs = androidx.compose.runtime.rememberCoroutineScope { Dispatchers.IO }
    // El mpv de ESTE vídeo y si ya se ha salido de él: así un mpv que arranca tarde, o el aviso de uno que se cierra,
    // no se mezclan con el vídeo siguiente ni dejan la app sin teclado.
    val mine = remember(request) { java.util.concurrent.atomic.AtomicReference<MpvSession?>(null) }
    val gone = remember(request) { java.util.concurrent.atomic.AtomicBoolean(false) }
    LaunchedEffect(request) {
        // Hace falta que la zona ya exista en pantalla para tener su identificador de ventana.
        while (!canvas.isDisplayable || canvas.width == 0) delay(30)
        if (gone.get()) return@LaunchedEffect
        // Si queda un mpv de otro vídeo, fuera (nunca dos sonando a la vez).
        PlayerControl.session?.takeIf { it.alive }?.let { PlayerControl.quit(it) }
        // Lo lento (la primera vez: cargar JNA y arrancar mpv) fuera del hilo que pinta la ventana: si se hacía en él,
        // la ventana se quedaba sin pintar un cuarto de segundo y por el hueco del vídeo se veía blanco.
        val wid = kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching { com.sun.jna.Native.getComponentID(canvas) }.getOrNull()?.takeIf { it != 0L }
        }
        if (gone.get()) return@LaunchedEffect
        // La pantalla de carga tapa el vídeo hasta que el script avisa de que ya hay imagen. Por si no avisa, se quita
        // igualmente a los 15 s.
        host.startLoading(request.title, java.awt.Color(accent.red, accent.green, accent.blue))
        val started = System.currentTimeMillis()
        val reveal = javax.swing.Timer(15_000) {
            host.stopLoading()
            System.err.println("vídeo visible (sin aviso, a los 15 s)")
        }.apply { isRepeats = false; start() }
        kotlinx.coroutines.withContext(Dispatchers.IO) { MpvPlayer.start(mpvPath, request, wid) { result ->
            javax.swing.SwingUtilities.invokeLater {
                reveal.stop()
                val s = mine.get()
                if (s != null && PlayerControl.session === s) PlayerControl.session = null
                // Si ya se había salido de este vídeo, no se reintenta otra fuente ni se navega.
                if (gone.get() && (result.failed || result.report.slate)) return@invokeLater
                host.release()
                onExit(result)
            }
        } }.onSuccess { s ->
            mine.set(s)
            if (gone.get()) {
                PlayerControl.quit(s)
                return@onSuccess
            }
            PlayerControl.session = s
            PlayerControl.overlayOpen = false
            val thumbs = if (PlayerPrefs.config.thumbnails && !request.trailer) MpvPlayer.find(mpvPath)?.let { mpv ->
                ThumbServer(
                    mpv, request.source.url, s.dir, radius = if (PlayerPrefs.config.appSkin == com.shieldstream.tv.model.AppSkin.GLASS) 13 else 5,
                    store = ThumbStore(ThumbStore.root, ThumbStore.keyOf(request)),
                    onReady = { at, file ->
                        s.commands("[\"script-message\",\"bambi-thumb\",\"$at\",${kotlinx.serialization.json.JsonPrimitive(file.absolutePath)},\"${ThumbServer.WIDTH}\",\"${ThumbServer.HEIGHT}\"]")
                    },
                    onGone = { at -> s.commands("[\"script-message\",\"bambi-thumb-gone\",\"$at\"]") },
                )
            } else null
            s.onClose = { thumbs?.close() }
            val handoff = PlayerPrefs.nearby?.takeIf { !request.trailer }?.let { HandoffFromPlayer(it, request, s, subs) }
            subs.launch { runCatching { PauseCard.write(s.dir, request) } }
            val online = OnlineSubtitles(s, ExternalSubs.Target(request.item, request.episode, request.source.title))
            s.listen(
                onConnected = { s.setProperty("user-data/bambi/fs", PlayerControl.isFullscreen().toString()) },
                onRequest = { what ->
                    if (!isThumbRequest(what)) System.err.println("mpv pide: $what")
                    when {
                        // Segundo, duración y si es HDR; «tp», además, por dónde va y si va sobrada.
                        what.startsWith("th:") -> what.split(':').let { p -> thumbs?.request(p[1].toIntOrNull() ?: 0, p.getOrNull(2)?.toDoubleOrNull() ?: 0.0, p.getOrNull(3)?.toIntOrNull() ?: 0) }
                        what.startsWith("tp:") -> what.split(':').let { p -> thumbs?.progress(p[1].toDoubleOrNull() ?: 0.0, p.getOrNull(2)?.toDoubleOrNull() ?: 0.0, p.getOrNull(3) == "1", p.getOrNull(4)?.toIntOrNull() ?: 0) }
                        what == "te" -> thumbs?.scrubEnded()
                        what == "tvs1" -> handoff?.open()
                        what == "tvs0" -> handoff?.close()
                        what.startsWith("tv:") -> handoff?.send(what)
                        what == "ui1" || what == "ui0" -> if (PlayerControl.session === s) PlayerControl.overlayOpen = what == "ui1"
                        what.startsWith("st:") -> SubtitleStyle.decode(what.removePrefix("st:"))?.let {
                            PlayerPrefs.subtitleStyle = it
                            subs.launch { PlayerPrefs.onStyleChanged(it) }
                        }
                        what == "sa:1" || what == "sa:0" -> subs.launch { PlayerPrefs.onBarsChanged(what == "sa:1") }
                        what.startsWith("subs:") -> subs.launch { online.search(auto = false, language = what.removePrefix("subs:")) }
                        what == "subsauto" -> subs.launch { online.search(auto = true) }
                        what.startsWith("sub") -> what.removePrefix("sub").toIntOrNull()?.let { n -> subs.launch { online.add(n - 1) } }
                    }
                    javax.swing.SwingUtilities.invokeLater {
                        // Solo si sigue siendo el vídeo que se está viendo.
                        if (PlayerControl.session === s) {
                            when (what) {
                                "ready" -> {
                                    reveal.stop()
                                    host.stopLoading()
                                    System.err.println("vídeo visible (primer fotograma, ${System.currentTimeMillis() - started} ms)")
                                }
                                "fs" -> PlayerControl.toggleFullscreen()
                                "esc" -> PlayerControl.escape()
                            }
                        }
                    }
                },
            )
        }
            .onFailure {
                reveal.stop()
                System.err.println("mpv no se pudo abrir: ${it.message}")
                onError(it.message ?: "No se pudo reproducir")
            }
    }
    DisposableEffect(host) { onDispose { host.release() } }
    DisposableEffect(request) {
        onDispose {
            gone.set(true)
            PlayerPrefs.nearby?.stopLooking()
            mine.get()?.let { s ->
                PlayerControl.quit(s)
                // Las teclas vuelven a la app al momento, aunque mpv tarde en cerrarse.
                if (PlayerControl.session === s) PlayerControl.session = null
            }
        }
    }
}


/**
 * Subtítulos de internet durante la reproducción: busca los del idioma pedido, se los enseña al script en «Subtítulos
 * externos» y añade a mpv el que se elija. En automático pone el mejor en español sin preguntar.
 */
private class OnlineSubtitles(private val session: MpvSession, private val target: ExternalSubs.Target) {
    private var found: List<com.shieldstream.tv.model.ExternalSubtitle> = emptyList()

    private fun tr(es: String, en: String) = if (com.shieldstream.tv.model.Lang.isEnglish) en else es

    /** Texto en JSON (entre comillas y con las barras de Windows escapadas). */
    private fun text(value: String) = kotlinx.serialization.json.JsonPrimitive(value).toString()

    private fun state(value: String) = session.setProperty("user-data/bambi/subs-state", text(value))

    suspend fun search(auto: Boolean, language: String = if (com.shieldstream.tv.model.Lang.isEnglish) "en" else "es") {
        state("searching")
        found = runCatching { ExternalSubs.search(target, language).take(if (auto) 1 else 30) }.getOrElse {
            System.err.println("subtítulos: ${it.message}")
            state("error")
            return
        }
        val labels = kotlinx.serialization.json.JsonArray(
            found.mapIndexed { index, sub ->
                val detail = listOfNotNull(
                    sub.provider,
                    if (sub.hearingImpaired) tr("para sordos", "SDH") else null,
                    if (sub.hashMatch) tr("mismo archivo: va a tiempo", "same file: in sync") else if (sub.matchScore >= 0.5f) tr("coincide con tu versión", "matches your release") else null,
                ).joinToString(" · ")
                kotlinx.serialization.json.JsonObject(
                    mapOf(
                        "title" to kotlinx.serialization.json.JsonPrimitive(sub.release.ifBlank { "${sub.provider} · ${tr("subtítulo", "subtitle")} ${index + 1}" }),
                        "detail" to kotlinx.serialization.json.JsonPrimitive(detail),
                    ),
                )
            },
        )
        session.setProperty("user-data/bambi/subs", labels.toString())
        when {
            found.isEmpty() -> state("none")
            auto -> add(0)
            else -> state("done")
        }
    }

    suspend fun add(index: Int) {
        val sub = found.getOrNull(index) ?: return
        state("downloading")
        runCatching { ExternalSubs.download(sub, target) }
            .onSuccess { file ->
                val label = ExternalSubs.label(sub)
                session.commands("[\"sub-add\",${text(file.absolutePath)},\"select\",${text(label)},${text(sub.language)}]")
                val lang = when (sub.language) { "es" -> "español"; "en" -> "inglés"; else -> sub.language }
                state("added:$lang (${sub.provider})")
            }
            .onFailure {
                System.err.println("subtítulo: ${it.message}")
                state("error")
            }
    }
}


/**
 * La zona del vídeo y, encima, la pantalla de carga de la tele. mpv dibuja desde el principio debajo: al quitar la de
 * carga su imagen ya está puesta.
 */
internal class VideoHost(private val video: Canvas) : javax.swing.JPanel(null) {
    private val cover = LoadingCover()

    init {
        background = java.awt.Color.BLACK
        isOpaque = true
        add(cover)
        add(video)
    }

    /** Se sale del vídeo: fuera las dos zonas y en negro lo que hay detrás, mientras Compose dibuja la ficha. */
    fun release() {
        cover.stop()
        cover.isVisible = false
        video.isVisible = false
        if (isShowing) paintImmediately(0, 0, width, height)
    }

    override fun doLayout() {
        cover.setBounds(0, 0, width, height)
        video.setBounds(0, 0, width, height)
    }

    /**
     * Compose no dibuja debajo de las zonas de vídeo y su capa las deja en blanco: ese blanco se veía al salir del vídeo y,
     * a pantalla completa, mientras empezaba. Sin el recorte, debajo queda el negro de la pantalla del reproductor.
     */
    private fun drawUnderneath() {
        fun find(c: java.awt.Component): org.jetbrains.skiko.SkiaLayer? =
            c as? org.jetbrains.skiko.SkiaLayer ?: (c as? java.awt.Container)?.components?.firstNotNullOfOrNull(::find)
        runCatching {
            val layer = javax.swing.SwingUtilities.getWindowAncestor(this)?.let(::find) ?: return
            layer.clipComponents.clear()
            layer.needRedraw()
        }.onFailure { System.err.println("fondo del vídeo: $it") }
    }

    fun startLoading(title: String, accent: java.awt.Color) {
        drawUnderneath()
        video.isVisible = true
        cover.isVisible = true
        cover.start(title, accent)
    }

    /** Un par de fotogramas más tarde, para que lo que haya debajo ya sea la película. */
    fun stopLoading() {
        if (!cover.isVisible) return
        javax.swing.Timer(80) {
            cover.stop()
            cover.isVisible = false
        }.apply { isRepeats = false; start() }
    }
}

/** El título, el círculo que gira y «Preparando…», como en la tele (StatusOverlay). */
private class LoadingCover : Canvas() {
    private var since = 0L
    private var title = ""
    private var color = java.awt.Color(0xE5, 0x09, 0x14)
    private val tick = javax.swing.Timer(16) { graphics?.let { g -> paint(g); g.dispose(); toolkit.sync() } }

    init {
        background = java.awt.Color.BLACK
    }

    fun start(title: String, accent: java.awt.Color) {
        this.title = title
        color = accent
        since = System.currentTimeMillis()
        tick.start()
    }

    fun stop() = tick.stop()

    /** Sin borrar antes: parpadearía. */
    override fun update(g: java.awt.Graphics) = paint(g)

    override fun paint(g: java.awt.Graphics) {
        if (width <= 0 || height <= 0) return
        val g2 = g as java.awt.Graphics2D
        val buffer = g2.deviceConfiguration.createCompatibleImage(Math.ceil(width * g2.transform.scaleX).toInt(), Math.ceil(height * g2.transform.scaleY).toInt())
        val b = buffer.createGraphics()
        b.scale(g2.transform.scaleX, g2.transform.scaleY)
        draw(b)
        b.dispose()
        g2.drawImage(buffer, 0, 0, width, height, null)
    }

    private fun draw(g: java.awt.Graphics2D) {
        g.color = java.awt.Color.BLACK
        g.fillRect(0, 0, width, height)
        val elapsed = System.currentTimeMillis() - since
        // En las cargas rápidas no llega a salir.
        val shown = ((elapsed - 250) / 200.0).coerceIn(0.0, 1.0)
        if (since == 0L || shown == 0.0) return
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE)
        val dp = minOf(width / 960.0, height / 540.0)
        fun ink(c: java.awt.Color, alpha: Double) = java.awt.Color(c.red, c.green, c.blue, (255 * alpha * shown).toInt())
        // Título (32) + 20 + círculo (40) + 16 + mensaje (24), centrado.
        val top = height / 2.0 - 66 * dp
        fun line(text: String, font: java.awt.Font?, size: Double, center: Double, alpha: Double) {
            g.font = (font ?: g.font).deriveFont((size * dp).toFloat())
            g.color = ink(java.awt.Color.WHITE, alpha)
            var s = text
            while (s.length > 8 && g.fontMetrics.stringWidth(s) > width - 96 * dp) s = s.dropLast(2).trimEnd() + "…"
            val m = g.fontMetrics
            g.drawString(s, ((width - m.stringWidth(s)) / 2.0).toFloat(), (center + (m.ascent - m.descent) / 2.0).toFloat())
        }
        line(title, BOLD, 24.0, top + 16 * dp, 1.0)
        line(if (com.shieldstream.tv.model.Lang.isEnglish) "Preparing…" else "Preparando…", REGULAR, 16.0, top + 120 * dp, 0.8)
        // El indeterminado de Material: gira mientras el arco crece y se encoge.
        fun ease(x: Double) = x.coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }
        val cycle = (elapsed % 1332).toDouble()
        val head = 290 * ease(cycle / 666)
        val tail = 290 * ease((cycle - 666) / 666)
        val from = -90 + (elapsed / 1332 % 5) * 216 + 286 * cycle / 1332 + tail
        val r = 18 * dp
        g.stroke = java.awt.BasicStroke((4 * dp).toFloat(), java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_ROUND)
        g.color = ink(color, 1.0)
        g.draw(java.awt.geom.Arc2D.Double(width / 2.0 - r, top + 72 * dp - r, r * 2, r * 2, -from, -maxOf(3.0, head - tail), java.awt.geom.Arc2D.OPEN))
    }

    private companion object {
        private fun font(name: String): java.awt.Font? =
            runCatching { VideoHost::class.java.getResourceAsStream("/$name")!!.use { java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, it) } }.getOrNull()
        val BOLD by lazy { font("roboto_700.ttf") }
        val REGULAR by lazy { font("roboto_400.ttf") }
    }
}
