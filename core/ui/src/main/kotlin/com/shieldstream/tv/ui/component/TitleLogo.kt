package com.shieldstream.tv.ui.component

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.util.concurrent.ConcurrentHashMap

/** Logos ya mirados: si son oscuros. */
private val darkLogos = ConcurrentHashMap<String, Boolean>()

/** Logo de un título sobre una imagen. Los que son casi negros, hechos para fondos claros, se pintan en blanco. */
@Composable
fun TitleLogo(url: String, contentDescription: String?, alignment: Alignment, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Sin bitmap "hardware": hay que poder leer sus píxeles.
    val request = remember(url) { ImageRequest.Builder(context).data(url).allowHardware(false).build() }
    var dark by remember(url) { mutableStateOf(darkLogos[url] ?: false) }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        alignment = alignment,
        colorFilter = if (dark) ColorFilter.tint(Color.White) else null,
        onSuccess = { state ->
            dark = darkLogos.getOrPut(url) {
                runCatching { (state.result.drawable as? BitmapDrawable)?.bitmap?.let(::isDark) }.getOrNull() ?: false
            }
        },
        modifier = modifier,
    )
}

private fun isDark(bitmap: Bitmap): Boolean {
    val pixels = ArrayList<Int>(SAMPLES * SAMPLES)
    for (y in 0 until SAMPLES) for (x in 0 until SAMPLES) {
        pixels += bitmap.getPixel(x * bitmap.width / SAMPLES, y * bitmap.height / SAMPLES)
    }
    return isDarkLogo(pixels.toIntArray())
}

/** Casi todo lo que se ve (no transparente) es demasiado oscuro para leerse sobre una imagen oscurecida. */
internal fun isDarkLogo(pixels: IntArray): Boolean {
    var visible = 0
    var dark = 0
    for (pixel in pixels) {
        if (pixel ushr 24 < 0x80) continue
        visible++
        val r = pixel shr 16 and 0xFF
        val g = pixel shr 8 and 0xFF
        val b = pixel and 0xFF
        val luminance = 0.299 * r + 0.587 * g + 0.114 * b
        // Un rojo o un azul vivos también son "oscuros", pero se leen: solo cuentan los negros y los grises apagados.
        val muted = maxOf(r, g, b) - minOf(r, g, b) < 60
        if (luminance < 40 || (muted && luminance < 105)) dark++
    }
    return visible > 0 && dark >= visible * 0.92
}

/** Muestras por lado: se leen en el hilo principal, una vez por logo. */
private const val SAMPLES = 24
