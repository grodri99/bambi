package coil.compose

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImageScope

/** Modelos de Android que Coil 3 no conoce se traducen aquí. */
private fun mapModel(model: Any?): Any? = when (model) {
    is android.net.Uri -> model.toString()
    is String -> model.takeIf { it.isNotBlank() }
    else -> model
}

private const val ASSET_PREFIX = "file:///android_asset/"

private fun assetBytes(model: Any?): ByteArray? {
    val path = (model as? String)?.takeIf { it.startsWith(ASSET_PREFIX) }?.removePrefix(ASSET_PREFIX) ?: return null
    return runCatching { android.content.res.AssetManager().open(path).use { it.readBytes() } }.getOrNull()
}

/** Estado de Coil 2 al terminar de cargar: `state.result.drawable`. */
class SuccessState internal constructor(val result: coil.ImageResult)

@Composable
fun AsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    contentScale: ContentScale = ContentScale.Fit,
    alpha: Float = 1f,
    colorFilter: ColorFilter? = null,
    onSuccess: ((SuccessState) -> Unit)? = null,
) {
    val asset = remember(model) { (model as? String)?.startsWith(ASSET_PREFIX) == true }
    if (asset) {
        val bmp = remember(model) {
            assetBytes(model)?.let { runCatching { org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() }
        }
        if (bmp != null) Image(bmp, contentDescription, modifier, alignment, contentScale, alpha, colorFilter)
        return
    }
    coil3.compose.AsyncImage(
        model = mapModel(model),
        contentDescription = contentDescription,
        modifier = modifier,
        alignment = alignment,
        contentScale = contentScale,
        alpha = alpha,
        colorFilter = colorFilter,
        onSuccess = onSuccess?.let { done -> { state -> done(SuccessState(coil.ImageResult(state.result.image))) } },
    )
}

@Composable
fun SubcomposeAsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    contentScale: ContentScale = ContentScale.Fit,
    loading: (@Composable () -> Unit)? = null,
    error: (@Composable () -> Unit)? = null,
) {
    val l: (@Composable SubcomposeAsyncImageScope.(AsyncImagePainter.State.Loading) -> Unit)? = loading?.let { f -> { _ -> f() } }
    val e: (@Composable SubcomposeAsyncImageScope.(AsyncImagePainter.State.Error) -> Unit)? = error?.let { f -> { _ -> f() } }
    coil3.compose.SubcomposeAsyncImage(
        model = mapModel(model),
        contentDescription = contentDescription,
        modifier = modifier,
        loading = l,
        error = e,
        alignment = alignment,
        contentScale = contentScale,
    )
}
