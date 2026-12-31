package com.shieldstream.tv.home

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.ui.component.SoftBackdropImage
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalHighResBackdrops
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import com.shieldstream.tv.ui.theme.LocalSoftBackdrops
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

// Inicio → fondos: la imagen del título enfocado a pantalla completa y el degradado con el color de la portada.

/**
 * Imagen del título enfocado, a pantalla completa y por detrás de todo. Al cambiar se apaga, y la nueva se enciende
 * cuando ya está cargada. Con [url] a null se apaga.
 */
@Composable
internal fun HomeBackdrop(url: String?) {
    val highRes = LocalHighResBackdrops.current
    val soft = LocalSoftBackdrops.current
    val target = BackdropUrls.fullScreen(url, lightweight = false, highRes = highRes)
    var shown by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf<String?>(null) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(target) {
        val first = shown == null
        if (shown != target) {
            if (!first) alpha.animateTo(0f, tween(90))
            shown = target
        }
        if (target == null) return@LaunchedEffect
        if (!soft) snapshotFlow { loaded }.first { it == target }
        alpha.animateTo(1f, tween(if (first) 120 else 220))
    }
    val canvas = AppColors.Canvas
    val shade = remember(canvas) {
        listOf(
            // Detrás del texto, a la izquierda.
            Brush.horizontalGradient(0f to canvas.copy(alpha = 0.78f), 0.32f to canvas.copy(alpha = 0.5f), 0.62f to Color.Transparent),
            // Menú arriba y filas abajo.
            Brush.verticalGradient(
                0f to canvas.copy(alpha = 0.78f),
                0.1f to canvas.copy(alpha = 0.46f),
                0.22f to Color.Transparent,
                0.45f to Color.Transparent,
                0.76f to canvas.copy(alpha = 0.72f),
                1f to canvas.copy(alpha = 0.94f),
            ),
        )
    }
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }) {
        val current = shown ?: return@Box
        key(current) {
            if (soft) {
                SoftBackdropImage(url = current, modifier = Modifier.fillMaxSize())
            } else {
                AsyncImage(
                    model = current,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onSuccess = { loaded = current },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        shade.forEach { Box(Modifier.fillMaxSize().background(it)) }
    }
}

/** Fondo de la portada y de las categorías: el degradado del tema, teñido con el color de la imagen [tintFrom]. */
@Composable
internal fun TopGradient(visible: Boolean, tintFrom: String?) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(260), label = "topGradient")
    // Negro puro se queda negro y Cristal conserva el color del perfil.
    val tintable = !AppColors.FloatingTopBar && AppColors.BackgroundRaised != AppColors.Canvas && !LocalLightweightUi.current
    val tint = rememberTint(tintFrom.takeIf { tintable })
    val color by animateColorAsState(tint ?: AppColors.BackgroundRaised, tween(600), label = "heroTint")
    val canvas = AppColors.Canvas
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .background(if (tintable) Brush.verticalGradient(0f to color, 0.85f to canvas) else AppColors.ScreenGradient),
    )
}

@Composable
private fun rememberTint(url: String?): Color? {
    val context = LocalContext.current
    val tint by produceState<Color?>(null, url) {
        val small = BackdropUrls.tiny(url)
        value = if (small == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                runCatching {
                    val request = ImageRequest.Builder(context).data(small).size(TINT_WIDTH, TINT_HEIGHT).allowHardware(false).build()
                    (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap?.let(::tintOf)
                }.getOrNull()
            }
        }
    }
    return tint
}

private fun tintOf(bitmap: Bitmap): Color {
    val small = Bitmap.createScaledBitmap(bitmap, TINT_WIDTH, TINT_HEIGHT, true)
    val pixels = IntArray(TINT_WIDTH * TINT_HEIGHT)
    small.getPixels(pixels, 0, TINT_WIDTH, 0, 0, TINT_WIDTH, TINT_HEIGHT)
    return Color(tintFromPixels(pixels))
}

/**
 * Color de una imagen para teñir el fondo: la media de sus píxeles, en la que pesan más los de color vivo, y oscurecida
 * hasta que se lea el menú encima.
 */
internal fun tintFromPixels(pixels: IntArray): Int {
    var r = 0.0
    var g = 0.0
    var b = 0.0
    var total = 0.0
    for (pixel in pixels) {
        val pr = pixel shr 16 and 0xFF
        val pg = pixel shr 8 and 0xFF
        val pb = pixel and 0xFF
        val weight = (maxOf(pr, pg, pb) - minOf(pr, pg, pb)) / 255.0 + 0.04
        r += pr * weight
        g += pg * weight
        b += pb * weight
        total += weight
    }
    if (total == 0.0) return 0xFF000000.toInt()
    val brightest = maxOf(r, g, b, 1.0)
    fun channel(value: Double): Int = (value / brightest * TINT_BRIGHTNESS).toInt().coerceIn(0, 255)
    return 0xFF000000.toInt() or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

private const val TINT_WIDTH = 32
private const val TINT_HEIGHT = 18
private const val TINT_BRIGHTNESS = 74.0
