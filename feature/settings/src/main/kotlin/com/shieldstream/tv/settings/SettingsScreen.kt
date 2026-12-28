package com.shieldstream.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.model.AudioCodec
import com.shieldstream.tv.model.DeviceOptimization
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.settings.transfer.ClearCacheSetting
import com.shieldstream.tv.settings.transfer.DeviceTransferSetting
import com.shieldstream.tv.settings.update.UpdateSetting
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.strings.sectionResource
import com.shieldstream.tv.ui.component.ProvideMinimalScroll
import com.shieldstream.tv.ui.component.SideMenuItem
import com.shieldstream.tv.ui.component.fadeEdges
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.restartApp
import com.shieldstream.tv.ui.component.throttleVerticalRepeat
import com.shieldstream.tv.ui.theme.AppSpacing
import com.shieldstream.tv.strings.R as StringsR

/**
 * Ajustes: las secciones a la izquierda y, a la derecha, los ajustes de la que tiene el foco. Lo que hace cada uno se
 * explica abajo al pasar por él.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSetup: () -> Unit = {},
    onOpenPhoneConfig: () -> Unit = {},
    onOpenPhoneRemote: () -> Unit = {},
    onOpenAddons: () -> Unit = {},
    onOpenRequests: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(SettingsBackground)) {
        val ready = state as? SettingsUiState.Ready
        if (ready == null) {
            // Aún leyendo: Atrás tiene que funcionar igual.
            Box(Modifier.fillMaxSize().onBackKey(enabled = true, onBack = onBack))
            return@Box
        }
        val sections = settingsSections(
            state = ready,
            viewModel = viewModel,
            onEditKey = { if (it == ApiService.AIOSTREAMS) onOpenAddons() else viewModel.openEditor(it) },
            onOpenSetup = onOpenSetup,
            onOpenPhoneConfig = onOpenPhoneConfig,
            onOpenPhoneRemote = onOpenPhoneRemote,
            onOpenRequests = onOpenRequests,
        )
        SettingsPanes(sections = sections, covered = ready.editor != null, onBack = onBack)
        ready.editor?.let { editor ->
            KeyEditorDialog(
                editor = editor,
                onSave = viewModel::saveKey,
                onRemove = viewModel::removeKey,
                onClose = viewModel::closeEditor,
                onAllDebridConnected = viewModel::completeAllDebridConnect,
            )
        }
    }
}

/** Un ajuste, o el título de un grupo de ellos ([row] nulo). */
internal class SettingsEntry(val key: String, val group: String?, val row: (@Composable () -> Unit)?)

internal class SettingsSection(val title: String, val entries: List<SettingsEntry>)

private class SectionBuilder {
    val entries = mutableListOf<SettingsEntry>()

    fun group(title: String) {
        entries += SettingsEntry("group:$title", title, null)
    }

    fun row(key: String, content: @Composable () -> Unit) {
        entries += SettingsEntry(key, null, content)
    }
}

private fun section(title: String, build: SectionBuilder.() -> Unit) = SettingsSection(title, SectionBuilder().apply(build).entries)

@Composable
internal fun SettingsPanes(sections: List<SettingsSection>, covered: Boolean, onBack: () -> Unit) {
    // Al volver de otra pantalla (Addons, el móvil…) se sigue donde se estaba.
    var current by rememberSaveable { mutableIntStateOf(0) }
    var row by rememberSaveable { mutableIntStateOf(0) }
    var inRows by rememberSaveable { mutableStateOf(false) }
    val section = sections[current.coerceIn(sections.indices)]
    val help = remember { SettingsHelp() }
    val menu = remember { HashMap<Int, FocusRequester>() }
    val rows = remember(current) { HashMap<Int, FocusRequester>() }
    val firstRow = section.entries.indexOfFirst { it.row != null }

    /** Al ajuste en el que se estaba; si ya no está a la vista, al primero de la sección. */
    fun focusRows(): Boolean = listOf(row, firstRow).any { index ->
        rows[index]?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true
    }

    // Al abrir, el menú; al volver de otra pantalla o cerrar el editor de claves, el mismo ajuste.
    LaunchedEffect(covered) {
        if (covered) return@LaunchedEffect
        if (!inRows || !rows.getOrPut(row) { FocusRequester() }.let { it.requestFocusWithRetry(); focusRows() }) {
            menu.getOrPut(current) { FocusRequester() }.requestFocusWithRetry()
        }
    }

    CompositionLocalProvider(LocalSettingsHelp provides help) {
        Row(
            Modifier
                .fillMaxSize()
                .onBackKey(enabled = !covered) {
                    if (inRows) menu[current]?.let { runCatching { it.requestFocus() } } else onBack()
                }
                .padding(start = AppSpacing.ScreenEdge, end = AppSpacing.ScreenEdge, top = 36.dp),
        ) {
            Column(Modifier.width(MenuWidth).fillMaxHeight()) {
                PaneTitle(localizedStringResource(StringsR.string.settings_settings))
                ProvideMinimalScroll(margin = 24.dp) {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        modifier = Modifier
                            .fillMaxHeight()
                            .focusProperties {
                                onEnter = {
                                    if (requestedFocusDirection == FocusDirection.Left) runCatching { menu[current]?.requestFocus() }
                                }
                            }
                            .focusGroup(),
                    ) {
                        itemsIndexed(sections, key = { _, it -> it.title }) { index, item ->
                            SideMenuItem(
                                text = item.title,
                                selected = index == current,
                                onFocus = {
                                    if (index != current) {
                                        current = index
                                        row = 0
                                    }
                                    inRows = false
                                    help.text = ""
                                },
                                onClick = { focusRows() },
                                modifier = Modifier.focusRequester(menu.getOrPut(index) { FocusRequester() }),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(PaneGap))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                PaneTitle(section.title)
                Box(Modifier.weight(1f)) {
                    key(current) {
                        val listState = rememberLazyListState()
                        ProvideMinimalScroll(margin = 34.dp) {
                            LazyColumn(
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(bottom = 24.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    // Las filas se funden con la explicación en vez de cortarse.
                                    .fadeEdges(listState)
                                    .throttleVerticalRepeat()
                                    .focusProperties {
                                        onEnter = { if (requestedFocusDirection == FocusDirection.Right) focusRows() }
                                    }
                                    .focusGroup(),
                            ) {
                                itemsIndexed(section.entries, key = { _, it -> it.key }) { index, entry ->
                                    val content = entry.row
                                    if (content == null) {
                                        // El primero va pegado al título de la sección.
                                        SettingsGroupTitle(entry.group.orEmpty(), Modifier.padding(top = if (index == 0) 0.dp else 8.dp))
                                    } else {
                                        val slot = remember(index) {
                                            RowSlot(rows.getOrPut(index) { FocusRequester() }) {
                                                row = index
                                                inRows = true
                                            }
                                        }
                                        CompositionLocalProvider(LocalRowSlot provides slot) { content() }
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    help.text,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.height(HelpHeight).padding(start = 18.dp, end = 18.dp, top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun PaneTitle(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = Modifier.padding(start = 16.dp, bottom = 16.dp),
    )
}

private val MenuWidth = 236.dp
private val PaneGap = 36.dp

/** Cuatro líneas de explicación y el margen de abajo. */
private val HelpHeight = 108.dp

@Composable
private fun settingsSections(
    state: SettingsUiState.Ready,
    viewModel: SettingsViewModel,
    onEditKey: (ApiService) -> Unit,
    onOpenSetup: () -> Unit,
    onOpenPhoneConfig: () -> Unit,
    onOpenPhoneRemote: () -> Unit,
    onOpenRequests: () -> Unit,
): List<SettingsSection> {
    val context = LocalContext.current
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val exclusions by viewModel.sourceExclusions.collectAsStateWithLifecycle()
    val brokenSources by viewModel.brokenSourceCount.collectAsStateWithLifecycle()
    val showRequests by viewModel.isAdmin.collectAsStateWithLifecycle()
    val pendingRequests by viewModel.pendingRequestCount.collectAsStateWithLifecycle()
    // Varios buscadores comparten nombre y se encienden juntos.
    val finders = SourceProvider.entries.map { it to localizedStringResource(it.sectionResource) }

    val servicesTitle = localizedStringResource(StringsR.string.settings_section_services)
    val debridGroup = localizedStringResource(StringsR.string.settings_debrid_service)
    val otherGroup = localizedStringResource(StringsR.string.settings_other_services)
    val sourcesTitle = localizedStringResource(StringsR.string.settings_section_sources)
    val pickingGroup = localizedStringResource(StringsR.string.settings_group_picking)
    val findersGroup = localizedStringResource(StringsR.string.settings_source_finders)
    val filtersGroup = localizedStringResource(StringsR.string.settings_source_exclusions)
    val filtersHelp = localizedStringResource(StringsR.string.settings_source_exclusions_summary)
    val audioFilterHelp = localizedStringResource(StringsR.string.settings_audio_codec_exclusions_summary)
    val qualityTitle = localizedStringResource(StringsR.string.settings_quality)
    val videoTitle = localizedStringResource(StringsR.string.settings_video_features)
    val audioTitle = localizedStringResource(StringsR.string.settings_audio_codecs)
    val appearanceTitle = localizedStringResource(StringsR.string.settings_appearance)
    val homeTitle = localizedStringResource(StringsR.string.settings_home)
    val playbackTitle = localizedStringResource(StringsR.string.settings_playback)
    val audioSectionTitle = localizedStringResource(StringsR.string.settings_section_audio)
    val downloadsTitle = localizedStringResource(StringsR.string.settings_section_downloads)
    val devicesTitle = localizedStringResource(StringsR.string.settings_section_devices)
    val systemTitle = localizedStringResource(StringsR.string.settings_section_system)

    return listOf(
        section(servicesTitle) {
            group(debridGroup)
            row("debrid") { DebridSetting(active = state.debrid, onChange = viewModel::setDebrid) }
            val debrid = state.services.first { it.service == state.debrid.apiService }
            row("debrid_key") {
                ServiceSetting(
                    ui = debrid,
                    onClick = { onEditKey(debrid.service) },
                    note = when {
                        state.debrid.viaTorrentio && state.debrid.supportsDirectMagnetResolution ->
                            localizedStringResource(StringsR.string.settings_native_debrid_explanation, state.debrid.title)
                        state.debrid.viaTorrentio ->
                            localizedStringResource(StringsR.string.settings_torrentio_debrid_explanation, state.debrid.title)
                        else -> localizedStringResource(StringsR.string.settings_real_debrid_connects_directly_from_the_shield)
                    },
                )
            }
            row("backup") { BackupDebridSetting() }
            group(otherGroup)
            state.services.filter { !it.service.isDebrid }.forEach { ui ->
                row(ui.service.name) {
                    ServiceSetting(
                        ui = ui,
                        onClick = { onEditKey(ui.service) },
                        note = if (ui.service == ApiService.OPENSUBTITLES) {
                            localizedStringResource(StringsR.string.settings_torrentio_sources_opensubtitles_and_podnapisi_subtitles_don)
                        } else {
                            null
                        },
                    )
                }
            }
        },
        section(sourcesTitle) {
            group(pickingGroup)
            row("priority") { PlaybackPrioritySetting() }
            row("quality") { PreferredQualitySetting() }
            row("switch") { SwitchPickedSourceSetting() }
            group(findersGroup)
            finders.distinctBy { it.second }.forEach { (provider, name) ->
                row("finder:$name") {
                    ProviderSetting(
                        provider,
                        enabled = finders.filter { it.second == name }.all { it.first in providers },
                        onToggle = { viewModel.toggleProvider(provider) },
                    )
                }
            }
            row("addons_only") { AddonsOnlySourcesSetting() }
            group(filtersGroup)
            row("filter_quality") {
                SourceFilterSetting(qualityTitle, filtersHelp, Quality.entries, { qualityLabel(it) }, exclusions.qualities, viewModel::toggleExcludedQuality)
            }
            row("filter_hdr") {
                SourceFilterSetting(videoTitle, filtersHelp, HdrType.entries, { it.label }, exclusions.hdrTypes, viewModel::toggleExcludedHdrType)
            }
            row("filter_audio") {
                SourceFilterSetting(audioTitle, audioFilterHelp, AudioCodec.entries, { it.label }, exclusions.audioCodecs, viewModel::toggleExcludedAudioCodec)
            }
            if (brokenSources > 0) {
                row("broken") { BrokenSourcesSetting(count = brokenSources, onRestore = viewModel::restoreBrokenSources) }
            }
        },
        section(appearanceTitle) {
            row("skin") { SkinSetting() }
            row("language") {
                LanguageSetting(current = state.language, onApply = { viewModel.setLanguage(it) { restartApp(context) } })
            }
            row("cast") { ShowCastSetting() }
            row("spoilers") { HideSpoilersSetting() }
            row("high_res") { HighResBackdropsSetting() }
            row("soft") { SoftBackdropsSetting() }
            row("lightweight") { LightweightModeSetting() }
            row("intro") { IntroAlwaysSetting() }
            row("screensaver") { ScreensaverSetting() }
        },
        section(homeTitle) {
            row("rows") { HomeRowsSetting() }
            row("limit") { HomeRowLimitSetting() }
            row("infinite") { InfiniteCatalogSetting() }
            row("released") { OnlyReleasedSetting() }
            row("trailers") { BillboardTrailersSetting() }
        },
        section(playbackTitle) {
            row("frame_rate") { MatchContentFrameRateSetting() }
            row("seek") { SeekModeSetting(thumbnails = state.seekThumbnails, onChange = viewModel::setSeekThumbnails) }
            row("rewind") { ResumeRewindSetting() }
            row("auto_next") { AutoNextSetting() }
            row("skip_intro") { AutoSkipIntroSetting() }
            row("pause_info") { PauseInfoSetting() }
            row("rating") { AskRatingSetting() }
            row("tracks_panel") { TracksPanelStyleSetting() }
            row("external") { ExternalPlayerSetting() }
            row("optimization") {
                DeviceOptimizationSetting(
                    optimization = state.optimization,
                    capabilities = state.capabilities,
                    memoryProfile = state.memoryProfile,
                    onChange = viewModel::setDeviceOptimization,
                )
            }
            row("buffer") {
                BufferSetting(
                    seconds = state.bufferSeconds,
                    enabled = state.optimization == DeviceOptimization.CUSTOM,
                    onChange = viewModel::changeBuffer,
                )
            }
        },
        section(audioSectionTitle) {
            row("voice") { VoiceBoostSetting() }
            row("equalizer") { EqualizerSetting() }
            row("software_audio") { SoftwareAudioDecodingSetting() }
            row("auto_software_audio") { AutoSoftwareAudioSetting() }
            row("subtitle_sync") {
                ExperimentalSyncSetting(enabled = state.experimentalSubtitleSync, onChange = viewModel::setExperimentalSubtitleSync)
            }
        },
        section(downloadsTitle) {
            row("storage") { DownloadStorageSetting() }
            row("episodes") { EpisodeNotificationsSetting() }
            if (showRequests) row("requests") { FamilyRequestsSetting(count = pendingRequests, onClick = onOpenRequests) }
        },
        section(devicesTitle) {
            row("remote") { PhoneRemoteSetting(onClick = onOpenPhoneRemote) }
            row("phone") { PhoneConfigSetting(onClick = onOpenPhoneConfig) }
            row("tv_name") { TvNameSetting() }
            row("transfer") { DeviceTransferSetting() }
        },
        section(systemTitle) {
            row("update") { UpdateSetting() }
            row("cache") { ClearCacheSetting() }
            row("setup") { SetupGuideSetting(onClick = onOpenSetup) }
            row("about") { AboutSetting() }
        },
    )
}
