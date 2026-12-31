package coil.request

import android.content.Context
import coil.transform.Transformation
import coil.transform.toCoil3
import coil3.request.transformations

/** Peticiones de imagen de Coil 2: el constructor es el mismo y devuelve la petición de Coil 3. */
object ImageRequest {
    class Builder(@Suppress("UNUSED_PARAMETER") context: Context) {
        private val request = coil3.request.ImageRequest.Builder(coil3.PlatformContext.INSTANCE)

        fun data(data: Any?) = apply { request.data(data) }
        fun size(pixels: Int) = apply { request.size(pixels) }
        fun size(width: Int, height: Int) = apply { request.size(width, height) }
        fun scale(scale: coil3.size.Scale) = apply { request.scale(scale) }
        fun transformations(vararg transformations: Transformation) = apply { request.transformations(transformations.map { it.toCoil3() }) }
        fun precision(precision: coil3.size.Precision) = apply { request.precision(precision) }
        fun memoryCacheKey(key: String) = apply { request.memoryCacheKey(key) }

        /** Los bitmaps «hardware» solo existen en Android. */
        @Suppress("UNUSED_PARAMETER")
        fun allowHardware(enable: Boolean) = this
        fun build(): coil3.request.ImageRequest = request.build()
    }
}
