package com.shieldstream.tv.home

import androidx.compose.runtime.Composable
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedPluralResource

/** "3 capítulos nuevos"; null si no hay. */
@Composable
internal fun newEpisodesPill(count: Int): String? =
    if (count > 0) localizedPluralResource(StringsR.plurals.poster_new_episodes, count, count) else null
