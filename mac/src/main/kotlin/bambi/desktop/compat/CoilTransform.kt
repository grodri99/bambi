package coil.transform

import android.graphics.Bitmap
import coil.size.Size

interface Transformation {
    val cacheKey: String
    suspend fun transform(input: Bitmap, size: Size): Bitmap
}

/** La misma transformación para Coil 3, que trabaja con el bitmap de Skia. */
internal fun Transformation.toCoil3(): coil3.transform.Transformation {
    val original = this
    return object : coil3.transform.Transformation() {
        override val cacheKey: String get() = original.cacheKey
        override suspend fun transform(input: coil3.Bitmap, size: coil3.size.Size): coil3.Bitmap =
            original.transform(Bitmap(input), size).skia
    }
}
