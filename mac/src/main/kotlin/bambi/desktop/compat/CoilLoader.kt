package coil

import android.content.Context

/** `context.imageLoader` de Coil 2 en Android: aquí es el cargador único de Coil 3 (limpiar caché en Ajustes). */
val Context.imageLoader: coil3.ImageLoader get() = coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)
