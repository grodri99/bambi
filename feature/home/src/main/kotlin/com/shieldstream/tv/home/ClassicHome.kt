package com.shieldstream.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.requestFocusWithRetry

// Tema Clásico → el Inicio de antes de la 1.0.11: la portada con las categorías en una pantalla y las filas en otra.

/** Dónde estaba el foco en la portada, para volver ahí desde las filas. */
private enum class TopFocus { HERO, CHIPS }

@Composable
internal fun ClassicHome(
    rows: List<CatalogRow>,
    top: HomeTop,
    onItemClick: (CatalogItem) -> Unit,
    browser: @Composable (onExitTop: () -> Unit, onBack: () -> Unit) -> Unit,
) {
    var inRows by rememberSaveable { mutableStateOf(false) }
    var topFocus by rememberSaveable { mutableStateOf(TopFocus.HERO) }
    val saveable = rememberSaveableStateHolder()
    // Al pasar de la portada a las filas desaparece lo enfocado y lo nuevo pide el foco un instante después. Mientras,
    // se aparca aquí: si no, caía en el menú de arriba y la pantalla daba un salto.
    var parkingFocus by remember { mutableStateOf(false) }
    val parkingRequester = remember { FocusRequester() }
    fun showRows(show: Boolean) {
        parkingFocus = true
        inRows = show
    }
    LaunchedEffect(parkingFocus) {
        if (parkingFocus) runCatching { parkingRequester.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(parkingRequester)
            .onFocusChanged { if (it.hasFocus && !it.isFocused) parkingFocus = false }
            .focusProperties { canFocus = parkingFocus }
            .focusTarget(),
    ) {
        if (inRows && rows.isNotEmpty()) saveable.SaveableStateProvider("rows") {
            browser(
                {
                    topFocus = TopFocus.CHIPS
                    showRows(false)
                },
                {
                    topFocus = if (top.featured.isNotEmpty()) TopFocus.HERO else TopFocus.CHIPS
                    showRows(false)
                },
            )
        } else saveable.SaveableStateProvider("billboard") {
            ClassicBillboard(
                top = top,
                initialFocus = topFocus,
                onFocusChange = { topFocus = it },
                onItemClick = onItemClick,
                onEnterRows = { if (rows.isNotEmpty()) showRows(true) },
            )
        }
    }
}

@Composable
private fun ClassicBillboard(
    top: HomeTop,
    initialFocus: TopFocus,
    onFocusChange: (TopFocus) -> Unit,
    onItemClick: (CatalogItem) -> Unit,
    onEnterRows: () -> Unit,
) {
    val heroRequester = remember { FocusRequester() }
    val chipsRequester = remember { FocusRequester() }
    var topBarFocused by remember { mutableStateOf(false) }
    val hasHero = top.featured.isNotEmpty()
    LaunchedEffect(Unit) {
        withFrameNanos { }
        when {
            top.preferTopBarFocus -> {
                top.focusTopBar()
                top.onTopBarFocusConsumed()
            }
            initialFocus == TopFocus.HERO && hasHero -> heroRequester.requestFocusWithRetry()
            else -> chipsRequester.requestFocusWithRetry()
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            // Tablets: deslizar hacia arriba lleva a las filas, como ▼ con el mando.
            .pointerInput(Unit) {
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onVerticalDrag = { _, dy -> dragged += dy },
                    onDragEnd = { if (dragged < -SWIPE_TO_ROWS_PX) onEnterRows() },
                )
            }
            .background(BillboardBackground)
            .onBackKey(enabled = !topBarFocused) { top.focusTopBar() },
    ) {
        top.topBar(
            Modifier
                .onFocusChanged { topBarFocused = it.hasFocus }
                .onDown { (if (hasHero) heroRequester else chipsRequester).requestFocus() },
        )
        if (hasHero) {
            ClassicCarousel(
                items = top.featured,
                onOpen = onItemClick,
                trailersEnabled = top.trailersEnabled,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(heroRequester)
                    // ▲ va a la pestaña activa del menú y ▼ al botón de categoría recordado, no a lo que caiga más cerca.
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionUp -> top.focusTopBar()
                            Key.DirectionDown -> runCatching { chipsRequester.requestFocus() }
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    }
                    .onFocusChanged { if (it.isFocused) onFocusChange(TopFocus.HERO) },
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        HomeChips(
            categories = top.categories,
            onOpen = top.onOpenCategory,
            onSurprise = top.onSurprise.takeIf { top.onWhatToWatch == null },
            onPlaySomething = top.onPlaySomething,
            onWhatToWatch = top.onWhatToWatch,
            year = top.year,
            onYear = top.onYear,
        ) { chips ->
            ClassicChipsRow(
                chips = chips,
                requester = chipsRequester,
                onUp = { if (hasHero) runCatching { heroRequester.requestFocus() } else top.focusTopBar() },
                onFocused = { onFocusChange(TopFocus.CHIPS) },
                onDown = onEnterRows,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
}

private fun Modifier.onDown(action: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    val down = event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown
    if (down) runCatching(action)
    down
}

private const val SWIPE_TO_ROWS_PX = 120f
