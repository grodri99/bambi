package com.shieldstream.tv.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.strings.sectionResource
import com.shieldstream.tv.ui.component.Choice
import com.shieldstream.tv.ui.component.MultiChoicePanel
import com.shieldstream.tv.strings.R as StringsR

// Ajustes → Fuentes: buscadores activos, filtros y fuentes rotas.

@Composable
internal fun BrokenSourcesSetting(count: Int, onRestore: () -> Unit) = OpenSetting(
    title = localizedStringResource(StringsR.string.settings_broken_sources, count),
    help = localizedStringResource(StringsR.string.settings_broken_sources_hint),
    value = localizedStringResource(StringsR.string.settings_restore),
    onClick = onRestore,
    chevron = false,
)

@Composable
internal fun qualityLabel(quality: Quality): String = if (quality == Quality.UNKNOWN) {
    localizedStringResource(StringsR.string.settings_unknown_quality)
} else {
    quality.label
}

/** Un filtro de fuentes (calidad, imagen o sonido): se abre y se enciende o apaga cada tipo. */
@Composable
internal fun <T> SourceFilterSetting(
    title: String,
    help: String,
    values: List<T>,
    label: @Composable (T) -> String,
    excluded: Set<T>,
    onToggle: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val shown = values.count { it !in excluded }
    OpenSetting(
        title = title,
        help = help,
        value = when (shown) {
            values.size -> localizedStringResource(StringsR.string.settings_filter_all)
            0 -> localizedStringResource(StringsR.string.settings_filter_none)
            else -> localizedStringResource(StringsR.string.settings_filter_some, shown, values.size)
        },
        onClick = { open = true },
    )
    if (open) {
        MultiChoicePanel(
            title = title,
            summary = help,
            choices = values.map { Choice(label(it)) },
            checked = { values[it] !in excluded },
            onToggle = { onToggle(values[it]) },
            onClose = { open = false },
        )
    }
}

@Composable
internal fun ProviderSetting(provider: SourceProvider, enabled: Boolean, onToggle: () -> Unit) = SwitchSetting(
    title = localizedStringResource(provider.sectionResource),
    help = providerNote(provider),
    checked = enabled,
    onChange = { onToggle() },
)

@Composable
private fun providerNote(p: SourceProvider): String = when (p) {
    SourceProvider.CASTELLANO -> localizedStringResource(StringsR.string.settings_castellano_finder)
    SourceProvider.TORRENTIO -> localizedStringResource(StringsR.string.settings_the_main_finder_like_in_stremio)
    SourceProvider.PEERFLIX -> localizedStringResource(StringsR.string.settings_spanish_torrents_from_spanish_sites_dontorrent_mejortorrent)
    SourceProvider.KNABEN -> localizedStringResource(StringsR.string.settings_bambi_s_own_finders_together_the_pirate)
    SourceProvider.THEPIRATEBAY -> localizedStringResource(StringsR.string.settings_bambi_s_own_finders_together_the_pirate)
    SourceProvider.NYAA -> localizedStringResource(StringsR.string.settings_own_anime_finder_cocoscrapers_real_debrid_only)
    SourceProvider.COMET -> localizedStringResource(StringsR.string.settings_comet_with_your_real_debrid_token_sent)
    SourceProvider.AIOSTREAMS -> localizedStringResource(StringsR.string.settings_any_stremio_addon_aiostreams_comet_mediafusion_paste)
}
