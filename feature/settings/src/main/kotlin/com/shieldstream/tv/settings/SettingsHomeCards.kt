package com.shieldstream.tv.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.Choice
import com.shieldstream.tv.strings.R as StringsR

// Ajustes → Apariencia, Inicio, idioma, avisos y versión.

@Composable
internal fun FamilyRequestsSetting(count: Int, onClick: () -> Unit) = OpenSetting(
    title = localizedStringResource(StringsR.string.settings_family_requests),
    help = "",
    value = localizedStringResource(StringsR.string.settings_family_requests_pending, count),
    onClick = onClick,
)

@Composable
internal fun HomeRowLimitSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val limit by viewModel.homeRowItemLimit.collectAsStateWithLifecycle()
    val steps = remember {
        (SettingsRepository.MIN_HOME_ROW_ITEM_LIMIT..SettingsRepository.MAX_HOME_ROW_ITEM_LIMIT step SettingsRepository.HOME_ROW_ITEM_LIMIT_STEP).toList()
    }
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_items_per_home_row),
        help = localizedStringResource(StringsR.string.settings_items_per_home_row_explanation),
        choices = remember(steps) { steps.map { Choice("$it") } },
        selected = steps.indexOf(limit),
        value = "$limit",
        onSelect = { viewModel.changeHomeRowItemLimit(steps[it] - limit) },
    )
}

/** Reduce image decoding, background changes and focus animations on low-power TV boxes. */
@Composable
internal fun LightweightModeSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.lightweightUi.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_lightweight_ui),
        help = localizedStringResource(StringsR.string.settings_smaller_backdrops_no_automatic_rotation_or_focus),
        checked = enabled,
        onChange = viewModel::setLightweightUi,
    )
}

/** Blur the backdrop behind Home rows so the cards stand out. */
@Composable
internal fun SoftBackdropsSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.softBackdrops.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_soft_backdrops),
        help = localizedStringResource(StringsR.string.settings_soft_backdrops_summary),
        checked = enabled,
        onChange = viewModel::setSoftBackdrops,
    )
}

/** Intro de Bambi: siempre al abrir, o solo cuando hace falta (arranque o Inicio por recargar). */
@Composable
internal fun IntroAlwaysSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.introAlways.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_intro_always),
        help = localizedStringResource(StringsR.string.settings_intro_always_summary),
        checked = enabled,
        onChange = viewModel::setIntroAlways,
    )
}

/** Load the featured carousel and sharp Home backdrops at TMDB's original size. */
@Composable
internal fun HighResBackdropsSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.highResBackdrops.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_high_res_backdrops),
        help = localizedStringResource(StringsR.string.settings_high_res_backdrops_summary),
        checked = enabled,
        onChange = viewModel::setHighResBackdrops,
    )
}

/** Catálogo infinito: las filas siguen cargando títulos al llegar al final. */
@Composable
internal fun InfiniteCatalogSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.infiniteCatalog.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_infinite_catalog),
        help = localizedStringResource(StringsR.string.settings_infinite_catalog_summary),
        checked = enabled,
        onChange = viewModel::setInfiniteCatalog,
    )
}

/** Fuentes solo de los addons de Stremio (#15): para quien no tiene servicio debrid. */
@Composable
internal fun AddonsOnlySourcesSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.addonsOnlySources.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_addons_only),
        help = localizedStringResource(StringsR.string.settings_addons_only_summary),
        checked = enabled,
        onChange = viewModel::setAddonsOnlySources,
    )
}

/** Fuera del Inicio lo que aún no se puede ver: estrenos futuros y películas que solo están en cines. */
@Composable
internal fun OnlyReleasedSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.onlyReleased.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_only_released),
        help = localizedStringResource(StringsR.string.settings_only_released_summary),
        checked = enabled,
        onChange = viewModel::setOnlyReleased,
    )
}

/** Tráiler mudo sobre el destacado, como en Netflix. */
@Composable
internal fun BillboardTrailersSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.billboardTrailers.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_billboard_trailers),
        help = localizedStringResource(StringsR.string.settings_billboard_trailers_summary),
        checked = enabled,
        onChange = viewModel::setBillboardTrailers,
    )
}

@Composable
internal fun ShowCastSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.showCast.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_show_cast),
        help = localizedStringResource(StringsR.string.settings_show_cast_hint),
        checked = enabled,
        onChange = viewModel::setShowCast,
    )
}

@Composable
internal fun EpisodeNotificationsSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.episodeNotifications.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.setEpisodeNotifications(true)
    }
    fun enable() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.setEpisodeNotifications(true)
        }
    }
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_new_episode_notifications),
        help = localizedStringResource(StringsR.string.settings_followed_shows_only_checks_for_releases_every),
        checked = enabled,
        onChange = { if (it) enable() else viewModel.setEpisodeNotifications(false) },
    )
}

@Composable
internal fun LanguageSetting(current: AppLanguage, onApply: (AppLanguage) -> Unit) {
    ChoiceSetting(
        // En los dos idiomas: quien no entienda el puesto tiene que poder encontrarlo.
        title = "Idioma · Language",
        help = localizedStringResource(StringsR.string.settings_menus_titles_and_synopses_and_preferred_audio),
        choices = AppLanguage.entries.map { language ->
            Choice(
                language.label,
                note = when (language) {
                    current -> null
                    AppLanguage.ES -> "La app se reiniciará en español."
                    AppLanguage.EN -> "The app will restart in English."
                },
            )
        },
        selected = AppLanguage.entries.indexOf(current),
        onSelect = { onApply(AppLanguage.entries[it]) },
    )
}

@Composable
internal fun AboutSetting() {
    val context = LocalContext.current
    val version = remember {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "?"
    }
    val testing = context.packageName.endsWith(".debug")
    OpenSetting(
        title = if (testing) localizedStringResource(StringsR.string.settings_bambi_testing) else "Bambi",
        help = localizedStringResource(StringsR.string.settings_catalog_by_tmdb_sources_from_torrentio_playback),
        value = localizedStringResource(StringsR.string.settings_version, version),
        onClick = {},
        chevron = false,
    )
}
