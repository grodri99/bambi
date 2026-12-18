package android.graphics

import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/** Solo lo que usa el servidor de fotos: leer las dimensiones sin decodificar toda la imagen. */
object BitmapFactory {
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
