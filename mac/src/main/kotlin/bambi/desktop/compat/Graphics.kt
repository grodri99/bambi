package android.graphics

import java.io.ByteArrayInputStream
import java.io.OutputStream
import javax.imageio.ImageIO
import org.jetbrains.skia.Bitmap as SkBitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

/** Bitmap de Android sobre el de Skia: leer píxeles, reducir y guardar como PNG. */
class Bitmap(val skia: SkBitmap) {
    enum class Config { ARGB_8888 }
    enum class CompressFormat { PNG }

    val width: Int get() = skia.width
    val height: Int get() = skia.height
    val config: Config get() = Config.ARGB_8888

    fun getPixel(x: Int, y: Int): Int = skia.getColor(x, y)

    fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        for (row in 0 until height) for (column in 0 until width) {
            pixels[offset + row * stride + column] = skia.getColor(x + column, y + row)
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun copy(config: Config, mutable: Boolean): Bitmap = Bitmap(skia.makeClone())

    @Suppress("UNUSED_PARAMETER")
    fun compress(format: CompressFormat, quality: Int, stream: OutputStream): Boolean {
        val data = Image.makeFromBitmap(skia).use { it.encodeToData(EncodedImageFormat.PNG) } ?: return false
        stream.write(data.bytes)
        return true
    }

    companion object {
        fun createScaledBitmap(source: Bitmap, width: Int, height: Int, filter: Boolean): Bitmap {
            val out = SkBitmap().apply { allocN32Pixels(width, height) }
            out.erase(0)
            Image.makeFromBitmap(source.skia).use { image ->
                Canvas(out).drawImageRect(
                    image,
                    Rect.makeWH(source.width.toFloat(), source.height.toFloat()),
                    Rect.makeWH(width.toFloat(), height.toFloat()),
                    if (filter) SamplingMode.LINEAR else SamplingMode.DEFAULT,
                    null,
                    true,
                )
            }
            return Bitmap(out.setImmutable())
        }
    }
}

object Color {
    /** Tono en grados (0–360), saturación y brillo (0–1), como en Android. */
    fun colorToHSV(color: Int, hsv: FloatArray) {
        java.awt.Color.RGBtoHSB(color shr 16 and 0xFF, color shr 8 and 0xFF, color and 0xFF, hsv)
        hsv[0] *= 360f
    }

    fun HSVToColor(hsv: FloatArray): Int =
        java.awt.Color.HSBtoRGB(hsv[0] / 360f, hsv[1].coerceIn(0f, 1f), hsv[2].coerceIn(0f, 1f))
}

/** Solo lo que usan el servidor de fotos (leer las dimensiones sin decodificar toda la imagen) y las imágenes de la app. */
object BitmapFactory {
    @Suppress("UNUSED_PARAMETER")
    fun decodeResource(resources: android.content.res.Resources, id: Int): Bitmap =
        Bitmap(Image.makeFromEncoded(androidx.compose.ui.res.ResIndex.bytes(id)).use { SkBitmap.makeFromImage(it) })

    class Options {
        var inJustDecodeBounds = false
        var outWidth = 0
        var outHeight = 0
    }

    @Suppress("UNUSED_PARAMETER")
    fun decodeByteArray(data: ByteArray, offset: Int, length: Int, options: Options): Any? {
        val bytes = data.copyOfRange(offset, offset + length)
        runCatching {
            ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { input ->
                val reader = ImageIO.getImageReaders(input).takeIf { it.hasNext() }?.next() ?: return@runCatching
                reader.input = input
                options.outWidth = reader.getWidth(0)
                options.outHeight = reader.getHeight(0)
                reader.dispose()
            }
        }
        if (options.outWidth == 0) {
            // Formatos que ImageIO no conoce (webp): Skia sí.
            runCatching {
                val img = org.jetbrains.skia.Image.makeFromEncoded(bytes)
                options.outWidth = img.width; options.outHeight = img.height
            }
        }
        return null
    }
}
