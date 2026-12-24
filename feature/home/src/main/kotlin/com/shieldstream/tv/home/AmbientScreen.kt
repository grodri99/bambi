package com.shieldstream.tv.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Lang
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

data class AmbientSlide(val item: CatalogItem, val logoUrl: String?)

/** Títulos del salvapantallas: lo que es tendencia (en un perfil infantil, solo infantil), en orden al azar. */
class AmbientSlides @Inject constructor(private val catalog: CatalogRepository) {
    suspend fun items(): List<CatalogItem> =
        runCatching { catalog.trending() }.getOrDefault(emptyList()).filter { it.backdropUrl != null }.shuffled()

    suspend fun slide(item: CatalogItem): AmbientSlide =
        AmbientSlide(item, runCatching { catalog.getDetails(item).logoUrl }.getOrNull())
}

@HiltViewModel
class AmbientViewModel @Inject constructor(val slides: AmbientSlides) : ViewModel()

/**
 * Salvapantallas: un fondo a pantalla completa que cambia cada pocos segundos, con su logo y la hora. El texto cambia de
 * esquina en cada fondo para no marcar la tele, y no hay zooms continuos (en la Shield dan tirones).
 */
@Composable
fun AmbientScreen(slides: AmbientSlides) {
    val context = LocalContext.current
    var current by remember { mutableStateOf<Pair<Int, AmbientSlide>?>(null) }
    LaunchedEffect(slides) {
        var items = emptyList<CatalogItem>()
        while (items.isEmpty()) {
            items = slides.items()
            if (items.isEmpty()) delay(30.seconds)
        }
        var index = 0
        while (true) {
            val next = slides.slide(items[index % items.size])
            // El fondo se baja antes de enseñarlo: nunca se ve a medio cargar.
            listOfNotNull(next.item.backdropUrl, next.logoUrl).forEach { url ->
                context.imageLoader.execute(ImageRequest.Builder(context).data(url).build())
            }
            current = index to next
            index++
            delay(SLIDE)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Crossfade(targetState = current, animationSpec = tween(1_200), label = "ambient") { shown ->
            if (shown == null) return@Crossfade
            val (index, slide) = shown
            val left = index % 2 == 0
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = slide.item.backdropUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
                Column(
                    horizontalAlignment = if (left) Alignment.Start else Alignment.End,
                    modifier = Modifier
                        .align(if (left) Alignment.BottomStart else Alignment.BottomEnd)
                        .padding(horizontal = 56.dp, vertical = 44.dp),
                ) {
                    if (slide.logoUrl != null) {
                        AsyncImage(
                            model = slide.logoUrl,
                            contentDescription = slide.item.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.heightIn(max = 90.dp).widthIn(max = 340.dp),
                        )
                    } else {
                        Text(
                            slide.item.title,
                            color = Color.White,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 460.dp),
                        )
                    }
                    slide.item.year?.let {
                        Spacer(Modifier.height(10.dp))
                        Text(it.toString(), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Clock(Modifier.align(if (left) Alignment.TopEnd else Alignment.TopStart).padding(horizontal = 56.dp, vertical = 40.dp))
            }
        }
    }
}

@Composable
private fun Clock(modifier: Modifier) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5.seconds)
            now = Date()
        }
    }
    Text(
        DateFormat.getTimeInstance(DateFormat.SHORT, Lang.locale).format(now),
        color = Color.White.copy(alpha = 0.9f),
        fontSize = 44.sp,
        fontWeight = FontWeight.Light,
        modifier = modifier,
    )
}

private val SLIDE = 14.seconds
