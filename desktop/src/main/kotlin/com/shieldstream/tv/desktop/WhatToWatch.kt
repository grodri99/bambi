package com.shieldstream.tv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.WatchCompany
import com.shieldstream.tv.model.WatchMood
import com.shieldstream.tv.model.WatchPick
import com.shieldstream.tv.model.WatchTime
import java.time.LocalDate

/** «¿Qué vemos?»: tres preguntas y salen ideas que aún no se han visto, con lo de Mi lista delante. */
@Composable
fun WhatToWatchScreen(repository: DesktopRepository, library: LibraryStore, onOpen: (CatalogItem) -> Unit, onPlay: (CatalogItem) -> Unit) {
    var pick by WhatToWatchMemory::pick
    var retry by remember { mutableStateOf(0) }
    val listed = remember(library.myList) { library.myList.mapTo(HashSet()) { it.toItem().key } }
    val seen = remember(library.progress) { library.progress.filter { it.finished || it.resumable }.mapTo(HashSet()) { it.item.toItem().key } }
    var ideas by remember { mutableStateOf<Load<List<CatalogItem>>>(WhatToWatchMemory.ideas?.takeIf { it.first == pick }?.let { Load.Ok(it.second) } ?: Load.Loading) }
    LaunchedEffect(pick, retry) {
        WhatToWatchMemory.ideas?.takeIf { it.first == pick }?.let { ideas = Load.Ok(it.second); return@LaunchedEffect }
        ideas = Load.Loading
        ideas = load { repository.picks(pick, listed) { it.key in seen } }.also { if (it is Load.Ok) WhatToWatchMemory.ideas = pick to it.value }
    }
    val active = remember { ActiveTitle() }
    val list = (ideas as? Load.Ok)?.value.orEmpty()
    LaunchedEffect(list) { active.item = list.firstOrNull() }
    val item = active.item ?: list.firstOrNull()
    CompositionLocalProvider(LocalActiveTitle provides active) {
        Box(Modifier.fillMaxSize()) {
            Backdrop(item, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.72f), 0.42f to Color.Black.copy(alpha = 0.3f), 1f to Color.Transparent)))
            Column(Modifier.fillMaxSize().padding(top = 76.dp)) {
                Text("¿QUÉ VEMOS?", color = Color.White, fontFamily = BambiFonts.display, fontSize = 46.sp, modifier = Modifier.padding(start = 48.dp, bottom = 6.dp))
                Question("¿Qué apetece?", WatchMood.entries.map { it to moodLabel(it) }, pick.mood) { pick = pick.copy(mood = it, round = 0) }
                Question("¿Cuánto rato?", WatchTime.entries.map { it to timeLabel(it) }, pick.time) { pick = pick.copy(time = it, round = 0) }
                Question("¿Quién está?", WatchCompany.entries.map { it to companyLabel(it) }, pick.company, extra = "Otras ideas" to { pick = pick.copy(round = pick.round + 1) }) { pick = pick.copy(company = it, round = 0) }
                Box(Modifier.weight(1f).fillMaxWidth().padding(start = 48.dp, bottom = 12.dp), contentAlignment = Alignment.BottomStart) {
                    if (item != null) Column {
                        TitleHeader(item, lines = 2)
                        Spacer(Modifier.height(8.dp))
                        reason(item, item.key in listed)?.let { Text(it, color = BambiColors.Gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
                Box(Modifier.fillMaxWidth().height(196.dp)) {
                    when (val state = ideas) {
                        Load.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = BambiColors.Accent) }
                        is Load.Failed -> Row(Modifier.padding(start = 48.dp, top = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("No se han podido cargar las ideas", color = Color.White, fontSize = 16.sp)
                            Spacer(Modifier.width(18.dp))
                            PillButton("Reintentar", null) { retry++ }
                        }
                        is Load.Ok -> if (state.value.isEmpty()) {
                            Text("No hay nada que encaje con todo eso. Prueba con otro rato u otra compañía.", color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(start = 48.dp, top = 40.dp))
                        } else {
                            val row = rememberLazyListState()
                            LaunchedEffect(pick) { row.scrollToItem(0) }
                            BambiLazyRow(state = row, contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(TitleCardGap)) {
                                items(state.value, key = { it.key }) { idea ->
                                    // Clic: la ficha. Clic derecho: empezar ya.
                                    androidx.compose.foundation.ContextMenuArea(items = {
                                        listOf(
                                            androidx.compose.foundation.ContextMenuItem("Verla ya") { onPlay(idea) },
                                            androidx.compose.foundation.ContextMenuItem("Ver ficha") { onOpen(idea) },
                                        )
                                    }) { LandscapeCard(idea, { onOpen(idea) }) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Lo contestado se recuerda mientras Bambi está abierta: al volver de una ficha todo sigue igual. */
internal object WhatToWatchMemory {
    var pick by mutableStateOf(WatchPick())
    var ideas: Pair<WatchPick, List<CatalogItem>>? = null
}

@Composable
private fun <T> Question(label: String, answers: List<Pair<T, String>>, selected: T, extra: Pair<String, () -> Unit>? = null, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp).width(164.dp))
        BambiLazyRow(Modifier.weight(1f), contentPadding = PaddingValues(end = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), arrows = false) {
            items(answers, key = { it.second }) { (value, name) -> Answer(name, value == selected) { onSelect(value) } }
            extra?.let { (name, action) -> item(key = "extra") { Spacer(Modifier.width(14.dp)); Answer("↻  $name", false, action) } }
        }
    }
}

/** La elegida se queda del color del perfil; la que tiene el puntero o el foco, en blanco. */
@Composable
private fun Answer(text: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val hot = hovered || (focused && InputMode.keyboard)
    Box(
        Modifier.height(38.dp).clip(BambiShapes.Pill)
            .background(if (selected) BambiColors.Accent else if (hot) Color.White else Color.White.copy(alpha = 0.12f))
            .border(if (hot) 2.dp else 1.dp, if (hot) Color.White else Color.White.copy(alpha = 0.14f), BambiShapes.Pill)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (selected) BambiColors.OnAccent else if (hot) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** Por qué sale esta idea. */
internal fun reason(item: CatalogItem, listed: Boolean, year: Int = LocalDate.now().year): String? {
    val rating = item.rating ?: 0f
    val made = item.year ?: 0
    return when {
        listed -> "La tienes en Mi lista"
        rating >= 8f -> "De las mejor valoradas"
        made == year -> "De este año"
        made in 1..(year - 25) -> "Un clásico que aguanta"
        rating >= 7f -> "Gusta a casi todo el mundo"
        else -> null
    }
}

private fun moodLabel(mood: WatchMood) = when (mood) {
    WatchMood.LAUGH -> "Reír"
    WatchMood.THRILL -> "Tensión"
    WatchMood.ACTION -> "Acción"
    WatchMood.CRY -> "Emocionarse"
    WatchMood.LOVE -> "Amor"
    WatchMood.FEAR -> "Miedo"
    WatchMood.MYSTERY -> "Misterio"
    WatchMood.THINK -> "Pensar"
    WatchMood.ESCAPE -> "Evadirse"
    WatchMood.REAL -> "Hechos reales"
    WatchMood.CLASSIC -> "Un clásico"
    WatchMood.ANYTHING -> "Lo que sea"
}

private fun timeLabel(time: WatchTime) = when (time) {
    WatchTime.ANY -> "Da igual"
    WatchTime.EPISODE -> "Un capítulo"
    WatchTime.SHORT -> "Hora y media"
    WatchTime.MEDIUM -> "Dos horas"
    WatchTime.LONG -> "Sin prisa"
}

private fun companyLabel(company: WatchCompany) = when (company) {
    WatchCompany.ALONE -> "Solo yo"
    WatchCompany.COUPLE -> "En pareja"
    WatchCompany.FRIENDS -> "Con amigos"
    WatchCompany.FAMILY -> "En familia"
}
