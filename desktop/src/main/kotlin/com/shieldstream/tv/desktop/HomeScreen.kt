package com.shieldstream.tv.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType

/** Una parte del Inicio, en el orden que ha elegido el perfil. Los dos diseños pintan las mismas. */
sealed interface HomeSection {
    val key: String

    data class Continue(val entries: List<SavedProgress>) : HomeSection { override val key get() = "continue" }
    data object Quick : HomeSection { override val key get() = "play-something" }
    data class Top10(val items: List<CatalogItem>) : HomeSection { override val key get() = "top10" }
    data class Titles(
        override val key: String,
        val row: HomeRow,
        /** Etiqueta de cada título (por su clave), con el punto de novedad si [dot]. */
        val badges: Map<String, String> = emptyMap(),
        val dot: Boolean = false,
    ) : HomeSection
}

/** Lo que se puede hacer desde el Inicio. */
class HomeActions(
    val open: (CatalogItem) -> Unit,
    /** «Reproducir» de la portada y «Reproduce algo»: abre la ficha y empieza solo. */
    val play: (CatalogItem) -> Unit,
    /** «Seguir viendo»: abre la ficha en ese episodio y empieza solo donde lo dejaste. */
    val resume: (SavedProgress) -> Unit,
    val watched: (SavedProgress) -> Unit,
    val forget: (SavedProgress) -> Unit,
    val playSomething: () -> Unit,
    val surprise: () -> Unit,
    val whatToWatch: (() -> Unit)?,
    val year: (() -> Unit)?,
    val category: (com.shieldstream.tv.model.Category) -> Unit,
)

@Composable
fun HomeScreen(
    repository: DesktopRepository,
    catalog: Catalog,
    library: LibraryStore,
    onOpen: (CatalogItem) -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    kids: Boolean = false,
    trakt: TraktManager? = null,
    profileId: String? = null,
    hiddenCategories: Set<String> = com.shieldstream.tv.model.Category.DEFAULT_HIDDEN,
    onPlay: (CatalogItem) -> Unit = onOpen,
    onResume: (SavedProgress) -> Unit = { onPlay(it.item.toItem()) },
    /** Qué filas salen, en qué orden, y la portada (Ajustes → Inicio, por perfil). */
    layout: HomeLayout = HomeLayout(),
    /** Capítulos ya emitidos sin ver, de las series que se siguen. */
    newEpisodes: List<ReleaseEpisode> = emptyList(),
    onWhatToWatch: (() -> Unit)? = null,
    onYear: (() -> Unit)? = null,
    onCategory: (com.shieldstream.tv.model.Category) -> Unit = {},
    onSettings: () -> Unit,
) {
    // Lo ya cargado se enseña al momento (al volver de una ficha no se recarga ni se pierde la posición).
    val cached = remember(catalog, kids) { HomeCache.get(catalog, kids) }
    val state by produceState<Load<List<HomeRow>>>(cached?.let { Load.Ok(it) } ?: Load.Loading, repository, catalog, kids) {
        if (cached != null) return@produceState
        value = load { repository.homeRows(catalog, kids) }.also { if (it is Load.Ok) HomeCache.put(catalog, kids, it.value) }
    }
    val top10 by produceState(HomeCache.extra<List<CatalogItem>>("top10-$catalog-$kids").orEmpty(), catalog, kids) {
        if (value.isEmpty()) value = runCatching { repository.top10(catalog, kids) }.getOrDefault(emptyList()).also { HomeCache.extra("top10-$catalog-$kids", it) }
    }
    // Las categorías del perfil: en el diseño nuevo son botones que abren la suya; en el Clásico, filas al final.
    val categories = remember(hiddenCategories, catalog, kids) { CategorySpecs.visible(hiddenCategories, catalog, kids) }
    val classic = BambiColors.Classic
    val categoryRows by produceState(emptyList<HomeRow>(), categories, catalog, classic) {
        if (!classic) return@produceState
        val loaded = ArrayList<HomeRow>()
        for (c in categories) {
            loaded += runCatching { repository.categoryRows(c, catalog) }.getOrDefault(emptyList())
            value = loaded.toList()
        }
    }
    val scope = rememberCoroutineScope()
    // Recomendaciones de Trakt (si el perfil está conectado) y lo más visto del mes: llegan aparte, sin frenar el Inicio.
    val recommended by produceState(HomeCache.extra<List<HomeRow>>("trakt-$catalog-$profileId").orEmpty(), trakt, catalog, profileId) {
        val t = trakt ?: return@produceState
        if (value.isNotEmpty()) return@produceState
        value = listOfNotNull(
            if (catalog != Catalog.SHOWS) HomeRow("Películas recomendadas para ti", t.recommendations(MediaType.MOVIE)) else null,
            if (catalog != Catalog.MOVIES) HomeRow("Series recomendadas para ti", t.recommendations(MediaType.TV)) else null,
        ).filter { it.items.isNotEmpty() }.also { HomeCache.extra("trakt-$catalog-$profileId", it) }
    }
    val mostWatched by produceState(HomeCache.extra<List<HomeRow>>("month-$catalog").orEmpty(), trakt, catalog, kids) {
        val t = trakt ?: return@produceState
        if (kids || value.isNotEmpty()) return@produceState
        value = listOfNotNull(
            if (catalog != Catalog.SHOWS) HomeRow("Películas más vistas este mes", runCatching { t.mostWatched(MediaType.MOVIE) }.getOrDefault(emptyList())) else null,
            if (catalog != Catalog.MOVIES) HomeRow("Series más vistas este mes", runCatching { t.mostWatched(MediaType.TV) }.getOrDefault(emptyList())) else null,
        ).filter { it.items.isNotEmpty() }.also { HomeCache.extra("month-$catalog", it) }
    }
    val wanted: (String) -> Boolean = { type ->
        when (catalog) {
            Catalog.ALL -> true
            Catalog.SHOWS -> type == MediaType.TV.name
            Catalog.MOVIES -> type == MediaType.MOVIE.name
        }
    }
    // «Porque viste…»: lo parecido a lo último que se ha terminado.
    val finished = remember(library.progress, catalog) {
        library.progress.filter { it.finished && it.item.title.isNotBlank() && wanted(it.item.type) }
            .sortedByDescending { it.updatedAt }.distinctBy { it.item.type + it.item.id }.take(2).map { it.item.toItem() }
    }
    val because by produceState(emptyList<HomeRow>(), finished.map { it.key }, kids) {
        value = finished.mapNotNull { seen ->
            val key = "because-${seen.key}-$kids"
            val items = HomeCache.extra<List<CatalogItem>>(key)
                ?: runCatching { repository.similar(seen, kids) }.getOrDefault(emptyList()).also { HomeCache.extra(key, it) }
            HomeRow("Porque viste ${seen.title}", items).takeIf { items.size >= 4 }
        }
    }
    when (val s = state) {
        Load.Loading -> Centered { CircularProgressIndicator(color = BambiColors.Accent) }
        is Load.Failed -> Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.message, color = BambiColors.Text, fontSize = 18.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onSettings) { Text("Ir a Ajustes") }
            }
        }
        is Load.Ok -> {
            val continuing = library.continueWatching().filter { wanted(it.item.type) }
            val myList = library.myList.filter { wanted(it.type) }
            // Portada: la que se haya elegido (si no hay de dónde sacarla, la de siempre).
            val auto = heroesOf(s.value, catalog)
            val heroes = when (layout.billboard) {
                HomeLayout.NONE -> emptyList()
                HomeLayout.TOP10 -> top10.withIndex().filter { it.value.backdropUrl != null }.take(5).map { (n, item) -> Hero(item, "N.º ${n + 1} hoy") }.ifEmpty { auto }
                HomeLayout.MYLIST -> myList.map { it.toItem() }.filter { it.backdropUrl != null }.take(5).map { Hero(it) }.ifEmpty { auto }
                else -> auto
            }
            val lists = library.lists.associateBy { HomeLayout.listRow(it.id) }
            val catalogRows = s.value.associateBy { HomeLayout.catalogRow(it.title) }
            val ranks = top10.take(10).withIndex().associate { (n, item) -> item.key to "N.º ${n + 1} hoy" }
            val sections = buildList {
                for (id in layout.arrange(HomeLayout.available(s.value.map { it.title }, library.lists))) when {
                    id == HomeLayout.CONTINUE -> if (continuing.isNotEmpty()) add(HomeSection.Continue(continuing))
                    id == HomeLayout.NEW_EPISODES -> {
                        val shows = newEpisodes.groupBy { it.show.key }.values.sortedByDescending { list -> list.maxOf { it.airDate } }
                        if (shows.isNotEmpty() && catalog != Catalog.MOVIES) add(
                            HomeSection.Titles(
                                id,
                                HomeRow("Nuevos episodios", shows.map { it.first().show }),
                                shows.associate { it.first().show.key to if (it.size == 1) "Capítulo nuevo" else "${it.size} capítulos nuevos" },
                                dot = true,
                            ),
                        )
                    }
                    id == HomeLayout.MY_LIST_ROW -> if (myList.isNotEmpty() && catalog == Catalog.ALL) add(HomeSection.Titles(id, HomeRow("Mi lista", myList.map { it.toItem() })))
                    id == HomeLayout.PLAY_SOMETHING -> add(HomeSection.Quick)
                    id == HomeLayout.TOP10_ROW -> if (top10.isNotEmpty()) add(HomeSection.Top10(top10.take(10)))
                    id == HomeLayout.BECAUSE -> because.forEach { add(HomeSection.Titles("because-" + it.title, it, ranks)) }
                    id == HomeLayout.TRAKT -> recommended.forEach { add(HomeSection.Titles("trakt-" + it.title, it, ranks)) }
                    id == HomeLayout.MOST_WATCHED -> mostWatched.forEach { add(HomeSection.Titles("month-" + it.title, it, ranks)) }
                    id == HomeLayout.CATEGORIES -> categoryRows.forEach { add(HomeSection.Titles("cat-" + it.title, it)) }
                    id in lists -> {
                        val l = lists.getValue(id)
                        val shown = l.items.filter { wanted(it.type) }
                        if (shown.isNotEmpty()) add(HomeSection.Titles(id, HomeRow(l.name, shown.map { it.toItem() })))
                    }
                    id in catalogRows -> add(HomeSection.Titles(id, catalogRows.getValue(id), ranks))
                }
            }
            val actions = HomeActions(
                open = onOpen,
                play = onPlay,
                resume = onResume,
                watched = { setWatched(library, trakt, it.item.toItem(), listOf(it.season to it.episode), true) },
                forget = { library.clear(it.key) },
                playSomething = {
                    // Como en la tele: lo que estabas viendo, luego Mi lista y, si no hay nada, una tendencia.
                    val candidates = continuing.map { it.item.toItem() }.ifEmpty { myList.map { it.toItem() } }.ifEmpty { top10 }
                    candidates.randomOrNull()?.let(onPlay)
                },
                surprise = { scope.launch { runCatching { repository.surprise(kids) }.getOrNull()?.let(onOpen) } },
                whatToWatch = onWhatToWatch.takeIf { !kids },
                year = onYear,
                category = onCategory,
            )
            if (!classic) {
                ModernHome(sections, heroes, categories, listState, library, actions)
                return
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 56.dp)) {
                val hero = heroes.firstOrNull()?.item
                if (hero != null) item(key = "hero") { Billboard(hero, repository, library, onOpen, onPlay) }
                else item(key = "space") { Spacer(Modifier.height(if (layout.billboard == HomeLayout.NONE) 96.dp else 80.dp)) }
                items(sections, key = { it.key }) { section ->
                    when (section) {
                        is HomeSection.Continue -> ContinueRow(section.entries, onOpen, actions.resume, actions.watched, actions.forget)
                        HomeSection.Quick -> PlaySomething(actions)
                        is HomeSection.Top10 -> Top10Row(section.items, onOpen)
                        is HomeSection.Titles -> RowSection(section.row, onOpen, section.badges.takeIf { section.dot }.orEmpty(), section.dot)
                    }
                }
            }
        }
    }
}

/** Cabecera del Inicio como en la tele: el fondo a la derecha, y a la izquierda el logo, los datos y los botones. */
@Composable
private fun Billboard(item: CatalogItem, repository: DesktopRepository, library: LibraryStore, onOpen: (CatalogItem) -> Unit, onPlay: (CatalogItem) -> Unit) {
    val details by produceState<TitleDetails?>(null, item.key) { value = runCatching { repository.details(item) }.getOrNull() }
    Box(Modifier.fillMaxWidth().height(660.dp)) {
        Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.78f).fillMaxHeight(0.9f)) {
            RemoteImage(item.backdropUrl, Modifier.fillMaxSize(), alignment = Alignment.TopCenter)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to BambiColors.Background, 0.30f to Color.Black.copy(alpha = 0.55f), 0.6f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to BambiColors.Background)))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 40.dp).widthIn(max = 660.dp)) {
            // El logo de la película manda: grande, como en Netflix.
            val logo = details?.logoUrl
            if (logo != null) {
                LogoImage(logo, Modifier.height(170.dp).widthIn(max = 600.dp).fillMaxWidth(), alignment = Alignment.BottomStart)
            } else {
                Text(item.title, color = Color.White, fontSize = 60.sp, fontWeight = FontWeight.Black, maxLines = 2, lineHeight = 62.sp)
            }
            Spacer(Modifier.height(18.dp))
            MetaLine(
                age = details?.ageRating,
                parts = listOfNotNull(
                    if (item.type == MediaType.TV) "Serie" else "Película",
                    item.year?.toString(),
                    details?.genres?.take(2)?.joinToString(" · ")?.takeIf { it.isNotBlank() },
                ),
                rating = item.rating,
            )
            Spacer(Modifier.height(14.dp))
            Text(item.overview, color = Color.White.copy(alpha = 0.88f), fontSize = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 26.sp)
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Como en la tele, el foco empieza en «Reproducir» (para manejarlo con el teclado o un mando).
                val first = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                PillButton("Reproducir", AppIcons.Play, primary = true, focusRequester = first) { onPlay(item) }
                PillButton(if (library.inMyList(item)) "En Mi lista" else "Mi lista", if (library.inMyList(item)) AppIcons.Check else AppIcons.Add) { library.toggleMyList(item) }
                PillButton("Más información", null) { onOpen(item) }
            }
        }
    }
}

/** Botón de la tele: blanco el principal, gris translúcido el resto; al pasar el ratón se vuelve blanco. */
@Composable
fun PillButton(
    text: String,
    icon: ImageVector?,
    primary: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered = interaction.collectIsHoveredAsState().value || interaction.collectIsFocusedAsState().value
    val scale by animateFloatAsState(if (hovered) 1.04f else 1f)
    val white = primary || hovered
    // Principal: blanco sólido. Secundario: cristal con filo fino; al pasar por encima, blanco.
    Row(
        Modifier.then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .scale(scale)
            .then(if (primary && hovered) Modifier.border(2.dp, BambiColors.Accent, BambiShapes.Control) else Modifier)
            .background(if (white) Color.White else BambiColors.Glass, BambiShapes.Control)
            .then(if (!white) Modifier.border(1.dp, Color.White.copy(alpha = 0.16f), BambiShapes.Control) else Modifier)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (white) Color.Black else Color.White, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = if (white) Color.Black else Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

/**
 * «Seguir viendo»: fotos horizontales con la barra de lo que llevas visto. Cada una tiene su menú (botón ⋮, clic
 * derecho o mantener pulsado, como mantener OK en la tele): seguir viendo, ver la ficha, marcar como visto o quitarla.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ContinueRow(
    entries: List<SavedProgress>,
    onOpen: (CatalogItem) -> Unit,
    onPlay: (SavedProgress) -> Unit,
    onWatched: (SavedProgress) -> Unit,
    onRemove: (SavedProgress) -> Unit,
) {
    Column(Modifier.padding(top = 8.dp)) {
        RowTitle("Seguir viendo")
        BambiLazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(entries, key = { it.key }) { entry ->
                val interaction = remember { MutableInteractionSource() }
                val hovered = interaction.collectIsHoveredAsState().value || interaction.collectIsFocusedAsState().value
                val scale by animateFloatAsState(if (hovered) 1.05f else 1f)
                var menu by remember { mutableStateOf(false) }
                val what = if (entry.season != null) "el episodio" else "la película"
                androidx.compose.foundation.ContextMenuArea(items = {
                    listOf(
                        androidx.compose.foundation.ContextMenuItem("Seguir viendo") { onPlay(entry) },
                        androidx.compose.foundation.ContextMenuItem("Ver ficha") { onOpen(entry.item.toItem()) },
                        androidx.compose.foundation.ContextMenuItem("Marcar $what como visto") { onWatched(entry) },
                        androidx.compose.foundation.ContextMenuItem("Quitar de Seguir viendo") { onRemove(entry) },
                    )
                }) {
                Column(Modifier.width(300.dp)) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f).scale(scale).clip(BambiShapes.Poster)
                            .onPreviewKeyEvent { e ->
                                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.Delete) {
                                    onRemove(entry); true
                                } else false
                            }
                            .background(BambiColors.Placeholder)
                            .then(if (hovered) Modifier.border(3.dp, Color.White, BambiShapes.Poster) else Modifier)
                            .hoverable(interaction)
                            .combinedClickable(
                                interactionSource = interaction,
                                indication = null,
                                onLongClick = { menu = true },
                            ) { onOpen(entry.item.toItem()) },
                    ) {
                        RemoteImage(entry.item.backdropUrl ?: entry.item.posterUrl, Modifier.fillMaxSize(), placeholder = { TitlePlaceholder(entry.item.title) })
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
                        // Botón de play en un círculo de cristal que crece al pasar por encima: sigue donde lo dejaste.
                        Box(
                            Modifier.align(Alignment.Center).size(if (hovered) 58.dp else 48.dp)
                                .background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape)
                                .border(1.5.dp, Color.White.copy(alpha = 0.8f), androidx.compose.foundation.shape.CircleShape)
                                .clickable { onPlay(entry) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(AppIcons.Play, contentDescription = "Seguir viendo", tint = Color.White, modifier = Modifier.size(26.dp)) }
                        // Menú (⋮) arriba a la derecha, al pasar por encima.
                        if (hovered || menu) {
                            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                                Box(
                                    Modifier.size(34.dp)
                                        .background(Color.Black.copy(alpha = 0.6f), androidx.compose.foundation.shape.CircleShape)
                                        .border(1.dp, Color.White.copy(alpha = 0.5f), androidx.compose.foundation.shape.CircleShape)
                                        .clickable { menu = true },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(AppIcons.MoreVert, contentDescription = "Opciones", tint = Color.White, modifier = Modifier.size(20.dp)) }
                                androidx.compose.material3.DropdownMenu(
                                    expanded = menu,
                                    onDismissRequest = { menu = false },
                                    modifier = Modifier.background(BambiColors.Surface).width(260.dp),
                                ) {
                                    MenuOption("Seguir viendo", AppIcons.Play) { menu = false; onPlay(entry) }
                                    MenuOption("Ver ficha", AppIcons.Info) { menu = false; onOpen(entry.item.toItem()) }
                                    MenuOption("Marcar $what como visto", AppIcons.Check) { menu = false; onWatched(entry) }
                                    MenuOption("Quitar de Seguir viendo", AppIcons.Delete) { menu = false; onRemove(entry) }
                                }
                            }
                        }
                        ProgressBar(entry.fraction, Modifier.align(Alignment.BottomCenter).padding(12.dp))
                    }
                    Text(
                        entry.item.title + continueLabel(entry),
                        color = BambiColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                }
            }
        }
    }
}

/** Una opción de los menús desplegables (icono gris y texto blanco). */
@Composable
fun MenuOption(label: String, icon: ImageVector, onClick: () -> Unit) {
    androidx.compose.material3.DropdownMenuItem(
        text = { Text(label, color = Color.White) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = BambiColors.Muted) },
        onClick = onClick,
    )
}

@Composable
internal fun RowTitle(text: String) {
    Text(text, color = BambiColors.Text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp, modifier = Modifier.padding(start = 48.dp, top = 22.dp, bottom = 6.dp))
}

@Composable
fun RowSection(row: HomeRow, onOpen: (CatalogItem) -> Unit, badges: Map<String, String> = emptyMap(), dot: Boolean = false) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val items = rememberRowItems(row, state)
    Column {
        RowTitle(row.title)
        BambiLazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = if (BambiColors.Classic) 16.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(TitleCardGap),
        ) {
            items(items, key = { it.key }) { TitleCard(it, onClick = { onOpen(it) }, badge = badges[it.key], badgeDot = dot) }
        }
    }
}

/** Los títulos de una fila y, con el catálogo infinito, los que se van cargando al llegar al final. */
@Composable
private fun rememberRowItems(row: HomeRow, state: androidx.compose.foundation.lazy.LazyListState): List<CatalogItem> {
    val more = row.more?.takeIf { EndlessRows.enabled } ?: return row.items
    val loaded = remember(row.title, row.items) { EndlessRows.of(row) }
    LaunchedEffect(loaded) {
        androidx.compose.runtime.snapshotFlow {
            val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= loaded.items.size - 6
        }.collect { near -> if (near) loaded.loadMore(more) }
    }
    return loaded.items
}

/** Botones rápidos: «¿Qué vemos?», «Reproduce algo», «Sorpréndeme» y, en su época, «Tu año en Bambi». */
@Composable
private fun PlaySomething(actions: HomeActions) {
    Row(Modifier.padding(start = 48.dp, top = 18.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("¿No sabes qué ver?", color = BambiColors.Muted, fontSize = 14.sp, modifier = Modifier.padding(end = 6.dp))
        actions.whatToWatch?.let { QuickChip("¿Qué vemos?", AppIcons.Bolt, it) }
        QuickChip("Reproduce algo", AppIcons.Play, actions.playSomething)
        QuickChip("Sorpréndeme", AppIcons.Star, actions.surprise)
        actions.year?.let { QuickChip("Tu ${YearInBambi.current()} en Bambi", AppIcons.Star, it) }
    }
}

@Composable
internal fun QuickChip(text: String, icon: ImageVector, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered = interaction.collectIsHoveredAsState().value || interaction.collectIsFocusedAsState().value
    Row(
        Modifier.background(if (hovered) Color.White else BambiColors.Glass, BambiShapes.Pill)
            .border(1.dp, if (hovered) Color.White else Color.White.copy(alpha = 0.12f), BambiShapes.Pill)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (hovered) Color.Black else Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = if (hovered) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Top 10 de hoy: el número grande detrás del póster, como en Netflix. */
@Composable
internal fun Top10Row(items: List<CatalogItem>, onOpen: (CatalogItem) -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        RowTitle("Top 10 hoy")
        BambiLazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items.take(10).withIndex().toList(), key = { "top-" + it.value.key }) { (index, item) ->
                // Número hueco con filo, medio escondido detrás del póster, como el Top 10 de Netflix.
                if (!BambiColors.Classic) {
                    // Con las horizontales, el número va al lado, entero.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${index + 1}",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 92.sp,
                            letterSpacing = (-6).sp,
                            fontWeight = FontWeight.Black,
                            style = androidx.compose.ui.text.TextStyle(drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f)),
                            modifier = Modifier.padding(start = 6.dp, end = 10.dp),
                        )
                        TitleCard(item, onClick = { onOpen(item) })
                    }
                } else Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "${index + 1}",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 150.sp,
                        fontWeight = FontWeight.Black,
                        style = androidx.compose.ui.text.TextStyle(drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f)),
                        modifier = Modifier.padding(bottom = 18.dp).offset(x = 18.dp),
                    )
                    PosterCard(item, onClick = { onOpen(item) }, width = 136.dp)
                }
            }
        }
    }
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

/** Como en la tele: «  ·  T1:E6 · 14 min» (lo que queda). */
internal fun continueLabel(entry: SavedProgress): String {
    val left = ((entry.durationSec - entry.positionSec) / 60).toInt()
    val episode = if (entry.season != null) "T${entry.season}:E${entry.episode}" else null
    val rest = if (entry.durationSec > 0 && left > 0) "$left min" else null
    return listOfNotNull(episode, rest).joinToString(" · ").let { if (it.isEmpty()) "" else "  ·  $it" }
}

/** Filas del Inicio ya cargadas (30 minutos), como el «Inicio guardado» de la tele. */
object HomeCache {
    private const val TTL_MS = 30 * 60_000L
    private val rows = HashMap<String, Pair<Long, List<HomeRow>>>()

    @Synchronized
    fun get(catalog: Catalog, kids: Boolean): List<HomeRow>? =
        rows["$catalog-$kids"]?.takeIf { System.currentTimeMillis() - it.first < TTL_MS }?.second

    @Synchronized
    fun put(catalog: Catalog, kids: Boolean, value: List<HomeRow>) {
        rows["$catalog-$kids"] = System.currentTimeMillis() to value
    }

    @Synchronized
    fun clear() {
        rows.clear()
        extras.clear()
        EndlessRows.clear()
    }

    private val extras = HashMap<String, Pair<Long, Any>>()

    /** Lo que llega aparte de las filas (Top 10, recomendadas…), para no volver a pedirlo al volver al Inicio. */
    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun <T : Any> extra(key: String): T? = extras[key]?.takeIf { System.currentTimeMillis() - it.first < TTL_MS }?.second as T?

    @Synchronized
    fun extra(key: String, value: Any) {
        if ((value as? Collection<*>)?.isEmpty() == true) return
        extras[key] = System.currentTimeMillis() to value
    }
}

/** Catálogo infinito (Ajustes → Inicio): lo que ya se ha cargado de cada fila. */
object EndlessRows {
    @Volatile
    var enabled = false

    class Loaded(first: List<CatalogItem>) {
        var items by mutableStateOf(first)
        private var page = 1
        private var done = false
        private var loading = false

        suspend fun loadMore(fetch: suspend (Int) -> List<CatalogItem>) {
            if (loading || done) return
            loading = true
            try {
                // Una página entera puede venir repetida o sin estrenar: se prueban unas cuantas seguidas.
                repeat(3) {
                    val next = runCatching { fetch(page + 1) }.getOrNull() ?: return
                    page++
                    if (next.isEmpty() || page >= 40) { done = true; return }
                    val known = items.mapTo(HashSet()) { it.key }
                    val fresh = next.filter { it.key !in known }.distinctBy { it.key }
                    if (fresh.isNotEmpty()) { items = items + fresh; return }
                }
            } finally {
                loading = false
            }
        }
    }

    private val rows = HashMap<String, Loaded>()

    @Synchronized
    fun of(row: HomeRow): Loaded = rows.getOrPut(row.title + row.items.firstOrNull()?.key) { Loaded(row.items) }

    @Synchronized
    fun clear() = rows.clear()
}

/** Línea de datos de la portada: edad en una etiqueta con filo, nota con estrella dorada y el resto separado por puntos. */
@Composable
fun MetaLine(age: String?, parts: List<String>, rating: Float?, imdb: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        age?.let {
            Text(
                it,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.6f), BambiShapes.Badge).padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        // Notas: la de TMDB (estrella) y, si la hay, la de IMDb (con su amarillo), como piden en el foro.
        rating?.takeIf { it > 0 }?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.Star, contentDescription = null, tint = BambiColors.Gold, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("%.1f".format(it), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (imdb != null) {
                    Spacer(Modifier.width(5.dp))
                    Text("TMDB", color = BambiColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        imdb?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "IMDb",
                    color = Color.Black,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.background(Color(0xFFF5C518), BambiShapes.Badge).padding(horizontal = 5.dp, vertical = 1.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(it.replace(',', '.'), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(parts.joinToString("  ·  "), color = Color.White.copy(alpha = 0.9f), fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}
