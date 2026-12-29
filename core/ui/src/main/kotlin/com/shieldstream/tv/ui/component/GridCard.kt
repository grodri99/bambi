package com.shieldstream.tv.ui.component

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.TitleFacts
import com.shieldstream.tv.ui.theme.AppColors
import kotlinx.coroutines.flow.first

/** Logo y datos de cada título de las carátulas, según van llegando. */
class CardFacts(private val load: suspend (CatalogItem) -> TitleFacts?) {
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

/** Ancho de [GridCard] y huecos entre ellas en una cuadrícula: las verticales crecen al enfocarlas. */
val GridCardWidth: Dp get() = if (AppColors.Classic) PosterWidth else LandscapeWidth
val GridCardGap: Dp get() = if (AppColors.Classic) 16.dp else 6.dp
val GridRowGap: Dp get() = if (AppColors.Classic) 20.dp else 12.dp

/** Carátula horizontal con su logo para las cuadrículas (Mi lista, Buscar), Episodios y la ficha: el marco va con el foco. */
@Composable
fun GridCard(
    item: CatalogItem,
    facts: CardFacts,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    pill: String? = null,
    pillDot: Boolean = false,
    /** Vertical, como en el tema Clásico. Donde solo cabe la horizontal se pide false. */
    poster: Boolean = AppColors.Classic,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    if (poster) {
        PosterCard(item = item, onClick = onClick, modifier = modifier, onFocused = onFocused, onLongClick = onLongClick) {
            pill?.let { StatusPill(text = it, dot = pillDot, modifier = Modifier.align(Alignment.TopStart).padding(6.dp)) }
            overlay()
        }
        return
    }
    LaunchedEffect(item.key) { facts.ensure(item) }
    LandscapeCard(
        item = item,
        art = facts.art(item),
        onClick = onClick,
        onFocused = onFocused,
        onLongClick = onLongClick,
        pill = pill,
        pillDot = pillDot,
        framed = true,
        overlay = overlay,
        modifier = modifier,
    )
}
