package com.shieldstream.tv.home

import androidx.compose.runtime.Composable
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedPluralResource
import com.shieldstream.tv.ui.theme.AppColors

/** "3 capítulos nuevos" ("3 nuevos" en las verticales del tema Clásico); null si no hay. */
@Composable
internal fun newEpisodesPill(count: Int): String? =
    if (count > 0) {
        val text = if (AppColors.Classic) StringsR.plurals.poster_new_episodes_short else StringsR.plurals.poster_new_episodes
        localizedPluralResource(text, count, count)
    } else {
        null
    }
