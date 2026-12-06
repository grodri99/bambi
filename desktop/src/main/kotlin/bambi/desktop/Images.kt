package bambi.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jetbrains.skia.Image as SkiaImage
import java.util.concurrent.ConcurrentHashMap

object TmdbImages {
    fun poster(path: String?): String? = path?.let { "https://image.tmdb.org/t/p/w342$it" }
    fun backdrop(path: String?): String? = path?.let { "https://image.tmdb.org/t/p/w1280$it" }
    fun still(path: String?): String? = path?.let { "https://image.tmdb.org/t/p/w300$it" }
}

private object ImageCache {
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    suspend fun load(url: String): ImageBitmap? {
        cache[url]?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(url).build()
                Net.client.newCall(request).execute().use { response ->
                    response.body?.bytes()?.let { SkiaImage.makeFromEncoded(it).toComposeImageBitmap() }
                }
            }.getOrNull()
        }
        if (bitmap != null) cache[url] = bitmap
        return bitmap
    }
}

/** Imagen de internet con marcador gris mientras carga. */
@Composable
fun RemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = if (url == null) null else ImageCache.load(url)
    }
    Box(modifier.background(Color(0xFF1E1E26))) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
