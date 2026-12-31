package com.shieldstream.tv.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.DeviceCapabilities
import com.shieldstream.tv.model.DeviceOptimization
import com.shieldstream.tv.model.EqualizerPreset
import com.shieldstream.tv.model.MemoryProfile
import com.shieldstream.tv.model.PlaybackPriority
import com.shieldstream.tv.model.PreferredQuality
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.Choice
import com.shieldstream.tv.strings.R as StringsR

// Ajustes → Reproducción, audio y qué fuente se pone.

@Composable
internal fun AutoNextSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.autoNextEpisode.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_autoplay_next_episode),
        help = localizedStringResource(StringsR.string.settings_shows_during_the_credits_next_episode_appears),
        checked = enabled,
        onChange = viewModel::setAutoNextEpisode,
    )
}

@Composable
internal fun SwitchPickedSourceSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.switchFromPickedSource.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_switch_picked_source),
        help = localizedStringResource(StringsR.string.settings_switch_picked_source_detail),
        checked = enabled,
        onChange = viewModel::setSwitchFromPickedSource,
    )
}

@Composable
internal fun TracksPanelStyleSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val card by viewModel.tracksPanelCard.collectAsStateWithLifecycle()
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_tracks_panel),
        help = localizedStringResource(StringsR.string.settings_tracks_panel_hint),
        choices = listOf(
            Choice(localizedStringResource(StringsR.string.settings_tracks_panel_transparent)),
            Choice(localizedStringResource(StringsR.string.settings_tracks_panel_card)),
        ),
        selected = if (card) 1 else 0,
        onSelect = { viewModel.setTracksPanelCard(it == 1) },
    )
}

@Composable
internal fun VoiceBoostSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val level by viewModel.voiceBoost.collectAsStateWithLifecycle()
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_voice_boost),
        help = localizedStringResource(StringsR.string.settings_voice_boost_hint),
        choices = listOf(
            Choice(localizedStringResource(StringsR.string.settings_off_9847b4)),
            Choice(localizedStringResource(StringsR.string.settings_voice_boost_soft)),
            Choice(localizedStringResource(StringsR.string.settings_voice_boost_strong)),
        ),
        selected = level.coerceIn(0, 2),
        onSelect = { viewModel.shiftVoiceBoost(it - level) },
    )
}

@Composable
internal fun EqualizerSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val preset by viewModel.equalizerPreset.collectAsStateWithLifecycle()
    val all = EqualizerPreset.entries
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_equalizer),
        help = localizedStringResource(StringsR.string.settings_equalizer_hint),
        choices = all.map {
            Choice(
                localizedStringResource(
                    when (it) {
                        EqualizerPreset.OFF -> StringsR.string.settings_off_9847b4
                        EqualizerPreset.VOICES -> StringsR.string.settings_eq_voices
                        EqualizerPreset.NIGHT -> StringsR.string.settings_eq_night
                        EqualizerPreset.BASS -> StringsR.string.settings_eq_bass
                        EqualizerPreset.TREBLE -> StringsR.string.settings_eq_treble
                    },
                ),
            )
        },
        selected = all.indexOf(preset),
        onSelect = { viewModel.shiftEqualizer(it - all.indexOf(preset)) },
    )
}

@Composable
internal fun AutoSoftwareAudioSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.autoSoftwareAudio.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_auto_software_audio),
        help = localizedStringResource(StringsR.string.settings_auto_software_audio_summary),
        checked = enabled,
        onChange = viewModel::setAutoSoftwareAudio,
    )
}

@Composable
internal fun ExternalPlayerSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.externalPlayer.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_external_player),
        help = localizedStringResource(StringsR.string.settings_external_player_summary),
        checked = enabled,
        onChange = viewModel::setExternalPlayer,
    )
}

@Composable
internal fun SoftwareAudioDecodingSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.softwareAudioDecoding.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_software_audio_decoding),
        help = localizedStringResource(StringsR.string.settings_software_audio_decoding_hint),
        checked = enabled,
        onChange = viewModel::setSoftwareAudioDecoding,
    )
}

@Composable
internal fun AutoSkipIntroSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.autoSkipIntro.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_auto_skip_intro),
        help = localizedStringResource(StringsR.string.settings_auto_skip_intro_hint),
        checked = enabled,
        onChange = viewModel::setAutoSkipIntro,
    )
}

@Composable
internal fun MatchContentFrameRateSetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.matchContentFrameRate.collectAsStateWithLifecycle()
    SwitchSetting(
        title = localizedStringResource(StringsR.string.settings_match_content_frame_rate),
        help = localizedStringResource(StringsR.string.settings_match_content_frame_rate_explanation),
        checked = enabled,
        onChange = viewModel::setMatchContentFrameRate,
    )
}

@Composable
internal fun ExperimentalSyncSetting(enabled: Boolean, onChange: (Boolean) -> Unit) = SwitchSetting(
    title = localizedStringResource(StringsR.string.settings_experimental_subtitle_sync),
    help = localizedStringResource(StringsR.string.settings_sync_demux_explanation),
    checked = enabled,
    onChange = onChange,
)

@Composable
internal fun DeviceOptimizationSetting(
    optimization: DeviceOptimization,
    capabilities: DeviceCapabilities,
    memoryProfile: MemoryProfile,
    onChange: (DeviceOptimization) -> Unit,
) {
    val codecs = capabilities.hardwareVideoCodecs
        .sortedBy { it.ordinal }
        .joinToString(" · ") { it.label }
        .ifBlank { localizedStringResource(StringsR.string.settings_none_detected) }
    val hdr = capabilities.supportedHdr
        .sortedBy { it.rank }
        .joinToString(" · ") { it.label }
        .ifBlank { localizedStringResource(StringsR.string.settings_no_hdr_detected) }
    val memory = if (optimization == DeviceOptimization.AUTOMATIC && memoryProfile == MemoryProfile.CONSTRAINED) {
        " · " + localizedStringResource(StringsR.string.settings_constrained_memory)
    } else {
        ""
    }
    val options = listOf(DeviceOptimization.AUTOMATIC, DeviceOptimization.CUSTOM)
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_device_optimization),
        help = "${capabilities.model} · ${capabilities.heapLimitBytes / (1024 * 1024)} MB$memory\n$codecs\n$hdr",
        choices = listOf(
            Choice(
                localizedStringResource(StringsR.string.settings_automatic),
                localizedStringResource(StringsR.string.settings_bambi_adapts_memory_buffering_thumbnails_and_sources),
            ),
            Choice(
                localizedStringResource(StringsR.string.settings_custom),
                localizedStringResource(StringsR.string.settings_uses_your_manual_settings_and_shield_compatible),
            ),
        ),
        selected = options.indexOf(optimization),
        onSelect = { onChange(options[it]) },
    )
}

@Composable
internal fun SeekModeSetting(thumbnails: Boolean, onChange: (Boolean) -> Unit) {
    val withThumbnails = localizedStringResource(StringsR.string.settings_pause_and_show_thumbnails_of_the_chosen)
    val skips = localizedStringResource(StringsR.string.settings_skip_forward_or_back_10_s_instantly)
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_seeking_in_the_player),
        help = if (thumbnails) withThumbnails else skips,
        choices = listOf(
            Choice(localizedStringResource(StringsR.string.settings_thumbnails), withThumbnails),
            Choice(localizedStringResource(StringsR.string.settings_10_s_skips), skips),
        ),
        selected = if (thumbnails) 0 else 1,
        onSelect = { onChange(it == 0) },
    )
}

@Composable
internal fun BufferSetting(seconds: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val steps = remember { (MIN_BUFFER..MAX_BUFFER step 10).toList() }
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_player_buffer),
        help = when {
            !enabled -> localizedStringResource(StringsR.string.settings_chosen_automatically_from_the_available_memory)
            seconds <= 40 -> localizedStringResource(StringsR.string.settings_lightweight_5_s_back_buffer_up_to)
            else -> localizedStringResource(StringsR.string.settings_seconds_of_video_buffered_ahead_use_to)
        },
        choices = steps.map { Choice("$it s") },
        selected = steps.indexOf(seconds),
        value = if (enabled) "$seconds s" else "${localizedStringResource(StringsR.string.settings_automatic_8e7638)} · $seconds s",
        onSelect = { onChange(steps[it] - seconds) },
        enabled = enabled,
    )
}

private const val MIN_BUFFER = 20

private const val MAX_BUFFER = 100

/** Ajustes → Al pulsar Reproducir: calidad primero, castellano primero o solo castellano (del perfil activo). */
@Composable
internal fun PlaybackPrioritySetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val priority by viewModel.playbackPriority.collectAsStateWithLifecycle()
    val all = PlaybackPriority.entries
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_play_priority),
        help = localizedStringResource(StringsR.string.settings_play_priority_hint),
        choices = all.map {
            Choice(
                localizedStringResource(
                    when (it) {
                        PlaybackPriority.QUALITY_FIRST -> StringsR.string.settings_play_priority_quality
                        PlaybackPriority.SPANISH_FIRST -> StringsR.string.settings_play_priority_spanish
                        PlaybackPriority.SPANISH_ONLY -> StringsR.string.settings_play_priority_spanish_only
                    },
                ),
            )
        },
        selected = all.indexOf(priority),
        onSelect = { viewModel.setPlaybackPriority(all[it]) },
    )
}

/** Ajustes → Calidad preferida: la mejor que no pase de este tope va primero. */
@Composable
internal fun PreferredQualitySetting(viewModel: SettingsViewModel = hiltViewModel()) {
    val quality by viewModel.preferredQuality.collectAsStateWithLifecycle()
    val all = PreferredQuality.entries
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_preferred_quality),
        help = localizedStringResource(StringsR.string.settings_preferred_quality_hint),
        choices = all.map {
            Choice(
                localizedStringResource(
                    when (it) {
                        PreferredQuality.DV_4K -> StringsR.string.settings_quality_dv_4k
                        PreferredQuality.HDR_4K -> StringsR.string.settings_quality_hdr_4k
                        PreferredQuality.UHD_SDR -> StringsR.string.settings_quality_4k_sdr
                        PreferredQuality.FHD -> StringsR.string.settings_quality_1080
                        PreferredQuality.HD -> StringsR.string.settings_quality_720
                    },
                ),
            )
        },
        selected = all.indexOf(quality),
        onSelect = { viewModel.setPreferredQuality(all[it]) },
    )
}
