package coil

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import coil3.toBitmap

/** Lo que las pantallas usan del cargador de Coil 2, sobre el cargador único de Coil 3. */
class ImageLoader internal constructor(private val loader: coil3.ImageLoader) {
    val memoryCache: coil3.memory.MemoryCache? get() = loader.memoryCache
    val diskCache: coil3.disk.DiskCache? get() = loader.diskCache

    suspend fun execute(request: coil3.request.ImageRequest): ImageResult = ImageResult(loader.execute(request).image)
}

/** Resultado con el `drawable` de Coil 2 (Coil 3 da un `image`). */
class ImageResult internal constructor(private val image: coil3.Image?) {
    val drawable: Drawable? get() = image?.let { BitmapDrawable(Bitmap(it.toBitmap())) }
}

val Context.imageLoader: ImageLoader get() = ImageLoader(coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE))
