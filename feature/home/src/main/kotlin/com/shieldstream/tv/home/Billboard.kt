package com.shieldstream.tv.home

import androidx.compose.animation.core.snap
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.strings.localizedLabel
import com.shieldstream.tv.strings.localizedTitle
import com.shieldstream.tv.ui.theme.LocalHighResBackdrops
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.FeaturedBadge
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.ui.component.AgeRatingBadge
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.ProvidePivotScroll
import com.shieldstream.tv.ui.component.TitleLogo
import com.shieldstream.tv.ui.component.loopingItems
import com.shieldstream.tv.ui.component.rememberLoopingRowState
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.DisplayFont
import kotlinx.coroutines.delay
import java.util.Locale

private val UiLocale: Locale get() = Lang.locale
private val CardShape: androidx.compose.ui.graphics.Shape get() = AppShapes.Card

/**
 * Portada grande del Inicio: los destacados de la semana, que avanzan solos cada 10 s. Al enfocarla el título sube y
 * salen la sinopsis y los botones: ◀ ▶ pasa de Reproducir a Más información y, al salirse por un lado, al destacado
 * de al lado (en bucle). También se reproduce el tráiler mudo.
 */
@Composable
internal fun FeaturedCarousel(
    items: List<FeaturedItem>,
    onOpen: (CatalogItem) -> Unit,
    onPlay: (CatalogItem) -> Unit,
    trailersEnabled: Boolean,
    modifier: Modifier = Modifier,
    /** El destacado que se ve, para teñir el fondo con su color. */
    onCurrent: (FeaturedItem) -> Unit = {},
    /** El foco está en ella o en el menú. Más abajo queda fuera de la vista: no hay que ir cambiando de título. */
    active: Boolean = true,
    /** Sinopsis de cada destacado (en otro idioma si no la hay en español). */
    overview: (CatalogItem) -> String = { it.overview },
) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    if (index >= items.size) index = 0
    var button by rememberSaveable { mutableStateOf(HeroButton.PLAY) }
    var focused by remember { mutableStateOf(false) }
    // Interfaz ligera (Ajustes): sin avance automático ni tráiler para ahorrar trabajo en cajas lentas.
    val lightweightUi = LocalLightweightUi.current
    val current = items[index]
    LaunchedEffect(current) { onCurrent(current) }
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

    // Al moverse entre los botones la cuenta empieza otra vez: que no cambie de título justo al ir a pulsar.
    LaunchedEffect(index, button, items.size, lightweightUi, trailerKey, active) {
        if (active && shouldRotateCarousel(lightweightUi, items.size, trailerKey != null)) {
            delay(BillboardTrailerTiming.ROTATION_MS)
            index = (index + 1) % items.size
        }
    }
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = HeroMargin)
            .clip(CardShape)
            .border(1.5.dp, Color.White.copy(alpha = if (focused) 0.75f else 0.12f), CardShape)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val step = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onPreviewKeyEvent false
                }
                val move = heroMove(index, button, step, items.size)
                index = move.first
                button = move.second
                true
            }
            // Sin foco es un toque en una tablet: abre la ficha.
            .tvClickable { if (focused && button == HeroButton.PLAY) onPlay(current.item) else onOpen(current.item) },
    ) {
        Crossfade(targetState = current, animationSpec = if (lightweightUi) snap() else tween(500), label = "featured") { featured ->
            FeaturedSlide(
                featured = featured,
                trailerKey = trailerKey.takeIf { featured.item.key == current.item.key },
                overview = overview(featured.item),
                focused = focused,
                button = button,
            )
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

internal enum class HeroButton { PLAY, INFO }

/** Destacado y botón a los que se llega con ◀ (-1) o ▶ (1) desde [index] y [button]. */
internal fun heroMove(index: Int, button: HeroButton, step: Int, size: Int): Pair<Int, HeroButton> = when {
    step > 0 && button == HeroButton.PLAY -> index to HeroButton.INFO
    step < 0 && button == HeroButton.INFO -> index to HeroButton.PLAY
    size < 2 -> index to button
    else -> (index + step + size) % size to HeroButton.PLAY
}

@Composable
private fun FeaturedSlide(featured: FeaturedItem, trailerKey: String?, overview: String, focused: Boolean, button: HeroButton) {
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
                    0f to Color.Black.copy(alpha = 0.72f),
                    0.45f to Color.Black.copy(alpha = 0.3f),
                    0.75f to Color.Transparent,
                ),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.6f)
                .padding(start = 18.dp, bottom = 16.dp),
        ) {
            val logo = featured.logoUrl
            if (logo != null) {
                TitleLogo(
                    url = logo,
                    contentDescription = item.title,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier.widthIn(max = 320.dp).heightIn(max = 120.dp),
                )
            } else {
                Text(
                    text = item.title.uppercase(UiLocale),
                    fontFamily = DisplayFont,
                    fontSize = 54.sp,
                    lineHeight = 52.sp,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))
            TitleMeta(
                type = item.type,
                genre = featured.genre,
                year = item.year,
                duration = featured.durationText,
                ageRating = featured.certification,
                rating = item.rating,
            )
            HeroDetails(visible = focused) {
                Column {
                    if (overview.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = overview,
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 14.5.sp,
                            letterSpacing = 0.sp,
                            lineHeight = 20.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 400.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HeroAction(localizedStringResource(StringsR.string.common_play), AppIcons.Play, selected = button == HeroButton.PLAY)
                        HeroAction(localizedStringResource(StringsR.string.home_more_info), null, selected = button == HeroButton.INFO)
                    }
                }
            }
        }
        HighlightChip(
            badge = featured.badge,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 18.dp),
        )
    }
}

/** Sinopsis y botones: al salir empujan el título hacia arriba. */
@Composable
private fun HeroDetails(visible: Boolean, content: @Composable () -> Unit) {
    if (LocalLightweightUi.current) {
        if (visible) content()
        return
    }
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(220), expandFrom = Alignment.Top) + fadeIn(tween(220, delayMillis = 60)),
        exit = shrinkVertically(tween(180), shrinkTowards = Alignment.Top) + fadeOut(tween(90)),
    ) { content() }
}

/** Botón de la portada. El foco lo lleva la portada entera; aquí solo se pinta cuál está elegido. */
@Composable
private fun HeroAction(label: String, icon: ImageVector?, selected: Boolean) {
    val color = if (selected) Color.Black else Color.White
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(42.dp)
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.24f), AppShapes.Pill)
            .padding(start = if (icon != null) 16.dp else 20.dp, end = 20.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, color = color, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

/** "Película • Drama • 2026 • 1 h 37 min  [16+]  ★ 8,6" */
@Composable
internal fun TitleMeta(
    type: MediaType,
    genre: String?,
    year: Int?,
    duration: String?,
    ageRating: String?,
    rating: Float?,
) {
    val text = listOfNotNull(
        if (type == MediaType.TV) localizedStringResource(StringsR.string.home_series) else localizedStringResource(StringsR.string.home_movie),
        genre,
        year?.toString(),
        duration,
    ).joinToString("  •  ")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.5.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        ageRating?.let {
            Spacer(Modifier.width(10.dp))
            AgeRatingBadge(it)
        }
        rating?.takeIf { it > 0f }?.let {
            Spacer(Modifier.width(12.dp))
            Text("★", color = Color(0xFFFFC94A), fontSize = 13.5.sp)
            Spacer(Modifier.width(4.dp))
            Text(
                text = String.format(UiLocale, "%.1f", it),
                color = Color.White,
                fontSize = 13.5.sp,
                letterSpacing = 0.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Aviso sobre la imagen ("Recién llegada", "N.º 2 en series"), con su icono. */
@Composable
internal fun HighlightChip(badge: FeaturedBadge, modifier: Modifier = Modifier, label: String? = null) {
    val (icon, tint) = badgeIcon(badge)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(27.dp)
            .background(Color.Black.copy(alpha = 0.62f), AppShapes.Image)
            .padding(horizontal = 9.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label ?: badge.localizedLabel(),
            color = Color.White,
            fontSize = 12.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** La portada es algo más ancha que las filas. */
private val HeroMargin = 32.dp

private fun badgeIcon(badge: FeaturedBadge): Pair<ImageVector, Color> = when (badge) {
    FeaturedBadge.NEW -> AppIcons.Bolt to AppColors.Accent
    FeaturedBadge.POPULAR -> AppIcons.Trending to Color(0xFFFF8A00)
    FeaturedBadge.RISING -> AppIcons.Trending to Color(0xFFFF8A00)
    FeaturedBadge.SERIES_NOW -> AppIcons.Tv to Color(0xFF4FA3FF)
    FeaturedBadge.MOVIE_NOW -> AppIcons.Movie to Color(0xFF4FA3FF)
    FeaturedBadge.ACCLAIMED -> AppIcons.Star to Color(0xFFFFC94A)
}

/**
 * Categorías: una fila más del Inicio, en bucle, con "¿Qué vemos?", "Tu 2026" y "Reproduce algo" delante.
 * [requester] va en el botón que tenía el foco, para volver a él.
 */
@Composable
internal fun CategoryChips(
    categories: List<Category>,
    onOpen: (Category) -> Unit,
    requester: FocusRequester,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    onSurprise: (() -> Unit)? = null,
    onPlaySomething: (() -> Unit)? = null,
    onWhatToWatch: (() -> Unit)? = null,
    /** «Tu 2026», cuando toca. */
    year: Int? = null,
    onYear: () -> Unit = {},
) = HomeChips(categories, onOpen, onSurprise, onPlaySomething, onWhatToWatch, year, onYear) { chips ->
    CategoryChipsRow(chips, requester, onFocused, modifier)
}

/** Los botones de las categorías, los mismos en todos los temas; [content] los dibuja. */
@Composable
internal fun HomeChips(
    categories: List<Category>,
    onOpen: (Category) -> Unit,
    onSurprise: (() -> Unit)?,
    onPlaySomething: (() -> Unit)?,
    onWhatToWatch: (() -> Unit)?,
    year: Int?,
    onYear: () -> Unit,
    content: @Composable (List<HomeChip>) -> Unit,
) {
    val whatLabel = if (onWhatToWatch != null) localizedStringResource(StringsR.string.what_to_watch) else ""
    val yearLabel = if (year != null) localizedStringResource(StringsR.string.year_cover, year.toString()) else ""
    val playLabel = if (onPlaySomething != null) localizedStringResource(StringsR.string.home_play_something) else ""
    val surpriseLabel = if (onSurprise != null) localizedStringResource(StringsR.string.home_surprise_me) else ""
    val entries = buildList {
        if (onWhatToWatch != null) {
            add(HomeChip("what_to_watch", whatLabel, AppIcons.Bolt, onWhatToWatch))
        }
        if (year != null) {
            add(HomeChip("year", yearLabel, AppIcons.Star, onYear))
        }
        if (onPlaySomething != null) {
            add(HomeChip("play_something", playLabel, AppIcons.Play, onPlaySomething))
        }
        if (onSurprise != null) {
            add(HomeChip("surprise_me", surpriseLabel, AppIcons.Bolt, onSurprise))
        }
        categories.forEach { category ->
            add(HomeChip("category_${category.name}", category.localizedTitle(), null) { onOpen(category) })
        }
    }
    if (entries.isEmpty()) return
    // Si cambian las categorías (Ajustes → Categorías del Inicio), la fila empieza de cero con la lista nueva.
    key(entries.map { it.key }) {
        content(entries)
    }
}

internal data class HomeChip(
    val key: String,
    val label: String,
    val icon: ImageVector?,
    val onClick: () -> Unit,
)

@Composable
private fun CategoryChipsRow(
    chips: List<HomeChip>,
    requester: FocusRequester,
    onFocused: () -> Unit,
    modifier: Modifier,
) {
    val state = rememberLoopingRowState(chips.size)
    var focusedVirtual by rememberSaveable { mutableIntStateOf(state.firstVisibleItemIndex) }
    ProvidePivotScroll(leading = ContentStart) {
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = ContentStart),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier.fillMaxWidth(),
        ) {
            loopingItems(chips) { virtual, _, chip ->
                CategoryChip(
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
private fun CategoryChip(
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = AppShapes.Row
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(ChipHeight)
            .widthIn(min = 122.dp)
            // Sin clip: el fondo se dibuja ya con la forma (ver TopBarItem).
            .background(brush = if (focused) FocusedChip else RestingChip, shape = shape)
            .border(if (focused) 2.5.dp else 1.dp, Color.White.copy(alpha = if (focused) 1f else 0.1f), shape)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(7.dp))
            }
            Text(
                text = label.uppercase(UiLocale),
                fontFamily = DisplayFont,
                fontSize = 21.sp,
                letterSpacing = 0.5.sp,
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}

internal val ChipHeight = 72.dp

private val RestingChip = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.17f), Color.White.copy(alpha = 0.08f)))
private val FocusedChip = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.16f)))
