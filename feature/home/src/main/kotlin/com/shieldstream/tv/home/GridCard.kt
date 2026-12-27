package com.shieldstream.tv.home

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedPluralResource
import com.shieldstream.tv.ui.component.LandscapeCard

/** Carátula horizontal con su logo para las cuadrículas (Mi lista, Buscar) y Episodios: el marco va con el foco. */
@Composable
internal fun GridCard(
    item: CatalogItem,
    facts: CardFacts,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    pill: String? = null,
    pillDot: Boolean = false,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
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

/** "3 capítulos nuevos"; null si no hay. */
@Composable
internal fun newEpisodesPill(count: Int): String? =
    if (count > 0) localizedPluralResource(StringsR.plurals.poster_new_episodes, count, count) else null
