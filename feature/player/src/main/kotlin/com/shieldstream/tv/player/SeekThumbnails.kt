package com.shieldstream.tv.player

import androidx.media3.common.Format
import androidx.media3.exoplayer.ExoPlayer
import coil.imageLoader
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.common.Effect
import androidx.media3.common.MimeTypes
import androidx.media3.effect.SingleColorLut
import com.shieldstream.tv.player.thumbs.ThumbFrameExtractor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal const val THUMB_SLOT_MS = 10_000L

private const val THUMB_HEIGHT_PX = 216

private const val CACHE_BYTES = 24 * 1024 * 1024

private const val IDLE_RELEASE_MS = 30_000L

@OptIn(UnstableApi::class)
internal class SeekThumbnails(
    context: Context,
    uri: Uri,
    pqHdr: Boolean,
    /** De quien las abre: al volver a mover la barra siguen ahí las ya sacadas. */
    private val cache: LruCache<Long, Bitmap>,
) {

    private val extractor = ThumbFrameExtractor(
        context,
        ThumbFrameExtractor.Configuration.Builder()
            .setSeekParameters(SeekParameters.CLOSEST_SYNC)
            .setMediaCodecSelector(HardwareWithoutDolbyVision)
            .build(),
    )

    private val failed = HashSet<Long>()
    private var consecutiveFailures = 0
    private var released = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var worker: Job? = null

    private var wanted: List<Long> = emptyList()

    var version by mutableIntStateOf(0)
        private set

    var broken by mutableStateOf(false)
        private set

    init {
        val effects = buildList<Effect> {
            add(Presentation.createForHeight(THUMB_HEIGHT_PX))
            if (pqHdr) add(PqToSdr.lut)
        }
        extractor.setMediaItem(MediaItem.fromUri(uri), effects)
    }

    fun get(slot: Long): Bitmap? = cache.get(slot)

    fun want(slots: List<Long>) {
        wanted = slots
        if (worker?.isActive != true && !released && !broken) worker = scope.launch { work() }
    }

    private suspend fun work() {
        while (!released && !broken) {
            val slot = wanted.firstOrNull { cache.get(it) == null && it !in failed } ?: return
            val result = withTimeoutOrNull(FRAME_TIMEOUT_MS) { frameAt(slot * THUMB_SLOT_MS) }
            if (released) return
            when {
                result == null -> {
                    Log.w(TAG, "Fotograma ${slot * THUMB_SLOT_MS} ms: sin respuesta en $FRAME_TIMEOUT_MS ms")
                    broken = true
                }
                result.isSuccess -> {
                    cache.put(slot, result.getOrThrow())
                    consecutiveFailures = 0
                    version++
                }
                else -> {
                    failed += slot
                    if (++consecutiveFailures >= MAX_FAILURES) {
                        Log.w(TAG, "Sin miniaturas para este archivo (fallan $MAX_FAILURES seguidas)")
                        broken = true
                    }
                }
            }
        }
    }

    private suspend fun frameAt(positionMs: Long): Result<Bitmap> = suspendCancellableCoroutine { cont ->
        val future = extractor.getFrame(positionMs)
        future.addListener(
            {
                val result = runCatching { future.get().bitmap }
                    .onFailure { Log.w(TAG, "Fotograma $positionMs ms: ${it.cause?.message ?: it.message}") }
                if (cont.isActive) cont.resume(result)
            },
            MoreExecutors.directExecutor(),
        )
    }

    fun release() {
        if (released) return
        released = true
        scope.cancel()
        runCatching { extractor.release() }
    }

    companion object {
        private const val TAG = "SeekThumbs"
        private const val FRAME_TIMEOUT_MS = 8_000L
        private const val MAX_FAILURES = 3

        fun newCache(): LruCache<Long, Bitmap> = object : LruCache<Long, Bitmap>(CACHE_BYTES) {
            override fun sizeOf(key: Long, value: Bitmap): Int = value.byteCount
        }
    }
}

@UnstableApi
internal val HardwareWithoutDolbyVision = MediaCodecSelector { mimeType, secure, tunneling ->
    if (mimeType == MimeTypes.VIDEO_DOLBY_VISION) MediaCodecSelector.DEFAULT.getDecoderInfos(MimeTypes.VIDEO_H265, secure, tunneling)
    else MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
}

@OptIn(UnstableApi::class)
internal object PqToSdr {
    private const val SIZE = 33
    private const val M1 = 0.1593017578125
    private const val M2 = 78.84375
    private const val C1 = 0.8359375
    private const val C2 = 18.8515625
    private const val C3 = 18.6875
    private const val REF_NITS = 100.0
    private const val WHITE = 1000.0 / REF_NITS

    val lut: SingleColorLut by lazy {
        val step = 1.0 / (SIZE - 1)
        SingleColorLut.createFromCube(
            Array(SIZE) { r -> Array(SIZE) { g -> IntArray(SIZE) { b -> map(r * step, g * step, b * step) } } },
        )
    }

    private fun pqToNits(signal: Double): Double {
        val p = signal.coerceIn(0.0, 1.0).pow(1.0 / M2)
        return (max(p - C1, 0.0) / (C2 - C3 * p)).pow(1.0 / M1) * 10_000.0
    }

    private fun map(r: Double, g: Double, b: Double): Int {
        val rl = pqToNits(r)
        val gl = pqToNits(g)
        val bl = pqToNits(b)
        val y = 0.2627 * rl + 0.6780 * gl + 0.0593 * bl
        if (y <= 0.0) return android.graphics.Color.BLACK
        val x = y / REF_NITS
        val scale = (x * (1 + x / (WHITE * WHITE)) / (1 + x)) / x / REF_NITS
        val r2 = rl * scale
        val g2 = gl * scale
        val b2 = bl * scale
        fun out(v: Double) = (v.coerceIn(0.0, 1.0).pow(1 / 2.2) * 255).roundToInt()
        return android.graphics.Color.rgb(
            out(1.6605 * r2 - 0.5876 * g2 - 0.0728 * b2),
            out(-0.1246 * r2 + 1.1329 * g2 - 0.0083 * b2),
            out(-0.0182 * r2 - 0.1006 * g2 + 1.1187 * b2),
        )
    }
}

/**
 * Las miniaturas abren un segundo decodificador de vídeo mientras el principal está en pausa. En algunas TV box eso
 * tumba el proceso entero (falta de memoria o el decodificador) y desde dentro no se puede evitar, así que se deja una
 * marca al abrirlas y se quita al cerrarlas: si al volver sigue ahí, la app murió con ellas abiertas.
 */
internal class ThumbnailGuard(context: Context) {
    private val prefs = context.getSharedPreferences("seek_thumbnails_guard", Context.MODE_PRIVATE)

    // commit y no apply: tiene que estar en el disco antes de abrir el decodificador.
    fun opening() {
        prefs.edit().putBoolean(OPEN, true).commit()
    }

    fun closed() = prefs.edit().remove(OPEN).apply()

    /** True (una sola vez) si la app se cerró de golpe con las miniaturas abiertas. */
    fun consumeCrash(): Boolean = prefs.getBoolean(OPEN, false).also { if (it) closed() }

    private companion object {
        const val OPEN = "open"
    }
}

/** El aparato admite a la vez otro decodificador de [mimeType] (muchas cajas baratas solo tienen uno). */
@OptIn(UnstableApi::class)
private fun canDecodeTwice(mimeType: String?): Boolean = mimeType == null || runCatching {
    HardwareWithoutDolbyVision.getDecoderInfos(mimeType, false, false).firstOrNull()?.let { it.maxSupportedInstances != 1 } ?: false
}.getOrDefault(true)

/** Lo que hay que saber del vídeo para sacarle miniaturas. */
internal data class ThumbnailSource(val uri: Uri, val pqHdr: Boolean, val format: Format)

/**
 * Abre y cierra las miniaturas de la barra. Hasta 1080p siguen abiertas un rato por si se vuelve a mover; en 4K usan el
 * decodificador de la película ([VideoDecoderLoan]) y se lo devuelven en cuanto se suelta la barra.
 */
@OptIn(UnstableApi::class)
internal class SeekThumbnailsHost(
    private val context: Context,
    private val source: ThumbnailSource,
    private val player: ExoPlayer,
    private val view: () -> BambiPlayerView?,
) {
    var thumbs by mutableStateOf<SeekThumbnails?>(null)
        private set

    private val guard = ThumbnailGuard(context.applicationContext)
    private val cache = SeekThumbnails.newCache()
    private val borrows = VideoDecoderLoan.neededFor(source.format)
    private var loan: VideoDecoderLoan? = null

    /** Cambia al cerrar: lo que estuviera abriéndose se da por cancelado. */
    private var session = 0

    suspend fun open() {
        if (thumbs != null) return
        val current = ++session
        // Un toque suelto y OK no necesita miniaturas: no se molesta a la película.
        if (borrows) delay(BORROW_DELAY_MS)
        if (current != session) return
        // Lo que pesa (tabla de color, consulta de decodificadores), fuera de la interfaz.
        val mimeType = source.format.sampleMimeType
        val allowed = withContext(Dispatchers.IO) {
            if (source.pqHdr) PqToSdr.lut
            canDecodeTwice(mimeType)
        }
        if (current != session) return
        if (!allowed) {
            Log.i(TAG, "Un solo decodificador de $mimeType: sin miniaturas")
            return
        }
        if (borrows) {
            // Las carátulas de Inicio guardadas en memoria no se ven desde aquí y vuelven del disco.
            context.imageLoader.memoryCache?.clear()
            loan = VideoDecoderLoan(player, view())
            loan?.take()
            if (current != session) return
        }
        // Lo que deja libre la película tarda un poco en volver al sistema.
        var fits = DecoderMemory.fits(context, source.format)
        val giveUpAt = SystemClock.elapsedRealtime() + if (borrows) MEMORY_WAIT_MS else 0L
        while (!fits && SystemClock.elapsedRealtime() < giveUpAt) {
            delay(MEMORY_POLL_MS)
            if (current != session) return
            fits = DecoderMemory.fits(context, source.format)
        }
        if (!fits) {
            close()
            return
        }
        withContext(Dispatchers.IO) { guard.opening() }
        if (current != session) {
            guard.closed()
            return
        }
        thumbs = runCatching { SeekThumbnails(context, source.uri, source.pqHdr, cache) }
            .onFailure {
                Log.w(TAG, "No se pudo crear el extractor: ${it.message}")
                close()
            }
            .getOrNull()
    }

    /** Se ha soltado la barra. Hay que llamarlo antes de seguir con la película, que necesita su decodificador. */
    fun scrubEnded() {
        if (borrows) close()
    }

    suspend fun closeWhenIdle() {
        if (!borrows) delay(IDLE_RELEASE_MS)
        close()
    }

    fun close() {
        session++
        thumbs?.release()
        thumbs = null
        loan?.giveBack()
        loan = null
        guard.closed()
    }

    private companion object {
        const val TAG = "SeekThumbs"
        const val BORROW_DELAY_MS = 250L
        const val MEMORY_WAIT_MS = 1_200L
        const val MEMORY_POLL_MS = 100L
    }
}

@Composable
internal fun rememberSeekThumbnails(
    player: ExoPlayer?,
    source: ThumbnailSource?,
    active: Boolean,
    view: () -> BambiPlayerView?,
): SeekThumbnailsHost? {
    val context = LocalContext.current
    val host = remember(player, source) {
        if (player == null || source == null) null else SeekThumbnailsHost(context, source, player, view)
    }
    LaunchedEffect(host, active) {
        if (active) host?.open() else host?.closeWhenIdle()
    }
    // Al salir a Inicio con la barra abierta nadie las cerraba: con la app parada, Compose no avisa.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { host?.close() }
    DisposableEffect(host) {
        onDispose { host?.close() }
    }
    return host
}

@Composable
internal fun SeekThumbnailStrip(
    thumbs: SeekThumbnails?,
    targetMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val lastSlot = (durationMs / THUMB_SLOT_MS).coerceAtLeast(0L)
    val center = (targetMs / THUMB_SLOT_MS).coerceIn(0L, lastSlot)
    val slots = (-2..2).map { center + it }
    LaunchedEffect(thumbs, center) {
        thumbs?.want(listOf(0, -1, 1, -2, 2).map { center + it }.filter { it in 0..lastSlot })
    }
    val version = thumbs?.version
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = formatTime(targetMs),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(50))
                .padding(horizontal = 14.dp, vertical = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().wrapContentWidth(unbounded = true),
        ) {
            slots.forEach { slot ->
                val isCenter = slot == center
                ThumbCard(
                    bitmap = if (slot in 0..lastSlot) thumbs?.get(slot) else null,
                    label = if (slot in 0..lastSlot && !isCenter) formatTime(slot * THUMB_SLOT_MS) else null,
                    visible = slot in 0..lastSlot,
                    highlighted = isCenter,
                    loading = thumbs != null && thumbs.broken.not() && version != null,
                )
            }
        }
    }
}

@Composable
private fun ThumbCard(bitmap: Bitmap?, label: String?, visible: Boolean, highlighted: Boolean, loading: Boolean) {
    val width = if (highlighted) 256.dp else 216.dp
    val height = width * 9 / 16
    if (!visible) {
        Spacer(Modifier.size(width, height))
        return
    }
    val shape = AppShapes.Image
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width, height)
            .clip(shape)
            .background(AppColors.Dialog)
            .border(if (highlighted) 2.dp else 1.dp, if (highlighted) Color.White else Color.White.copy(alpha = 0.15f), shape),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (label != null) {
            Text(label, color = Color.White.copy(alpha = if (loading) 0.35f else 0.6f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

internal fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
