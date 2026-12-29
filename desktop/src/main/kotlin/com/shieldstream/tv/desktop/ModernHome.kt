package com.shieldstream.tv.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.BackdropUrls
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.TitleFacts
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * El Inicio nuevo, como el de la tele: una sola página con la portada y las filas seguidas. Al bajar, arriba se quedan
 * el logo, los datos y la sinopsis del título que se mira, con su imagen a pantalla completa detrás, y las filas pasan
 * por debajo.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ModernHome(
    sections: List<HomeSection>,
    heroes: List<Hero>,
    categories: List<Category>,
    listState: LazyListState,
    library: LibraryStore,
    actions: HomeActions,
) {
    val active = remember { ActiveTitle() }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val window = maxHeight
        // Debajo asoman el título de la primera fila y lo alto de sus carátulas, como en la tele.
        val billboard = if (heroes.isEmpty()) 0.dp else (window - 80.dp - 108.dp).coerceIn(440.dp, 920.dp)
        val header = (window * 0.47f).coerceIn(330.dp, 520.dp)
        val density = LocalDensity.current
        val headerPx = with(density) { header.toPx() }
        val billboardPx = with(density) { billboard.toPx() }
        val inRows by remember(heroes.isEmpty(), billboardPx) {
            derivedStateOf { heroes.isEmpty() || listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > billboardPx * 0.45f }
        }
        val headerAlpha by animateFloatAsState(if (inRows) 1f else 0f, tween(260))
        // Sin nada bajo el puntero todavía: el primero de la fila que está arriba.
        val firstOfRow = sections.firstNotNullOfOrNull { it.firstTitle() }
        val shown = if (inRows) active.item ?: firstOfRow else null
        LaunchedEffect(inRows) { if (!inRows) active.item = null }

        // Con las flechas, la fila enfocada queda siempre justo debajo de la cabecera; con el ratón nada se mueve solo.
        var onBillboard by remember { mutableStateOf(false) }
        val titlePx = with(density) { 58.dp.toPx() }
        val pinned = remember(headerPx) {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                    if (onBillboard || !InputMode.keyboard) 0f else offset - headerPx - titlePx
            }
        }
        val normal = LocalBringIntoViewSpec.current

        var hero by remember { mutableStateOf<CatalogItem?>(null) }
        Backdrop(shown, Modifier.fillMaxSize())
        TopGradient(visible = !inRows, tintFrom = hero?.backdropUrl)
        CompositionLocalProvider(LocalActiveTitle provides active, LocalBringIntoViewSpec provides pinned) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(top = if (heroes.isEmpty()) header else 80.dp, bottom = window * 0.35f),
            ) {
                if (heroes.isNotEmpty()) item(key = "hero") {
                    ModernBillboard(
                        heroes, actions, { hero = it },
                        Modifier.fillMaxWidth().height(billboard).padding(horizontal = 40.dp).onFocusChanged {
                            val gained = it.hasFocus && !onBillboard
                            onBillboard = it.hasFocus
                            if (gained && listState.firstVisibleItemScrollOffset + listState.firstVisibleItemIndex > 0) scope.launch { listState.animateScrollToItem(0) }
                        },
                    )
                }
                itemsIndexed(sections, key = { _, it -> it.key }) { index, section ->
                    // La primera fila asoma bajo la portada; al bajar del todo de ella se coloca bajo la cabecera.
                    CompositionLocalProvider(LocalBringIntoViewSpec provides normal) {
                        Column(Modifier.padding(top = if (index == 0) 6.dp else 0.dp)) {
                            when (section) {
                                is HomeSection.Continue -> ContinueRow(section.entries, actions.open, actions.resume, actions.watched, actions.forget)
                                HomeSection.Quick -> ModernChips(categories, actions)
                                is HomeSection.Top10 -> Top10Row(section.items, actions.open)
                                is HomeSection.Titles -> RowSection(section.row, actions.open, section.badges, section.dot)
                            }
                        }
                    }
                }
            }
        }
        // La cabecera tapa las filas que pasan por debajo con el mismo fondo, que se desvanece en su borde.
        if (headerAlpha > 0f && shown != null) {
            Box(
                Modifier.fillMaxWidth().height(header).clipToBounds()
                    .graphicsLayer { alpha = headerAlpha; compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0.86f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                    },
            ) {
                Backdrop(shown, Modifier.align(Alignment.TopCenter).fillMaxWidth().requiredHeight(window), anchorTop = window, visible = header)
                TitleHeader(shown, Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 34.dp))
            }
        }
    }
}

private fun HomeSection.firstTitle(): CatalogItem? = when (this) {
    is HomeSection.Continue -> entries.firstOrNull()?.item?.toItem()
    is HomeSection.Titles -> row.items.firstOrNull()
    is HomeSection.Top10 -> items.firstOrNull()
    HomeSection.Quick -> null
}

/** La imagen del título a pantalla completa, oscurecida por la izquierda y por abajo para que se lea lo de encima. */
@Composable
internal fun Backdrop(item: CatalogItem?, modifier: Modifier, anchorTop: Dp? = null, visible: Dp? = null) {
    // [anchorTop]/[visible]: dentro de la cabecera se pinta el mismo fondo de toda la ventana, alineado con ella.
    val offset = if (anchorTop != null && visible != null) (anchorTop - visible) / 2 else 0.dp
    Box(modifier.padding(top = 0.dp).graphicsLayer { translationY = offset.toPx() }.background(BambiColors.Background)) {
        Crossfade(item?.backdropUrl, animationSpec = tween(320)) { url ->
            if (url != null) Box(Modifier.fillMaxSize()) {
                RemoteImage(url, Modifier.align(Alignment.TopEnd).fillMaxWidth(0.8f).fillMaxHeight(0.86f), alignment = Alignment.TopCenter)
                Box(
                    Modifier.align(Alignment.TopEnd).fillMaxWidth(0.8f).fillMaxHeight(0.86f)
                        .background(Brush.horizontalGradient(0f to BambiColors.Background, 0.42f to BambiColors.Background.copy(alpha = 0.35f), 0.75f to Color.Transparent)),
                )
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.14f to Color.Transparent, 0.34f to Color.Transparent, 0.84f to BambiColors.Background)))
            }
        }
    }
}

/** Logo, datos y sinopsis de un título. */
@Composable
internal fun TitleHeader(item: CatalogItem, modifier: Modifier = Modifier, lines: Int = 3) {
    val facts = rememberFacts(item)
    Column(modifier.widthIn(max = 620.dp)) {
        TitleLogo(item, facts, 96.dp)
        Spacer(Modifier.height(14.dp))
        FactsLine(item, facts)
        val overview = item.overview.ifBlank { facts?.overview.orEmpty() }
        if (overview.isNotBlank()) {
            Spacer(Modifier.height(9.dp))
            Text(overview, color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, lineHeight = 22.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun TitleLogo(item: CatalogItem, facts: TitleFacts?, height: Dp) {
    val logo = facts?.logoUrl
    Box(Modifier.height(height).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
        when {
            logo != null -> LogoImage(logo, Modifier.height(height).widthIn(max = height * 4.4f).fillMaxWidth(), alignment = Alignment.BottomStart)
            facts != null -> Text(item.title, color = Color.White, fontSize = 40.sp, lineHeight = 43.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** «Serie · Crimen · 2025 · 2 temporadas  18+  ★ 8,6». */
@Composable
internal fun FactsLine(item: CatalogItem, facts: TitleFacts?, size: Int = 14) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val parts = listOfNotNull(
            if (item.type == MediaType.TV) "Serie" else "Película",
            facts?.genres?.firstOrNull(),
            item.year?.toString(),
            facts?.duration,
        )
        Text(parts.joinToString("  •  "), color = Color.White, fontSize = size.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        facts?.ageRating?.let { AgeBadge(it, size) }
        item.rating?.takeIf { it > 0f }?.let {
            Row {
                Text("★", color = Color(0xFFFFC94A), fontSize = size.sp)
                Text(" " + "%.1f".format(it).replace('.', ','), color = Color.White, fontSize = size.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** La edad con el color de su franja, como en la tele: verde para todos, rojo para mayores. */
@Composable
fun AgeBadge(age: String, size: Int = 14) {
    val color = when (age.removeSuffix("+").toIntOrNull()) {
        null, in 0..6 -> Color(0xFF2F9E44)
        in 7..11 -> Color(0xFF1C7ED6)
        in 12..15 -> Color(0xFFD9A400)
        in 16..17 -> Color(0xFFE8590C)
        else -> Color(0xFFE50914)
    }
    Text(age, color = Color.White, fontSize = (size - 1).sp, lineHeight = (size + 2).sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold, modifier = Modifier.background(color, BambiShapes.Badge).padding(horizontal = 8.dp, vertical = 3.dp))
}

/** Un destacado de la portada y por qué está («La más popular», «N.º 1 hoy»…). */
internal class Hero(val item: CatalogItem, val badge: String? = null, val icon: androidx.compose.ui.graphics.vector.ImageVector = AppIcons.Trending, val tint: Color = Color(0xFFFF8A00))

/** Los destacados, elegidos como en la tele: lo más popular, la serie y la película del momento y lo mejor valorado. */
internal fun heroesOf(rows: List<HomeRow>, catalog: Catalog): List<Hero> {
    fun titles(name: String) = rows.firstOrNull { it.title == name }?.items.orEmpty().filter { it.backdropUrl != null }
    val movies = titles("Películas en tendencia")
    val shows = titles("Series en tendencia")
    val best = titles("Películas mejor valoradas")
    val blue = Color(0xFF4FA3FF)
    fun popular(item: CatalogItem?) = item?.let { Hero(it, "La más popular") }
    fun rising(item: CatalogItem?) = item?.let { Hero(it, "Arrasa esta semana") }
    fun show(item: CatalogItem?) = item?.let { Hero(it, "La serie del momento", AppIcons.Tv, blue) }
    fun movie(item: CatalogItem?) = item?.let { Hero(it, "La película del momento", AppIcons.Movie, blue) }
    fun acclaimed(item: CatalogItem?) = item?.let { Hero(it, "Aclamada por la crítica", AppIcons.Star, Color(0xFFFFC94A)) }
    val list = when (catalog) {
        Catalog.ALL -> listOf(popular(movies.getOrNull(0)), show(shows.getOrNull(0)), movie(movies.getOrNull(1)), acclaimed(best.getOrNull(0)), rising(shows.getOrNull(1)))
        Catalog.MOVIES -> listOf(popular(movies.getOrNull(0)), movie(movies.getOrNull(1)), acclaimed(best.getOrNull(0)), rising(movies.getOrNull(2)))
        Catalog.SHOWS -> listOf(popular(shows.getOrNull(0)), show(shows.getOrNull(1)), rising(shows.getOrNull(2)))
    }.filterNotNull().distinctBy { it.item.key }
    // Perfiles infantiles y catálogos con otras filas: lo primero de cada una.
    return list.ifEmpty { rows.take(3).flatMap { r -> r.items.filter { it.backdropUrl != null }.take(2) }.distinctBy { it.key }.map { Hero(it) } }
}

private val HeroShape get() = androidx.compose.foundation.shape.RoundedCornerShape(if (BambiColors.FloatingBar) 32.dp else 22.dp)

/**
 * La portada, como en la tele: la imagen en una tarjeta grande, con el logo, los datos, la sinopsis y los dos botones. Con
 * el ratón se pasa de una a otra arrastrando (clic mantenido y mover).
 */
@Composable
private fun ModernBillboard(heroes: List<Hero>, actions: HomeActions, onCurrent: (CatalogItem) -> Unit, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    var index by remember(heroes.map { it.item.key }) { mutableIntStateOf(0) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var width by remember { mutableIntStateOf(1) }
    val slide = remember { Animatable(0f) }
    // La que se va, mientras aparece la siguiente (al pasar sola o con los puntos).
    var leaving by remember { mutableStateOf<Hero?>(null) }
    val fade = remember { Animatable(1f) }
    val hero = heroes[index.coerceIn(heroes.indices)]
    fun goTo(target: Int) {
        if (target == index) return
        leaving = hero
        index = target
        scope.launch {
            fade.snapTo(0f)
            fade.animateTo(1f, tween(500))
            leaving = null
        }
    }
    // Pasa sola cada 10 s, salvo que se esté mirando (el puntero encima).
    LaunchedEffect(index, hovered, heroes.size) {
        if (hovered || heroes.size < 2) return@LaunchedEffect
        delay(10_000)
        goTo((index + 1) % heroes.size)
    }
    LaunchedEffect(hero.item.key) { onCurrent(hero.item) }
    Box(
        modifier.hoverable(interaction).clip(HeroShape).background(BambiColors.Placeholder)
            .border(1.5.dp, Color.White.copy(alpha = if (hovered) 0.75f else 0.12f), HeroShape)
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .dragSideways(
                enabled = heroes.size > 1,
                onDrag = { dx -> scope.launch { slide.snapTo(dx.coerceIn(-width.toFloat(), width.toFloat())) } },
                onEnd = { dx, velocity ->
                    scope.launch {
                        // Basta con pasarla un poco, o con un gesto rápido.
                        val side = if (dx < 0) -1 else 1
                        if (kotlin.math.abs(dx) > width * 0.15f || velocity * side > 900f) {
                            slide.animateTo(side * width.toFloat(), tween(280, easing = LinearOutSlowInEasing))
                            index = (index - side + heroes.size) % heroes.size
                            slide.snapTo(0f)
                        } else {
                            slide.animateTo(0f, tween(220))
                        }
                    }
                },
            )
            .clickable(remember { MutableInteractionSource() }, indication = null) { actions.open(hero.item) },
    ) {
        val moved = slide.value
        val beside = if (moved == 0f || heroes.size < 2) null else heroes[(index + (if (moved < 0) 1 else -1) + heroes.size) % heroes.size]
        for (page in listOfNotNull(leaving?.takeIf { it !== hero }, beside?.takeIf { it !== hero && it !== leaving }, hero)) {
            key(page.item.key) {
                HeroPage(
                    page, actions,
                    Modifier.fillMaxSize().graphicsLayer {
                        translationX = if (page === beside) moved + (if (moved < 0) width else -width) else moved
                        alpha = if (page === hero && leaving != null) fade.value else 1f
                    },
                )
            }
        }
        if (heroes.size > 1) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) {
            heroes.indices.forEach { i ->
                // El punto es pequeño; donde se pulsa, no tanto.
                Box(Modifier.clickable(remember { MutableInteractionSource() }, indication = null) { goTo(i) }.padding(horizontal = 4.dp, vertical = 6.dp)) {
                    Box(Modifier.size(width = if (i == index) 23.dp else 8.dp, height = 8.dp).background(Color.White.copy(alpha = if (i == index) 1f else 0.4f), CircleShape))
                }
            }
        }
    }
}

/**
 * Arrastrar a los lados con el clic mantenido, también si se empieza encima de un botón. Un clic que se mueve un poco sigue
 * siendo un clic. [onDrag] recibe lo movido desde donde se pulsó y [onEnd], además, la velocidad al soltar.
 */
private fun Modifier.dragSideways(enabled: Boolean, onDrag: (Float) -> Unit, onEnd: (Float, Float) -> Unit): Modifier = composed {
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    pointerInput(enabled) {
        if (!enabled) return@pointerInput
        val slop = 8.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val speed = VelocityTracker()
            var dragging = false
            var dx = 0f
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                speed.addPosition(change.uptimeMillis, change.position)
                val moved = change.position - down.position
                if (!dragging && kotlin.math.abs(moved.x) > slop && kotlin.math.abs(moved.x) > kotlin.math.abs(moved.y)) dragging = true
                if (dragging) {
                    dx = moved.x
                    change.consume()
                    if (change.pressed) drag(dx)
                }
                if (!change.pressed) break
            }
            if (dragging) end(dx, speed.calculateVelocity().x)
        }
    }
}

/** Un destacado: su imagen y, encima, el logo, los datos, la sinopsis, los botones y por qué está. */
@Composable
private fun HeroPage(hero: Hero, actions: HomeActions, modifier: Modifier) {
    val item = hero.item
    val facts = rememberFacts(item)
    Box(modifier) {
        RemoteImage(item.backdropUrl, Modifier.fillMaxSize(), alignment = Alignment.TopCenter)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.72f), 0.45f to Color.Black.copy(alpha = 0.3f), 0.75f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(0.6f).padding(start = 26.dp, bottom = 24.dp)) {
            val logo = facts?.logoUrl
            if (logo != null) LogoImage(logo, Modifier.height(150.dp).widthIn(max = 420.dp).fillMaxWidth(), alignment = Alignment.BottomStart, placeholder = {})
            else if (facts != null) Text(
                item.title.uppercase(), fontFamily = BambiFonts.display, color = Color.White, fontSize = 68.sp, lineHeight = 66.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            FactsLine(item, facts, size = 17)
            val overview = item.overview.ifBlank { facts?.overview.orEmpty() }
            if (overview.isNotBlank()) Text(
                overview, color = Color.White.copy(alpha = 0.92f), fontSize = 18.sp, letterSpacing = 0.sp, lineHeight = 25.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 13.dp).widthIn(max = 520.dp),
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                HeroButton("Reproducir", AppIcons.Play, primary = true) { actions.play(item) }
                HeroButton("Más información", null) { actions.open(item) }
            }
        }
        hero.badge?.let { label ->
            Row(
                Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 24.dp).height(34.dp)
                    .background(Color.Black.copy(alpha = 0.62f), BambiShapes.Poster).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Icon(hero.icon, contentDescription = null, tint = hero.tint, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, color = Color.White, fontSize = 15.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** Los dos botones de la portada: en blanco el principal o el que tiene el puntero. */
@Composable
private fun HeroButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, primary: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hot = interaction.collectIsHoveredAsState().value || (interaction.collectIsFocusedAsState().value && InputMode.keyboard)
    val scale by animateFloatAsState(if (hot) 1.04f else 1f)
    val ink = if (primary || hot) Color.Black else Color.White
    Row(
        Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.height(52.dp).background(if (primary || hot) Color.White else Color.White.copy(alpha = 0.24f), BambiShapes.Pill)
            .hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(start = if (icon != null) 20.dp else 25.dp, end = 25.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { androidx.compose.material3.Icon(it, contentDescription = null, tint = ink, modifier = Modifier.size(30.dp)); Spacer(Modifier.width(9.dp)) }
        Text(label, color = ink, fontSize = 19.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Fondo de la portada: el degradado del tema, teñido con el color de la imagen; OLED se queda negro y Cristal, con el del perfil. */
@Composable
private fun TopGradient(visible: Boolean, tintFrom: String?) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(260))
    val tintable = !BambiColors.FloatingBar && BambiColors.BackgroundRaised != BambiColors.Background
    val tint by androidx.compose.runtime.produceState<Color?>(null, tintFrom, tintable) {
        value = if (!tintable || tintFrom == null) null else ImageCache.load(BackdropUrls.tiny(tintFrom) ?: tintFrom)?.let { image ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val pixels = IntArray(image.width * image.height)
                image.readPixels(pixels)
                Color(tintFromPixels(IntArray(576) { pixels[(it.toLong() * pixels.size / 576).toInt()] }))
            }
        }
    }
    val color by androidx.compose.animation.animateColorAsState(tint ?: BambiColors.BackgroundRaised, tween(600))
    Box(
        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }
            .background(if (tintable) Brush.verticalGradient(0f to color, 0.85f to BambiColors.Background) else ScreenGradient),
    )
}

/** El color medio de una imagen, en el que pesan más los vivos, oscurecido hasta que se lea el menú encima (HomeBackdrop.kt de la tele). */
internal fun tintFromPixels(pixels: IntArray): Int {
    var r = 0.0
    var g = 0.0
    var b = 0.0
    var total = 0.0
    for (pixel in pixels) {
        val pr = pixel shr 16 and 0xFF
        val pg = pixel shr 8 and 0xFF
        val pb = pixel and 0xFF
        val weight = (maxOf(pr, pg, pb) - minOf(pr, pg, pb)) / 255.0 + 0.04
        r += pr * weight
        g += pg * weight
        b += pb * weight
        total += weight
    }
    if (total == 0.0) return 0xFF000000.toInt()
    val brightest = maxOf(r, g, b, 1.0)
    fun channel(value: Double): Int = (value / brightest * 74.0).toInt().coerceIn(0, 255)
    return 0xFF000000.toInt() or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

/** Los botones de las categorías, en una fila que se arrastra. */
@Composable
private fun ModernChips(categories: List<Category>, actions: HomeActions) {
    BambiLazyRow(
        Modifier.padding(top = 18.dp, bottom = 4.dp),
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        actions.whatToWatch?.let { item(key = "what") { BigChip("¿Qué vemos?", AppIcons.Bolt, it) } }
        actions.year?.let { item(key = "year") { BigChip("Tu ${YearInBambi.current()}", AppIcons.Star, it) } }
        item(key = "play") { BigChip("Reproduce algo", AppIcons.Play, actions.playSomething) }
        item(key = "surprise") { BigChip("Sorpréndeme", AppIcons.Star, actions.surprise) }
        items(categories.size, key = { categories[it].name }) { i -> BigChip(CategorySpecs.title(categories[i]), null) { actions.category(categories[i]) } }
    }
}

@Composable
private fun BigChip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val hot = hovered || (focused && InputMode.keyboard)
    Row(
        Modifier.height(48.dp).clip(BambiShapes.Control)
            .background(if (hot) Color.White else BambiColors.SurfaceHigh)
            .border(1.dp, if (hot) Color.White else BambiColors.Stroke, BambiShapes.Control)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        icon?.let { androidx.compose.material3.Icon(it, contentDescription = null, tint = if (hot) Color.Black else Color.White, modifier = Modifier.size(17.dp)) }
        Text(text, color = if (hot) Color.Black else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Una categoría en su propia pantalla (en el diseño nuevo se abren desde los botones del Inicio). */
@Composable
fun CategoryScreen(repository: DesktopRepository, category: Category, onOpen: (CatalogItem) -> Unit) {
    val rows by androidx.compose.runtime.produceState<Load<List<HomeRow>>>(Load.Loading, category) {
        value = load { repository.categoryRows(category, Catalog.ALL) }
    }
    val active = remember { ActiveTitle() }
    CompositionLocalProvider(LocalActiveTitle provides active) {
        Box(Modifier.fillMaxSize()) {
            val list = (rows as? Load.Ok)?.value.orEmpty()
            Backdrop(active.item ?: list.firstOrNull()?.items?.firstOrNull(), Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f })
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 104.dp, bottom = 48.dp)) {
                item { Text(CategorySpecs.title(category), color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(start = 48.dp, bottom = 6.dp)) }
                when (val r = rows) {
                    Load.Loading -> item { Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator(color = BambiColors.Accent) } }
                    is Load.Failed -> item { Text(r.message, color = BambiColors.Text, modifier = Modifier.padding(48.dp)) }
                    is Load.Ok -> items(r.value.size, key = { r.value[it].title }) { i ->
                        val row = r.value[i]
                        RowSection(row.copy(title = row.title.substringAfter(": ").replaceFirstChar { it.uppercase() }), onOpen)
                    }
                }
            }
        }
    }
}
