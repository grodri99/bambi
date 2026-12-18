package com.shieldstream.tv.ui.component

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val SoftWidth = 320
private const val SoftHeight = 180
private const val SoftRadius = 3

/** Fondo desenfocado una sola vez al cargar (en CPU, sobre 320×180); pintarlo luego no cuesta nada. */
@Composable
fun SoftBackdropImage(url: String, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, url) {
        value = withContext(Dispatchers.Default) { runCatching { soften(url) }.getOrNull() }
    }
    bitmap?.let { Image(it, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop) }
}

private suspend fun soften(url: String): ImageBitmap? {
    val ctx = PlatformContext.INSTANCE
    val request = ImageRequest.Builder(ctx).data(url).size(SoftWidth, SoftHeight).build()
    val result = SingletonImageLoader.get(ctx).execute(request) as? SuccessResult ?: return null
    val source = result.image.toBitmap()
    val w = SoftWidth
    val h = (source.height * SoftWidth.toFloat() / source.width).toInt().coerceAtLeast(1)
    val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
    val scaled = Bitmap().apply { allocPixels(info) }
    org.jetbrains.skia.Canvas(scaled).drawImageRect(
        org.jetbrains.skia.Image.makeFromBitmap(source),
        org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()),
    )
    val bytes = scaled.readPixels(info) ?: return null
    val pixels = IntArray(w * h)
    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(pixels)
    boxBlur(pixels, w, h, SoftRadius)
    val out = ByteArray(bytes.size)
    ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(pixels)
    val blurred = Bitmap().apply { allocPixels(info); installPixels(info, out, w * 4) }
    return org.jetbrains.skia.Image.makeFromBitmap(blurred).toComposeImageBitmap()
}

internal fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3) {
    if (radius <= 0 || width <= 0 || height <= 0) return
    val scratch = IntArray(pixels.size)
    repeat(passes) {
        blurLine(pixels, scratch, lines = height, length = width, lineStride = width, step = 1, radius = radius)
        blurLine(scratch, pixels, lines = width, length = height, lineStride = 1, step = width, radius = radius)
    }
}

private fun blurLine(src: IntArray, dst: IntArray, lines: Int, length: Int, lineStride: Int, step: Int, radius: Int) {
    val window = radius * 2 + 1
    val last = length - 1
    for (line in 0 until lines) {
        val base = line * lineStride
        var a = 0; var r = 0; var g = 0; var b = 0
        for (k in -radius..radius) {
            val p = src[base + k.coerceIn(0, last) * step]
            a += p ushr 24; r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
        }
        for (i in 0..last) {
            dst[base + i * step] = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
            val out = src[base + (i - radius).coerceIn(0, last) * step]
            val enter = src[base + (i + radius + 1).coerceIn(0, last) * step]
            a += (enter ushr 24) - (out ushr 24)
            r += ((enter shr 16) and 0xFF) - ((out shr 16) and 0xFF)
            g += ((enter shr 8) and 0xFF) - ((out shr 8) and 0xFF)
            b += (enter and 0xFF) - (out and 0xFF)
        }
    }
}
