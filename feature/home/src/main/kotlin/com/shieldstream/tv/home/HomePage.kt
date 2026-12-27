package com.shieldstream.tv.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.ContinueInfo
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.FeaturedBadge
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.RowStyle
import com.shieldstream.tv.model.TitleFacts
import com.shieldstream.tv.ui.component.CardArt
import com.shieldstream.tv.ui.component.ProvideLivePivotScroll
import com.shieldstream.tv.ui.component.TitleLogo
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.rememberAheadListState
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.throttleVerticalRepeat
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.DisplayFont
import com.shieldstream.tv.ui.theme.LocalLightweightUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Inicio → la página entera: portada, filas y categorías en una sola columna, con la imagen del título enfocado de
// fondo a pantalla completa, sus datos en un sitio fijo y el menú siempre arriba.

/** Lo que lleva el Inicio encima de las filas. Las categorías abiertas no lo tienen: solo filas. */
internal class HomeTop(
    val featured: List<FeaturedItem>,
    val categories: List<Category>,
    val trailersEnabled: Boolean,
    val onPlay: (CatalogItem) -> Unit,
    val onOpenCategory: (Category) -> Unit,
    val onSurprise: () -> Unit,
    val onPlaySomething: () -> Unit,
    val topBar: @Composable (Modifier) -> Unit,
    val focusTopBar: () -> Unit,
    val preferTopBarFocus: Boolean,
    val onTopBarFocusConsumed: () -> Unit,
)

/** Alturas a las que se para cada cosa al enfocarla. */
private class PageGeometry(val height: Dp) {
    val heroTop = 58.dp

    /** Debajo de la portada asoman el título de la primera fila y lo alto de sus carátulas. */
    val heroHeight = height - heroTop - 74.dp
    val chipsTop = 92.dp

    /** Parte de arriba de las carátulas de la fila enfocada. */
    val rowCards = height - ROWS_FROM_BOTTOM

    /** La columna sigue un poco por debajo de la pantalla: la fila siguiente ya está lista al bajar. */
    val columnHeight = height + 160.dp

    private companion object {
        val ROWS_FROM_BOTTOM = 164.dp
    }
}

private class LivePivot {
    var px = 0f
    val read: () -> Float = { px }
}

/** Logo y datos de cada título de las filas, según van llegando. */
internal class CardFacts(private val load: suspend (CatalogItem) -> TitleFacts?) {
    private class Entry(val facts: TitleFacts?)

    private val states = HashMap<String, MutableState<Entry?>>()

    private fun state(item: CatalogItem) = states.getOrPut(item.key) { mutableStateOf(null) }

    fun art(item: CatalogItem): CardArt {
        val entry = state(item).value ?: return CardArt.Pending
        return entry.facts?.logoUrl?.let { CardArt.Logo(it) } ?: CardArt.Title
    }

    /** La sinopsis del catálogo o, si no la trae en español, la de otro idioma. */
    fun overview(item: CatalogItem): String = item.overview.ifBlank { state(item).value?.facts?.overview.orEmpty() }

    suspend fun ensure(item: CatalogItem) {
        val state = state(item)
        if (state.value?.facts == null) state.value = Entry(load(item))
    }

    /** Los datos de [item] cuando los tenga su carátula; null si no hay. */
    suspend fun await(item: CatalogItem): TitleFacts? {
        val state = state(item)
        return snapshotFlow { state.value }.first { it != null }?.facts
    }
}

private data class PanelData(val item: CatalogItem, val row: CatalogRow, val facts: TitleFacts?)

internal const val HERO_SECTION = "@hero"
internal const val CHIPS_SECTION = "@chips"

/** Con cuántas filas por delante salen las categorías. */
private const val ROWS_BEFORE_CHIPS = 3

/** Orden de la página: portada, unas filas, las categorías y el resto de filas. */
internal fun pageSections(rowIds: List<String>, hero: Boolean, chips: Boolean): List<String> = buildList {
    if (hero) add(HERO_SECTION)
    addAll(rowIds.take(ROWS_BEFORE_CHIPS))
    if (chips) add(CHIPS_SECTION)
    addAll(rowIds.drop(ROWS_BEFORE_CHIPS))
}

@Composable
internal fun HomePage(
    rows: List<CatalogRow>,
    onItemClick: (CatalogItem) -> Unit,
    onBack: () -> Unit,
    onRemoveContinue: (CatalogItem) -> Unit = {},
    onRemoveMyList: (CatalogItem) -> Unit = {},
    onNewEpisodeClick: ((CatalogItem, Episode) -> Unit)? = null,
    onContinueClick: ((CatalogItem, ContinueInfo) -> Unit)? = null,
    onUpNextClick: ((CatalogItem, Episode) -> Unit)? = null,
    onMarkUpNextWatched: ((CatalogItem, Episode) -> Unit)? = null,
    onRemoveUpNext: ((CatalogItem, Episode) -> Unit)? = null,
    onMarkContinueWatched: ((CatalogItem, ContinueInfo) -> Unit)? = null,
    top: HomeTop? = null,
    header: String? = null,
    /** Catálogo infinito: se llama al acercarse al final de una fila [CatalogRow.endless]. */
    onNearEnd: ((String) -> Unit)? = null,
    /** Logo, edad, duración y géneros de un título. */
    loadFacts: suspend (CatalogItem) -> TitleFacts? = { null },
) {
    val hasHero = top != null && top.featured.isNotEmpty()
    val hasChips = top != null
    val sections = remember(rows, hasHero, hasChips) { pageSections(rows.map { it.id }, hasHero, hasChips) }
    if (sections.isEmpty()) return
    val rowsById = remember(rows) { rows.associateBy { it.id } }
    val ranks = remember(rows) { topRanks(rows) }

    // Dónde está el foco: la sección (portada, categorías o fila) y, en las filas, la carátula.
    var section by rememberSaveable { mutableStateOf(sections.first()) }
    val savedFocus = rememberSaveable { mutableStateOf(rows.firstOrNull()?.let(::firstKey).orEmpty()) }
    fun validKey(key: String) = if (findByKey(rows, key) != null) key else rows.firstOrNull()?.let(::firstKey).orEmpty()
    var restoreKey by remember { mutableStateOf(Snapshot.withoutReadObservation { validKey(savedFocus.value) }) }
    val restoreRequester = remember { FocusRequester() }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterOf(key: String) = requesters.getOrPut(key) { FocusRequester() }

    val currentLoadFacts by rememberUpdatedState(loadFacts)
    val cardFacts = remember { CardFacts { currentLoadFacts(it) } }
    val listState = rememberAheadListState()
    val scope = rememberCoroutineScope()
    var topBarFocused by remember { mutableStateOf(false) }

    var pendingFocus by remember { mutableStateOf<PendingFocus?>(null) }
    var menu by remember { mutableStateOf<RowMenu?>(null) }
    // Al cerrar un menú sin cambiar la fila, el foco vuelve a la tarjeta que lo abrió (#12).
    var menuFocusReturn by remember { mutableStateOf<String?>(null) }

    suspend fun focusSection(key: String) {
        val index = sections.indexOf(key)
        if (index < 0) return
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
        requesterOf(key).requestFocusWithRetry()
    }

    /** ▲ y ▼ van a la sección de al lado, a la carátula en la que se quedó. */
    fun moveVertically(from: String, step: Int): Boolean {
        val target = sections.indexOf(from) + step
        return when {
            target < 0 -> { top?.focusTopBar?.invoke(); true }
            target > sections.lastIndex -> true
            else -> runCatching { requesterOf(sections[target]).requestFocus() }.getOrDefault(false)
        }
    }

    LaunchedEffect(Unit) {
        if (top?.preferTopBarFocus == true) {
            withFrameNanos { }
            top.focusTopBar()
            top.onTopBarFocusConsumed()
        } else {
            focusSection(section.takeIf { it in sections } ?: sections.first())
        }
    }
    LaunchedEffect(menuFocusReturn) {
        val key = menuFocusReturn ?: return@LaunchedEffect
        restoreKey = validKey(key)
        savedFocus.value = restoreKey
        restoreRequester.requestFocusWithRetry()
        menuFocusReturn = null
    }
    LaunchedEffect(rows) {
        val pending = pendingFocus ?: return@LaunchedEffect
        pendingFocus = null
        if (rows.isEmpty()) return@LaunchedEffect focusSection(sections.first())
        restoreKey = pending.itemKey
            ?.let { itemKey -> focusKeyForItem(rows, pending.rowId, itemKey) }
            ?: validKey(pending.fallbackKey)
        savedFocus.value = restoreKey
        restoreRequester.requestFocusWithRetry()
    }

    // Al volver del reproductor o al sincronizar, la carátula enfocada o su fila pueden haber desaparecido.
    var pageFocused by remember { mutableStateOf(false) }
    LaunchedEffect(sections, rows) {
        if (!pageFocused || pendingFocus != null) return@LaunchedEffect
        val before = section
        delay(FOCUS_LOST_MS)
        if (pageFocused || menu != null) return@LaunchedEffect
        focusSection(before.takeIf { it in sections } ?: sections.first())
    }

    // Título del que se enseñan los datos y el fondo. Mientras se pasa deprisa, los datos se apagan y el fondo espera.
    var panel by remember { mutableStateOf<PanelData?>(null) }
    var panelVisible by remember { mutableStateOf(false) }
    LaunchedEffect(rows) {
        snapshotFlow { savedFocus.value.takeIf { section in rowsById } }.collectLatest { key ->
            val item = key?.let { findByKey(rows, it) }
            val row = key?.let { rowsById[it.substringBeforeLast('/')] }
            if (item == null || row == null) {
                panelVisible = false
                return@collectLatest
            }
            if (panel?.item?.key != item.key || panel?.row?.id != row.id) {
                panelVisible = false
                delay(PANEL_DELAY_MS)
            }
            // Se espera un poco para que salga todo a la vez; si tarda más, los datos aparecen al llegar.
            val facts = withTimeoutOrNull(FACTS_WAIT_MS) { cardFacts.await(item) }
            panel = PanelData(item, row, facts)
            panelVisible = true
            if (facts == null) cardFacts.await(item)?.let { panel = PanelData(item, row, it) }
        }
    }

    var currentHero by remember { mutableStateOf<FeaturedItem?>(null) }
    LaunchedEffect(top?.featured) {
        top?.featured.orEmpty().filter { it.item.overview.isBlank() }.forEach { cardFacts.ensure(it.item) }
    }
    val inRow = section in rowsById

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(RowBackground)
            .onFocusChanged { pageFocused = it.hasFocus }
            .onBackKey(enabled = !topBarFocused) {
                when {
                    top == null -> onBack()
                    section == sections.first() -> top.focusTopBar()
                    else -> scope.launch {
                        listState.scrollToItem(0)
                        focusSection(sections.first())
                    }
                }
            },
    ) {
        val geometry = remember(maxHeight) { PageGeometry(maxHeight) }
        val density = LocalDensity.current
        val pivot = remember { LivePivot() }
        fun enter(key: String, topEdge: Dp) {
            pivot.px = with(density) { topEdge.toPx() }
            section = key
        }

        if (top != null) TopGradient(visible = !inRow, tintFrom = currentHero?.item?.backdropUrl.takeIf { section == HERO_SECTION })
        if (!LocalLightweightUi.current) HomeBackdrop(url = panel?.item?.backdropUrl.takeIf { inRow })
        panel?.let { data ->
            TitlePanel(
                data = data,
                visible = panelVisible && inRow,
                modifier = Modifier
                    .height(geometry.rowCards - RowHeaderHeight - 14.dp)
                    .padding(start = ContentStart, top = geometry.heroTop + 8.dp),
                overview = cardFacts.overview(data.item),
            )
            TitleHighlight(
                data = data,
                rank = ranks[data.item.key],
                visible = panelVisible && inRow,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = geometry.rowCards - RowHeaderHeight - 42.dp, end = ContentStart),
            )
        }

        ProvideLivePivotScroll(pivot.read) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .height(geometry.columnHeight)
                    .throttleVerticalRepeat(),
                contentPadding = PaddingValues(
                    top = if (hasHero) geometry.heroTop else geometry.rowCards - RowHeaderHeight,
                    // Lo justo para que la última sección también llegue a su altura.
                    bottom = geometry.columnHeight - (if (sections.last() == CHIPS_SECTION) geometry.chipsTop else geometry.rowCards),
                ),
            ) {
                itemsIndexed(
                    sections,
                    key = { _, key -> key },
                    contentType = { _, key -> rowsById[key]?.style ?: key },
                ) { index, key ->
                    Section(
                        // Lo que queda por encima de lo enfocado desaparece: ahí van los datos del título.
                        visible = index >= sections.indexOf(section),
                        onUp = { moveVertically(key, -1) },
                        onDown = { moveVertically(key, 1) },
                    ) {
                        when (key) {
                            HERO_SECTION -> FeaturedCarousel(
                                items = top?.featured.orEmpty(),
                                onOpen = onItemClick,
                                onPlay = { top?.onPlay?.invoke(it) },
                                trailersEnabled = top?.trailersEnabled == true,
                                onCurrent = { currentHero = it },
                                overview = cardFacts::overview,
                                active = section == HERO_SECTION,
                                modifier = Modifier
                                    .padding(bottom = 8.dp)
                                    .height(geometry.heroHeight)
                                    .focusRequester(requesterOf(key))
                                    .onFocusChanged { if (it.isFocused) enter(key, geometry.heroTop) },
                            )
                            CHIPS_SECTION -> top?.let {
                                CategoryChips(
                                    categories = it.categories,
                                    onOpen = it.onOpenCategory,
                                    onSurprise = it.onSurprise,
                                    onPlaySomething = it.onPlaySomething,
                                    requester = requesterOf(key),
                                    onFocused = { enter(key, geometry.chipsTop) },
                                    modifier = Modifier.padding(top = 9.dp, bottom = 18.dp),
                                )
                            }
                            else -> rowsById[key]?.let { row ->
                                CatalogRowView(
                                    row = row,
                                    facts = cardFacts,
                                    ranks = ranks,
                                    focusKey = restoreKey,
                                    restoreRequester = restoreRequester,
                                    rowRequester = requesterOf(key),
                                    screenWidth = maxWidth,
                                    onFocused = { virtual ->
                                        savedFocus.value = keyOf(row, virtual)
                                        enter(key, geometry.rowCards)
                                        if (row.endless && virtual >= row.items.size - NEAR_END_ITEMS) onNearEnd?.invoke(row.id)
                                    },
                                    onItemClick = onItemClick,
                                    onNewEpisodeClick = onNewEpisodeClick,
                                    onContinueClick = onContinueClick,
                                    onUpNextClick = onUpNextClick,
                                    onMenu = { menu = it },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Con el dedo la página se mueve sin foco y las filas pasan por debajo del menú.
        val scrolledByTouch by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }
        if (top != null && section == sections.first() && scrolledByTouch) {
            Box(Modifier.fillMaxWidth().height(geometry.heroTop + 14.dp).background(MenuShade))
        }

        header?.let {
            Text(
                text = it.uppercase(Lang.locale),
                fontFamily = DisplayFont,
                fontSize = 30.sp,
                color = AppColors.Accent,
                modifier = Modifier.padding(start = ContentStart, top = 26.dp),
            )
        }
        top?.topBar?.invoke(
            Modifier
                .onFocusChanged { topBarFocused = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                        scope.launch { focusSection(sections.first()) }
                        true
                    } else {
                        false
                    }
                },
        )

        menu?.let { open ->
            RowMenuDialog(
                menu = open,
                rows = rows,
                onItemClick = onItemClick,
                onRemoveContinue = onRemoveContinue,
                onMarkContinueWatched = onMarkContinueWatched,
                onRemoveMyList = onRemoveMyList,
                onMarkUpNextWatched = onMarkUpNextWatched,
                onRemoveUpNext = onRemoveUpNext,
                onClose = { menu = null },
                onCancel = {
                    menuFocusReturn = keyOf(open.row, open.virtual)
                    menu = null
                },
                onPendingFocus = { pendingFocus = it },
            )
        }
    }
}

/** Una sección de la página: se apaga al quedar por encima de la enfocada y pasa ▲ ▼ a la de al lado. */
@Composable
private fun Section(visible: Boolean, onUp: () -> Boolean, onDown: () -> Boolean, content: @Composable () -> Unit) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (LocalLightweightUi.current) snap() else tween(if (visible) 260 else 140),
        label = "section",
    )
    Box(
        Modifier
            .graphicsLayer { this.alpha = alpha }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> onUp()
                    Key.DirectionDown -> onDown()
                    else -> false
                }
            },
    ) { content() }
}

/** Logo, datos y sinopsis del título enfocado, siempre en el mismo sitio, encima de su fila. */
@Composable
private fun TitlePanel(data: PanelData, overview: String, visible: Boolean, modifier: Modifier = Modifier) {
    val item = data.item
    val row = data.row
    Column(modifier.fadeWith(visible), verticalArrangement = Arrangement.Bottom) {
        val logo = data.facts?.logoUrl
        if (logo != null) {
            TitleLogo(
                url = logo,
                contentDescription = item.title,
                alignment = Alignment.BottomStart,
                modifier = Modifier.size(320.dp, 84.dp),
            )
        } else {
            Text(
                text = item.title.uppercase(Lang.locale),
                fontFamily = DisplayFont,
                fontSize = 44.sp,
                lineHeight = 43.sp,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 460.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        TitleMeta(
            type = item.type,
            genre = data.facts?.genres?.firstOrNull(),
            year = item.year,
            duration = data.facts?.duration,
            ageRating = data.facts?.ageRating,
            rating = item.rating,
        )
        // Por dónde ibas ("Seguir viendo") o de qué capítulo habla la fila.
        val line = row.progress[item.key]?.label?.takeIf { row.style == RowStyle.CONTINUE } ?: episodeLine(row, item)
        if (line != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = line,
                color = Color.White,
                fontSize = 13.5.sp,
                letterSpacing = 0.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 460.dp),
            )
        }
        if (overview.isBlank()) return@Column
        Spacer(Modifier.height(if (line != null) 3.dp else 6.dp))
        Text(
            text = overview,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 13.5.sp,
            letterSpacing = 0.sp,
            lineHeight = 18.sp,
            maxLines = if (line != null) 3 else 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 400.dp),
        )
    }
}

/** Aviso a la derecha, encima de la fila: su puesto en el Top 10, si acaba de llegar o si gusta mucho. */
@Composable
private fun TitleHighlight(data: PanelData, rank: Int?, visible: Boolean, modifier: Modifier = Modifier) {
    val today = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
    val badge = remember(data.item, rank, today) { highlightBadge(data.item, rank, today) } ?: return
    val label = rank?.let { rankLabel(data.item, it) }
    HighlightChip(badge, modifier.fadeWith(visible), label = label)
}

/** De qué avisar de [item]; null si no hay nada que destacar. */
internal fun highlightBadge(item: CatalogItem, rank: Int?, today: String): FeaturedBadge? = when {
    rank != null -> FeaturedBadge.POPULAR
    item.releaseDate?.let { it <= today && daysBetween(it, today) in 0..RECENT_DAYS } == true -> FeaturedBadge.NEW
    (item.rating ?: 0f) >= ACCLAIMED_RATING -> FeaturedBadge.ACCLAIMED
    else -> null
}

private fun daysBetween(from: String, to: String): Long = runCatching {
    val format = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    (format.parse(to)!!.time - format.parse(from)!!.time) / 86_400_000L
}.getOrDefault(-1L)

@Composable
private fun Modifier.fadeWith(visible: Boolean): Modifier {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (LocalLightweightUi.current) snap() else tween(if (visible) 200 else 80),
        label = "panel",
    )
    return graphicsLayer { this.alpha = alpha }
}

private val MenuShade: Brush
    get() = Brush.verticalGradient(0f to RowBackground, 0.7f to RowBackground.copy(alpha = 0.9f), 1f to Color.Transparent)

private const val RECENT_DAYS = 45L
private const val ACCLAIMED_RATING = 8.2f
private const val PANEL_DELAY_MS = 90L
private const val FOCUS_LOST_MS = 80L
private const val FACTS_WAIT_MS = 250L

/** Con cuántos títulos de margen se pide la página siguiente. */
private const val NEAR_END_ITEMS = 8
