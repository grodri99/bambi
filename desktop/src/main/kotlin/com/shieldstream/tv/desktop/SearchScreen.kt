package com.shieldstream.tv.desktop

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import kotlinx.coroutines.delay

/** Lo escrito en Buscar: se conserva al volver de una ficha. */
class SearchState {
    internal var field by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))

    /** Cambia el texto y deja el cursor al final, para seguir con el teclado del PC. */
    internal fun put(text: String) {
        field = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))
    }
}

@Composable
fun SearchScreen(
    repository: DesktopRepository,
    onOpen: (CatalogItem) -> Unit,
    kids: Boolean = false,
    /** Perfil infantil: pedir a un adulto lo que no es para niños. */
    onRequest: ((CatalogItem) -> Unit)? = null,
    isRequested: (CatalogItem) -> Boolean = { false },
    library: LibraryStore? = null,
    state: SearchState = remember { SearchState() },
) {
    val query = state.field.text
    var results by remember { mutableStateOf<Load<List<CatalogItem>>>(Load.Ok(emptyList())) }
    var outside by remember { mutableStateOf(emptyList<CatalogItem>()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            results = Load.Ok(emptyList())
            return@LaunchedEffect
        }
        delay(400)
        results = Load.Loading
        results = load { repository.search(query, kids) }
        outside = if (kids && onRequest != null) runCatching { repository.searchOutsideKids(query) }.getOrDefault(emptyList()) else emptyList()
    }
    // Sin escribir nada: lo más visto hoy, como en la tele.
    val today by androidx.compose.runtime.produceState(emptyList<CatalogItem>(), kids) {
        value = runCatching { if (kids) repository.homeRows(Catalog.ALL, true).firstOrNull()?.items.orEmpty() else repository.top10(Catalog.ALL) }.getOrDefault(emptyList())
    }
    fun put(text: String) {
        state.put(text)
        runCatching { focus.requestFocus() }
    }
    var qwerty by remember { mutableStateOf(SearchKeyboard.qwerty) }
    // Como en la tele: el buscador y el teclado a la izquierda y los resultados a la derecha. Se puede escribir con el del
    // PC en cualquier momento: el campo tiene siempre el foco.
    androidx.compose.foundation.layout.Row(Modifier.fillMaxSize().padding(top = 100.dp)) {
        Column(Modifier.width(if (qwerty) 566.dp else 420.dp).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(start = 48.dp, end = 20.dp, bottom = 24.dp)) {
            androidx.compose.foundation.text.BasicTextField(
                value = state.field,
                onValueChange = { state.field = it },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 20.sp, fontFamily = BambiFonts.ui, fontWeight = FontWeight.Medium),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                decorationBox = { field ->
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().height(60.dp).background(KeyColor, KeyShape).padding(horizontal = 18.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Icon(AppIcons.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(13.dp))
                        Box(Modifier.weight(1f), contentAlignment = androidx.compose.ui.Alignment.CenterStart) {
                            if (query.isEmpty()) Text("Buscar", color = Color.White.copy(alpha = 0.45f), fontSize = 20.sp, fontWeight = FontWeight.Medium)
                            field()
                        }
                    }
                },
            )
            Spacer(Modifier.height(20.dp))
            OnScreenKeyboard(
                qwerty, onKey = { put(state.field.text + it) }, onDelete = { put(state.field.text.dropLast(1)) }, onClear = { put("") },
                onLayout = { qwerty = !qwerty; SearchKeyboard.qwerty = qwerty },
            )
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val recent = library?.recentSearches.orEmpty()
            if (query.isBlank() && recent.isNotEmpty()) {
                Heading("Búsquedas recientes")
                BambiLazyRow(Modifier.padding(bottom = 22.dp), contentPadding = PaddingValues(start = 15.dp, end = 48.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), arrows = false) {
                    items(recent.size, key = { recent[it] }) { i -> ChipButton(recent[i]) { put(recent[i]) } }
                    item(key = "forget") { GhostButton("Borrar") { library?.forgetSearches() } }
                }
            }
            val r = results
            Heading(
                when {
                    query.isBlank() -> "Lo más visto hoy"
                    r == Load.Loading -> "Buscando…"
                    r is Load.Failed -> r.message
                    r is Load.Ok && r.value.isEmpty() && outside.isEmpty() -> "Sin resultados para «$query»"
                    else -> "Resultados para «$query»"
                },
            )
            val shown = if (query.isBlank()) today else (r as? Load.Ok)?.value.orEmpty()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (BambiColors.Classic) TitleCardWidth else 224.dp),
                contentPadding = PaddingValues(start = 15.dp, end = 48.dp, top = 10.dp, bottom = 50.dp),
                horizontalArrangement = Arrangement.spacedBy(maxOf(TitleCardGap, 10.dp)),
                verticalArrangement = Arrangement.spacedBy(if (BambiColors.Classic) 20.dp else 14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(shown, key = { it.key }) { SearchCard(it) { library?.rememberSearch(query); onOpen(it) } }
                if (query.isNotBlank() && outside.isNotEmpty() && onRequest != null) {
                    item(key = "outside", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.padding(top = 15.dp)) {
                            Text("Pídeselo a un adulto", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text("Estos títulos no son para perfiles infantiles. Si un adulto lo aprueba, aparecerá en tu Mi lista.", color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp)
                        }
                    }
                    items(outside, key = { "out-" + it.key }) { item ->
                        val asked = isRequested(item)
                        Box {
                            SearchCard(item) { if (!asked) onRequest(item) }
                            Column(
                                Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f), BambiShapes.Poster), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                androidx.compose.material3.Icon(if (asked) AppIcons.Check else AppIcons.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                                Text(if (asked) "Pedido" else "Pedir", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** El teclado elegido se recuerda mientras Bambi está abierto. */
private object SearchKeyboard {
    var qwerty = false
}

@Composable
private fun Heading(text: String) =
    Text(text, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = 15.dp, end = 48.dp, bottom = 10.dp))

/** La carátula llena su hueco de la cuadrícula. */
@Composable
private fun SearchCard(item: CatalogItem, onClick: () -> Unit) {
    if (BambiColors.Classic) return TitleCard(item, onClick)
    androidx.compose.foundation.layout.BoxWithConstraints { LandscapeCard(item, onClick, width = maxWidth) }
}

private val KeyColor get() = if (BambiColors.FloatingBar) Color(0xFF16161D) else if (BambiColors.Background == Color.Black) Color(0xFF0C0C0C) else Color(0xFF1C1C1F)
private val KeyShape get() = androidx.compose.foundation.shape.RoundedCornerShape(if (BambiColors.FloatingBar) 15.dp else 5.dp)
private val KeyGap = 5.dp

/** El teclado de la tele, para el ratón o un mando: letras y números en seis columnas o QWERTY con Ñ. */
@Composable
fun OnScreenKeyboard(qwerty: Boolean, onKey: (String) -> Unit, onDelete: () -> Unit, onClear: () -> Unit, onLayout: () -> Unit) {
    val rows = if (qwerty) listOf("1234567890", "qwertyuiop", "asdfghjklñ", "zxcvbnm") else "abcdefghijklmnopqrstuvwxyz1234567890".chunked(6)
    val key = if (qwerty) 45.dp else 54.dp
    val columns = if (qwerty) 10 else 6
    val full = key * columns + KeyGap * (columns - 1)
    val wide = 112.dp
    Column(verticalArrangement = Arrangement.spacedBy(KeyGap)) {
        rows.forEach { row ->
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) { row.forEach { c -> KeyCap(key, c.uppercase()) { onKey(c.toString()) } } }
        }
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
            KeyCap(full - key - wide - KeyGap * 2, "Espacio") { onKey(" ") }
            KeyCap(key, null, AppIcons.Backspace, onDelete)
            KeyCap(wide, "Borrar", onClick = onClear)
        }
        KeyCap(full, if (qwerty) "ABC" else "QWERTY", onClick = onLayout)
    }
}

@Composable
private fun KeyCap(width: androidx.compose.ui.unit.Dp, label: String?, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val active = interaction.collectIsHoveredAsState().value || (interaction.collectIsFocusedAsState().value && InputMode.keyboard)
    val ink = if (active) Color.Black else Color.White
    Box(
        Modifier.width(width).height(51.dp).background(if (active) Color.White else KeyColor, KeyShape)
            .border(1.dp, if (active) Color.White else Color.White.copy(alpha = 0.1f), KeyShape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        if (icon != null) androidx.compose.material3.Icon(icon, contentDescription = "Borrar la última letra", tint = ink, modifier = Modifier.size(25.dp))
        else Text(label.orEmpty(), color = ink, fontSize = if (label?.length == 1) 20.sp else 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
