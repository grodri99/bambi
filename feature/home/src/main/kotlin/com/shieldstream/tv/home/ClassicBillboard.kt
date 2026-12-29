package com.shieldstream.tv.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import coil.compose.AsyncImage
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.TitleFacts
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AgeRatingBadge
import com.shieldstream.tv.ui.component.ProvidePivotScroll
import com.shieldstream.tv.ui.component.SoftBackdropImage
import com.shieldstream.tv.ui.component.TitleLogo
import com.shieldstream.tv.ui.component.loopingItems
import com.shieldstream.tv.ui.component.rememberLoopingRowState
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.ui.theme.DisplayFont
import com.shieldstream.tv.ui.theme.LocalHighResBackdrops
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import com.shieldstream.tv.ui.theme.LocalSoftBackdrops
import kotlinx.coroutines.delay

// Tema Clásico → la portada: el destacado grande, los botones de categoría y los datos del título de las filas.

/**
 * Portada grande del Inicio: los destacados de la semana. ◀ ▶ cambia de destacado (en bucle) y además
 * avanza solo cada 10 s. OK abre la ficha. Con la portada enfocada se reproduce el tráiler mudo.
 */
@Composable
internal fun ClassicCarousel(
    items: List<FeaturedItem>,
    onOpen: (CatalogItem) -> Unit,
    trailersEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    if (index >= items.size) index = 0
    var focused by remember { mutableStateOf(false) }
    // Interfaz ligera (Ajustes): sin avance automático ni tráiler para ahorrar trabajo en cajas lentas.
    val lightweightUi = LocalLightweightUi.current
    val current = items[index]
    // Con la app en segundo plano (botón Home) el WebView se para y se destruye.
    val inForeground by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = inForeground.isAtLeast(Lifecycle.State.RESUMED)

    // Clave del tráiler en curso. Se limpia al cambiar de destacado, al perder el foco o al salir de la app.
    val trailerState = remember { mutableStateOf<String?>(null) }
    val trailerKey = trailerState.value
    val scope = rememberCoroutineScope()
    val trailerSession = remember(scope) {
        BillboardTrailerSession(scope) { trailerState.value = it }
    }
    LaunchedEffect(index, focused, trailersEnabled, lightweightUi, resumed, current.trailerKey) {
        trailerSession.request(
            trailerToPlay(current.trailerKey, trailersEnabled, lightweightUi, focused, resumed),
        )
    }
    DisposableEffect(trailerSession) {
        onDispose { trailerSession.dispose() }
    }

    LaunchedEffect(index, items.size, lightweightUi, trailerKey) {
        if (shouldRotateCarousel(lightweightUi, items.size, trailerKey != null)) {
            delay(BillboardTrailerTiming.ROTATION_MS)
            index = (index + 1) % items.size
        }
    }
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp)
            .clip(AppShapes.Card)
            .border(if (focused) 3.dp else 0.dp, if (focused) Color.White else Color.Transparent, AppShapes.Card)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || items.size < 2) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        index = (index - 1 + items.size) % items.size
                        true
                    }
                    Key.DirectionRight -> {
                        index = (index + 1) % items.size
                        true
                    }
                    else -> false
                }
            }
            .tvClickable { onOpen(current.item) },
    ) {
        Crossfade(targetState = current, animationSpec = tween(500), label = "featured") { featured ->
            ClassicSlide(featured, trailerKey = trailerKey.takeIf { featured.item.key == current.item.key })
        }
        if (items.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            ) {
                items.indices.forEach { i ->
                    Box(
                        Modifier
                            .size(width = if (i == index) 18.dp else 6.dp, height = 6.dp)
                            // Forma en el propio fondo (sin clip): el punto activo cambia de ancho y en la Shield
                            // el recorte no se actualizaba al cambiar de tamaño → salían cuadrados.
                            .background(if (i == index) Color.White else Color.White.copy(alpha = 0.4f), CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun ClassicSlide(featured: FeaturedItem, trailerKey: String?) {
    val item = featured.item
    Box(Modifier.fillMaxSize().background(AppColors.Placeholder)) {
        AsyncImage(
            model = BackdropUrls.fullScreen(
                url = item.backdropUrl,
                lightweight = LocalLightweightUi.current,
                highRes = LocalHighResBackdrops.current,
            ),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Encima del arte y debajo del texto: el vídeo entra con fundido cuando el reproductor ya carga.
        if (trailerKey != null) {
            key(trailerKey) {
                TrailerPreview(videoKey = trailerKey, modifier = Modifier.fillMaxSize())
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.85f),
                    0.45f to Color.Black.copy(alpha = 0.35f),
                    0.75f to Color.Transparent,
                ),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.6f)
                .padding(start = 32.dp, bottom = 28.dp),
        ) {
            if (featured.logoUrl != null) {
                TitleLogo(
                    url = featured.logoUrl.orEmpty(),
                    contentDescription = item.title,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier.widthIn(max = 320.dp).heightIn(max = 120.dp),
                )
            } else {
                Text(
                    text = item.title.uppercase(Lang.locale),
                    fontFamily = DisplayFont,
                    fontSize = 54.sp,
                    lineHeight = 52.sp,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(14.dp))
            ClassicMetaLine(featured)
        }
        HighlightChip(
            badge = featured.badge,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 28.dp),
        )
    }
}

/** "Película • Drama • 2026 • 1 h 37 min  [16+]  ★ 8,6" */
@Composable
private fun ClassicMetaLine(featured: FeaturedItem) {
    val item = featured.item
    val text = listOfNotNull(
        if (item.type == MediaType.TV) localizedStringResource(StringsR.string.home_series) else localizedStringResource(StringsR.string.home_movie),
        featured.genre,
        item.year?.toString(),
        featured.durationText,
    ).joinToString("  •  ")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        )
        featured.certification?.let { cert ->
            Spacer(Modifier.width(10.dp))
            AgeRatingBadge(cert)
        }
        item.rating?.takeIf { it > 0f }?.let { rating ->
            Spacer(Modifier.width(12.dp))
            Text("★", color = Color(0xFFFFC94A), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(4.dp))
            Text(
                text = String.format(Lang.locale, "%.1f", rating),
                color = Color.White,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
        }
    }
}

@Composable
internal fun ClassicChipsRow(
    chips: List<HomeChip>,
    requester: FocusRequester,
    onUp: () -> Unit,
    onFocused: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier,
) {
    val state = rememberLoopingRowState(chips.size)
    var focusedVirtual by rememberSaveable { mutableIntStateOf(state.firstVisibleItemIndex) }
    ProvidePivotScroll(leading = 28.dp) {
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionDown -> onDown()
                        Key.DirectionUp -> onUp()
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                },
        ) {
            loopingItems(chips) { virtual, _, chip ->
                ClassicChip(
                    label = chip.label,
                    icon = chip.icon,
                    onClick = chip.onClick,
                    onFocused = {
                        focusedVirtual = virtual
                        onFocused()
                    },
                    modifier = if (virtual == focusedVirtual) Modifier.focusRequester(requester) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun ClassicChip(
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.07f else 1f, label = "chipScale")
    val shape = AppShapes.Field
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(48.dp)
            .widthIn(min = 132.dp)
            // Sin clip: el fondo se dibuja ya con la forma (ver TopBarItem).
            .background(
                shape = shape,
                brush = if (focused) {
                    Brush.verticalGradient(listOf(Color.White, Color.White))
                } else {
                    AppColors.Chip
                },
            )
            .border(1.dp, Color.White.copy(alpha = if (focused) 0f else 0.12f), shape)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 22.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = label.uppercase(Lang.locale),
            fontFamily = DisplayFont,
            fontSize = 25.sp,
            letterSpacing = 0.6.sp,
            color = if (focused) Color.Black else Color.White,
            maxLines = 1,
        )
        }
    }
}

/** Backdrop del título enfocado, arriba a la derecha, fundido a negro por la izquierda y por abajo. */
@Composable
internal fun ClassicBackdrop(item: CatalogItem) {
    Box(Modifier.fillMaxSize()) {
        val area = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.74f).fillMaxHeight(0.70f)
        val url = BackdropUrls.fullScreen(item.backdropUrl, lightweight = false, highRes = LocalHighResBackdrops.current)
        Crossfade(targetState = url, animationSpec = tween(450), label = "heroBackdrop", modifier = area) { u ->
            if (u != null) {
                if (LocalSoftBackdrops.current) {
                    SoftBackdropImage(url = u, modifier = Modifier.fillMaxSize())
                } else {
                    AsyncImage(
                        model = u,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        Box(
            area.background(
                Brush.horizontalGradient(
                    0f to AppColors.Canvas,
                    0.30f to AppColors.Canvas.copy(alpha = 0.55f),
                    0.65f to Color.Transparent,
                ),
            ),
        )
        Box(
            area.background(
                Brush.verticalGradient(
                    0.45f to Color.Transparent,
                    1f to AppColors.Canvas,
                ),
            ),
        )
    }
}

@Composable
internal fun ClassicHeroInfo(item: CatalogItem, facts: TitleFacts? = null) {
    Column {
        Text(
            text = item.title,
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = metaLine(item),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color(0xFF46D369),
                maxLines = 1,
            )
            // Detrás de lo que ya estaba: si llega un poco más tarde, nada se mueve de sitio.
            facts?.ageRating?.let {
                Spacer(Modifier.width(12.dp))
                AgeRatingBadge(it)
            }
            listOfNotNull(facts?.duration).plus(facts?.genres.orEmpty().take(2)).joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.overview.ifBlank { facts?.overview.orEmpty() },
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 520.dp),
        )
    }
}

@Composable
private fun metaLine(item: CatalogItem): String = buildList {
    add(if (item.type == MediaType.TV) localizedStringResource(StringsR.string.home_series) else localizedStringResource(StringsR.string.home_movie))
    item.year?.let { add(it.toString()) }
    item.rating?.takeIf { it > 0f }?.let { add("★ " + String.format(Lang.locale, "%.1f", it)) }
}.joinToString("  ·  ")

@Composable
internal fun ColumnScope.ClassicSkeleton() {
    val alpha = delayedSkeletonAlpha() * skeletonPulse()
    Box(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .graphicsLayer { this.alpha = alpha }
            .background(Brush.verticalGradient(listOf(AppColors.BackgroundRaised, AppColors.Background))),
    ) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 40.dp)) {
            Box(Modifier.width(320.dp).height(42.dp).background(SkeletonColor, AppShapes.Badge))
            Spacer(Modifier.height(14.dp))
            Box(Modifier.width(340.dp).height(16.dp).background(SkeletonColor, AppShapes.Badge))
            Spacer(Modifier.height(18.dp))
            Box(Modifier.width(126.dp).height(36.dp).background(SkeletonColor, AppShapes.Pill))
        }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 48.dp, top = 10.dp, bottom = 16.dp)
            .graphicsLayer { this.alpha = alpha },
    ) {
        repeat(8) { index ->
            Box(
                Modifier
                    .width((104 + (index % 3) * 18).dp)
                    .height(40.dp)
                    .background(SkeletonColor, AppShapes.Pill),
            )
        }
    }
}
