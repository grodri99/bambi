package com.shieldstream.tv.ui.component

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil.size.Size
import coil.transform.Transformation
import kotlin.math.roundToInt

/**
 * Reduce la imagen por mitades y luego a la medida justa. De un solo salto (320 → 52 px) Android solo mira unos pocos
 * píxeles de cada zona y los bordes quedan dentados.
 */
fun Bitmap.smoothScaledTo(width: Int, height: Int): Bitmap {
    var current = this
    while (current.width >= width * 2 && current.height >= height * 2) {
        current = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
    }
    return if (current.width == width && current.height == height) current else Bitmap.createScaledBitmap(current, width, height, true)
}

/** Para Coil: deja la imagen con el lado corto en [side] píxeles, sin dientes. Las que ya son más pequeñas no se tocan. */
class SmoothDownscale(private val side: Int) : Transformation {
    override val cacheKey: String = "smooth-$side"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val scale = side.toFloat() / minOf(input.width, input.height)
        if (scale >= 1f) return input
        return input.smoothScaledTo((input.width * scale).roundToInt(), (input.height * scale).roundToInt())
    }
}

/** Una imagen cuadrada de la app dibujada bastante más pequeña que el original. */
@Composable
fun SmoothImage(@DrawableRes id: Int, contentDescription: String?, size: Dp, modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    val side = with(LocalDensity.current) { size.roundToPx() }
    val image = remember(id, side) { BitmapFactory.decodeResource(resources, id).smoothScaledTo(side, side).asImageBitmap() }
    Image(bitmap = image, contentDescription = contentDescription, modifier = modifier.size(size))
}
