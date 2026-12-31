package com.shieldstream.tv.data.repository

import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.DeviceOptimization
import android.content.Context
import android.os.Build
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.CatalogProvider
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.enabledSourceProviders
import com.shieldstream.tv.model.AudioCodec
import com.shieldstream.tv.model.DeviceProfile
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.SourceExclusions
import com.shieldstream.tv.model.SubtitleAppearance
import com.shieldstream.tv.model.SubtitlePreference
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext context: Context,
    private val tokenStore: TokenStore,
    private val profiles: ProfileRepository,
) : SettingsRepository {

    private val prefs = context.getSharedPreferences(AppLanguage.PREFS, Context.MODE_PRIVATE)

    /** Lo que es de este aparato y no se lleva a otro al pasar la configuración. */
    private val devicePrefs = context.getSharedPreferences("this_device", Context.MODE_PRIVATE)

    private val tokenFlow = MutableStateFlow(tokenStore.token)
    private val catalogProviderFlow = MutableStateFlow(
        runCatching { CatalogProvider.valueOf(prefs.getString(KEY_PROVIDER, null) ?: "") }
            .getOrDefault(CatalogProvider.COMBINED),
    )
    private val deviceOptimizationFlow = MutableStateFlow(
        runCatching { DeviceOptimization.valueOf(prefs.getString(KEY_DEVICE_OPTIMIZATION, null) ?: "") }
            .getOrDefault(DeviceOptimization.AUTOMATIC),
    )
    private val maxBufferFlow = MutableStateFlow(
        prefs.getInt(KEY_BUFFER, DeviceProfile.defaultBufferSeconds(Build.MODEL)),
    )
    private val seekThumbnailsFlow = MutableStateFlow<Boolean?>(
        if (prefs.contains(KEY_SEEK_THUMBNAILS)) prefs.getBoolean(KEY_SEEK_THUMBNAILS, true) else null,
    )
    private val lightweightUiFlow = MutableStateFlow(
        prefs.getBoolean(KEY_LIGHTWEIGHT_UI, DeviceProfile.lightweightUiDefault(Build.MODEL)),
    )
    override val lightweightUi: Flow<Boolean> = lightweightUiFlow
    override val lightweightUiEnabled: Boolean get() = lightweightUiFlow.value

    override suspend fun setLightweightUi(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LIGHTWEIGHT_UI, enabled).apply()
        lightweightUiFlow.value = enabled
    }

    private val introAlwaysFlow = MutableStateFlow(prefs.getBoolean(KEY_INTRO_ALWAYS, false))
    override val introAlways: Flow<Boolean> = introAlwaysFlow
    override val introAlwaysEnabled: Boolean get() = introAlwaysFlow.value

    override suspend fun setIntroAlways(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INTRO_ALWAYS, enabled).apply()
        introAlwaysFlow.value = enabled
    }

    private val skinFlow = MutableStateFlow(com.shieldstream.tv.model.AppSkin.fromName(prefs.getString(KEY_SKIN, null)))
    override val skin: Flow<com.shieldstream.tv.model.AppSkin> = skinFlow
    override val currentSkin: com.shieldstream.tv.model.AppSkin get() = skinFlow.value

    override suspend fun setSkin(skin: com.shieldstream.tv.model.AppSkin) {
        prefs.edit().putString(KEY_SKIN, skin.name).apply()
        skinFlow.value = skin
    }

    private val softBackdropsFlow = MutableStateFlow(prefs.getBoolean(KEY_SOFT_BACKDROPS, false))
    override val softBackdrops: Flow<Boolean> = softBackdropsFlow
    override val softBackdropsEnabled: Boolean get() = softBackdropsFlow.value

    override suspend fun setSoftBackdrops(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SOFT_BACKDROPS, enabled).apply()
        softBackdropsFlow.value = enabled
    }

    // Off by default: original images are several times larger to download and, decoded at 1080p,
    // take a third of the Nokia's 24 MB image memory cache each.
    private val highResBackdropsFlow = MutableStateFlow(prefs.getBoolean(KEY_HIGH_RES_BACKDROPS, false))
    override val highResBackdrops: Flow<Boolean> = highResBackdropsFlow
    override val highResBackdropsEnabled: Boolean get() = highResBackdropsFlow.value

    override suspend fun setHighResBackdrops(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HIGH_RES_BACKDROPS, enabled).apply()
        highResBackdropsFlow.value = enabled
    }

    private val infiniteCatalogFlow = MutableStateFlow(prefs.getBoolean(KEY_INFINITE_CATALOG, false))
    override val infiniteCatalog: Flow<Boolean> = infiniteCatalogFlow

    override suspend fun setInfiniteCatalog(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INFINITE_CATALOG, enabled).apply()
        infiniteCatalogFlow.value = enabled
    }

    private val addonsOnlyFlow = MutableStateFlow(prefs.getBoolean(KEY_ADDONS_ONLY, false))
    override val addonsOnlySources: Flow<Boolean> = addonsOnlyFlow

    override suspend fun setAddonsOnlySources(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ADDONS_ONLY, enabled).apply()
        addonsOnlyFlow.value = enabled
    }

    private val onlyReleasedFlow = MutableStateFlow(prefs.getBoolean(KEY_ONLY_RELEASED, true))
    override val onlyReleased: Flow<Boolean> = onlyReleasedFlow
    override val onlyReleasedEnabled: Boolean get() = onlyReleasedFlow.value

    override suspend fun setOnlyReleased(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ONLY_RELEASED, enabled).apply()
        onlyReleasedFlow.value = enabled
    }

    private val billboardTrailersFlow = MutableStateFlow(prefs.getBoolean(KEY_BILLBOARD_TRAILERS, true))
    override val billboardTrailers: Flow<Boolean> = billboardTrailersFlow
    override val billboardTrailersEnabled: Boolean get() = billboardTrailersFlow.value

    override suspend fun setBillboardTrailers(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BILLBOARD_TRAILERS, enabled).apply()
        billboardTrailersFlow.value = enabled
    }
    override val spanishFirst: Flow<Boolean> = profiles.active
        .map { it.spanishFirst || it.spanishOnlySources }.distinctUntilChanged()

    override suspend fun setSpanishFirst(enabled: Boolean) {
        profiles.save(profiles.active.value.copy(spanishFirst = enabled))
    }

    override val spanishOnlySources: Flow<Boolean> = profiles.active
        .map { it.spanishOnlySources }.distinctUntilChanged()

    override suspend fun setSpanishOnlySources(enabled: Boolean) {
        profiles.save(profiles.active.value.copy(spanishOnlySources = enabled))
    }
    override val subtitlePreference: Flow<SubtitlePreference> = profiles.active
        .map { it.subtitlePreference }.distinctUntilChanged()

    override suspend fun setSubtitlePreference(preference: SubtitlePreference) {
        profiles.save(profiles.active.value.copy(subtitlePreference = preference))
    }

    override val subtitleAppearance: Flow<SubtitleAppearance> = profiles.active
        .map { it.subtitleAppearance }.distinctUntilChanged()

    override suspend fun setSubtitleAppearance(appearance: SubtitleAppearance) {
        profiles.save(profiles.active.value.copy(subtitleAppearance = appearance.normalized()))
    }

    override val experimentalSubtitleSync: Flow<Boolean> = profiles.active
        .map { it.experimentalSubtitleSync }.distinctUntilChanged()

    override suspend fun setExperimentalSubtitleSync(enabled: Boolean) {
        profiles.save(profiles.active.value.copy(experimentalSubtitleSync = enabled))
    }

    override val matchContentFrameRate: Flow<Boolean> = profiles.active
        .map { it.matchContentFrameRate }.distinctUntilChanged()

    override suspend fun setMatchContentFrameRate(enabled: Boolean) {
        profiles.save(profiles.active.value.copy(matchContentFrameRate = enabled))
    }

    private val autoNextFlow = MutableStateFlow(prefs.getBoolean(KEY_AUTO_NEXT, true))
    override val autoNextEpisode: Flow<Boolean> = autoNextFlow

    override suspend fun setAutoNextEpisode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_NEXT, enabled).apply()
        autoNextFlow.value = enabled
    }

    private val videoFitFlow = MutableStateFlow(
        prefs.getString(KEY_VIDEO_FIT, null)?.let { name -> com.shieldstream.tv.model.VideoFit.entries.firstOrNull { it.name == name } }
            ?: com.shieldstream.tv.model.VideoFit.FIT,
    )
    override val videoFit: Flow<com.shieldstream.tv.model.VideoFit> = videoFitFlow

    override suspend fun setVideoFit(fit: com.shieldstream.tv.model.VideoFit) {
        prefs.edit().putString(KEY_VIDEO_FIT, fit.name).apply()
        videoFitFlow.value = fit
    }

    private val switchPickedFlow = MutableStateFlow(prefs.getBoolean(KEY_SWITCH_PICKED_SOURCE, true))
    override val switchFromPickedSource: Flow<Boolean> = switchPickedFlow

    override suspend fun setSwitchFromPickedSource(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SWITCH_PICKED_SOURCE, enabled).apply()
        switchPickedFlow.value = enabled
    }

    private val voiceBoostFlow = MutableStateFlow(prefs.getInt(KEY_VOICE_BOOST, 0))
    override val voiceBoost: Flow<Int> = voiceBoostFlow

    override suspend fun setVoiceBoost(level: Int) {
        val value = level.coerceIn(0, 2)
        prefs.edit().putInt(KEY_VOICE_BOOST, value).apply()
        voiceBoostFlow.value = value
    }

    private val equalizerFlow = MutableStateFlow(
        runCatching { com.shieldstream.tv.model.EqualizerPreset.valueOf(prefs.getString(KEY_EQUALIZER, null) ?: "OFF") }
            .getOrDefault(com.shieldstream.tv.model.EqualizerPreset.OFF),
    )
    override val equalizerPreset: Flow<com.shieldstream.tv.model.EqualizerPreset> = equalizerFlow

    override suspend fun setEqualizerPreset(preset: com.shieldstream.tv.model.EqualizerPreset) {
        prefs.edit().putString(KEY_EQUALIZER, preset.name).apply()
        equalizerFlow.value = preset
    }

    private val externalPlayerFlow = MutableStateFlow(prefs.getBoolean(KEY_EXTERNAL_PLAYER, false))
    override val externalPlayer: Flow<Boolean> = externalPlayerFlow

    override suspend fun setExternalPlayer(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_EXTERNAL_PLAYER, enabled).apply()
        externalPlayerFlow.value = enabled
    }

    private val autoSoftwareAudioFlow = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SOFTWARE_AUDIO, true))
    override val autoSoftwareAudio: Flow<Boolean> = autoSoftwareAudioFlow

    override suspend fun setAutoSoftwareAudio(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SOFTWARE_AUDIO, enabled).apply()
        autoSoftwareAudioFlow.value = enabled
    }

    private val softwareAudioDecodingFlow = MutableStateFlow(prefs.getBoolean(KEY_SOFTWARE_AUDIO_DECODING, false))
    override val softwareAudioDecoding: Flow<Boolean> = softwareAudioDecodingFlow

    override suspend fun setSoftwareAudioDecoding(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SOFTWARE_AUDIO_DECODING, enabled).apply()
        softwareAudioDecodingFlow.value = enabled
    }

    private val autoSkipIntroFlow = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SKIP_INTRO, false))
    override val autoSkipIntro: Flow<Boolean> = autoSkipIntroFlow

    override suspend fun setAutoSkipIntro(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SKIP_INTRO, enabled).apply()
        autoSkipIntroFlow.value = enabled
    }

    private val showCastFlow = MutableStateFlow(prefs.getBoolean(KEY_SHOW_CAST, true))
    override val showCast: Flow<Boolean> = showCastFlow

    override suspend fun setShowCast(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_CAST, enabled).apply()
        showCastFlow.value = enabled
    }

    private val preferredQualityFlow = MutableStateFlow(
        runCatching { com.shieldstream.tv.model.PreferredQuality.valueOf(prefs.getString(KEY_PREFERRED_QUALITY, null) ?: "") }
            .getOrDefault(com.shieldstream.tv.model.PreferredQuality.DV_4K),
    )
    override val preferredQuality: Flow<com.shieldstream.tv.model.PreferredQuality> = preferredQualityFlow

    override suspend fun setPreferredQuality(quality: com.shieldstream.tv.model.PreferredQuality) {
        prefs.edit().putString(KEY_PREFERRED_QUALITY, quality.name).apply()
        preferredQualityFlow.value = quality
    }

    private val tracksPanelCardFlow = MutableStateFlow(prefs.getBoolean(KEY_TRACKS_PANEL_CARD, false))
    override val tracksPanelCard: Flow<Boolean> = tracksPanelCardFlow

    override suspend fun setTracksPanelCard(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TRACKS_PANEL_CARD, enabled).apply()
        tracksPanelCardFlow.value = enabled
    }
    private val searchQwertyFlow = MutableStateFlow(prefs.getBoolean(KEY_SEARCH_QWERTY, false))
    override val searchQwerty: Flow<Boolean> = searchQwertyFlow

    override suspend fun setSearchQwerty(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SEARCH_QWERTY, enabled).apply()
        searchQwertyFlow.value = enabled
    }
    override val hiddenCategories: Flow<Set<String>> = profiles.active
        .map { it.hiddenCategories }.distinctUntilChanged()

    override suspend fun setHiddenCategories(names: Set<String>) {
        profiles.save(profiles.active.value.copy(hiddenCategories = names))
    }

    private val homeRowItemLimitFlow = MutableStateFlow(
        prefs.getInt(KEY_HOME_ROW_ITEM_LIMIT, SettingsRepository.DEFAULT_HOME_ROW_ITEM_LIMIT)
            .coerceIn(SettingsRepository.MIN_HOME_ROW_ITEM_LIMIT, SettingsRepository.MAX_HOME_ROW_ITEM_LIMIT),
    )
    override val homeRowItemLimit: Flow<Int> = homeRowItemLimitFlow

    override suspend fun setHomeRowItemLimit(limit: Int) {
        val normalized = limit.coerceIn(
            SettingsRepository.MIN_HOME_ROW_ITEM_LIMIT,
            SettingsRepository.MAX_HOME_ROW_ITEM_LIMIT,
        )
        prefs.edit().putInt(KEY_HOME_ROW_ITEM_LIMIT, normalized).apply()
        homeRowItemLimitFlow.value = normalized
    }

    private val debridFlow = MutableStateFlow(
        runCatching { DebridService.valueOf(prefs.getString(KEY_DEBRID, null) ?: "") }
            .getOrDefault(DebridService.REAL_DEBRID),
    )
    override val debridService: Flow<DebridService> = debridFlow

    private val providersFlow = MutableStateFlow(
        enabledSourceProviders(
            prefs.getStringSet(KEY_PROVIDERS_OFF, null)
                ?.mapNotNull { n -> SourceProvider.entries.firstOrNull { it.name == n } }?.toSet(),
        ),
    )
    override val sourceProviders: Flow<Set<SourceProvider>> = providersFlow

    override suspend fun setSourceProviders(providers: Set<SourceProvider>) {
        prefs.edit().putStringSet(KEY_PROVIDERS_OFF, (SourceProvider.entries.toSet() - providers).map { it.name }.toSet()).apply()
        providersFlow.value = providers
    }

    private val sourceExclusionsFlow = MutableStateFlow(
        SourceExclusions(
            qualities = prefs.getStringSet(KEY_EXCLUDED_QUALITIES, null).orEmpty().mapNotNull { name ->
                Quality.entries.firstOrNull { it.name == name }
            }.toSet(),
            hdrTypes = prefs.getStringSet(KEY_EXCLUDED_HDR_TYPES, null).orEmpty().mapNotNull { name ->
                HdrType.entries.firstOrNull { it.name == name }
            }.toSet(),
            audioCodecs = prefs.getStringSet(KEY_EXCLUDED_AUDIO_CODECS, null).orEmpty().mapNotNull { name ->
                AudioCodec.entries.firstOrNull { it.name == name }
            }.toSet(),
        ),
    )
    override val sourceExclusions: Flow<SourceExclusions> = sourceExclusionsFlow

    // Se guarda "clave|fecha": un enlace caído puede volver (o el debrid cachearlo), así que la marca caduca.
    // Las entradas antiguas sin fecha cuentan desde ahora.
    private val brokenStamps: MutableMap<String, Long> = loadBrokenStamps()
    private val brokenSourcesFlow = MutableStateFlow(brokenStamps.keys.toSet())
    override val brokenSourceIds: Flow<Set<String>> = brokenSourcesFlow

    private fun loadBrokenStamps(): MutableMap<String, Long> {
        val now = System.currentTimeMillis()
        val stored = prefs.getStringSet(KEY_BROKEN_SOURCES, null).orEmpty()
        val live = stored.associate { entry ->
            val cut = entry.lastIndexOf('|')
            val stamp = if (cut > 0) entry.substring(cut + 1).toLongOrNull() else null
            (if (stamp != null) entry.substring(0, cut) else entry) to (stamp ?: now)
        }.filterValues { now - it < BROKEN_SOURCE_TTL_MS }.toMutableMap()
        val encoded = live.map { (k, t) -> "$k|$t" }.toSet()
        if (encoded != stored) prefs.edit().putStringSet(KEY_BROKEN_SOURCES, encoded).apply()
        return live
    }

    override suspend fun markSourceBroken(id: String) {
        brokenStamps[id] = System.currentTimeMillis()
        prefs.edit().putStringSet(KEY_BROKEN_SOURCES, brokenStamps.map { (k, t) -> "$k|$t" }.toSet()).apply()
        brokenSourcesFlow.value = brokenStamps.keys.toSet()
    }

    override suspend fun clearBrokenSources() {
        brokenStamps.clear()
        prefs.edit().remove(KEY_BROKEN_SOURCES).apply()
        brokenSourcesFlow.value = emptySet()
    }

    override suspend fun setSourceExclusions(exclusions: SourceExclusions) {
        prefs.edit()
            .putStringSet(KEY_EXCLUDED_QUALITIES, exclusions.qualities.map { it.name }.toSet())
            .putStringSet(KEY_EXCLUDED_HDR_TYPES, exclusions.hdrTypes.map { it.name }.toSet())
            .putStringSet(KEY_EXCLUDED_AUDIO_CODECS, exclusions.audioCodecs.map { it.name }.toSet())
            .apply()
        sourceExclusionsFlow.value = exclusions
    }

    override suspend fun setDebridService(service: DebridService) {
        prefs.edit().putString(KEY_DEBRID, service.name).apply()
        debridFlow.value = service
    }

    private val extrasFlow = MutableStateFlow(
        com.shieldstream.tv.model.ExtraPrefs().let { d ->
            com.shieldstream.tv.model.ExtraPrefs(
                resumeRewindSeconds = prefs.getInt(KEY_RESUME_REWIND, d.resumeRewindSeconds),
                screensaverMinutes = prefs.getInt(KEY_SCREENSAVER, d.screensaverMinutes),
                hideSpoilers = prefs.getBoolean(KEY_HIDE_SPOILERS, d.hideSpoilers),
                backupDebrid = prefs.getString(KEY_BACKUP_DEBRID, null),
                audioDelayMs = prefs.getInt(KEY_AUDIO_DELAY, d.audioDelayMs),
                askRating = prefs.getBoolean(KEY_ASK_RATING, d.askRating),
                pauseInfo = prefs.getBoolean(KEY_PAUSE_INFO, d.pauseInfo),
                tvName = devicePrefs.getString(KEY_TV_NAME, null),
            ).normalized()
        },
    )
    override val extras: Flow<com.shieldstream.tv.model.ExtraPrefs> = extrasFlow
    override val currentExtras: com.shieldstream.tv.model.ExtraPrefs get() = extrasFlow.value

    override suspend fun updateExtras(transform: (com.shieldstream.tv.model.ExtraPrefs) -> com.shieldstream.tv.model.ExtraPrefs) {
        val next = transform(extrasFlow.value).normalized()
        prefs.edit()
            .putInt(KEY_RESUME_REWIND, next.resumeRewindSeconds)
            .putInt(KEY_SCREENSAVER, next.screensaverMinutes)
            .putBoolean(KEY_HIDE_SPOILERS, next.hideSpoilers)
            .putString(KEY_BACKUP_DEBRID, next.backupDebrid)
            .putInt(KEY_AUDIO_DELAY, next.audioDelayMs)
            .putBoolean(KEY_ASK_RATING, next.askRating)
            .putBoolean(KEY_PAUSE_INFO, next.pauseInfo)
            .apply()
        if (next.tvName != extrasFlow.value.tvName) devicePrefs.edit().putString(KEY_TV_NAME, next.tvName).apply()
        extrasFlow.value = next
    }

    override val language: AppLanguage get() = Lang.current

    override suspend fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(AppLanguage.PREF_KEY, language.name).commit()
    }

    override val token: Flow<String?> = tokenFlow
    override val catalogProvider: Flow<CatalogProvider> = catalogProviderFlow
    override val deviceOptimization: Flow<DeviceOptimization> = deviceOptimizationFlow
    override val maxBufferSeconds: Flow<Int> = maxBufferFlow
    override val seekThumbnails: Flow<Boolean?> = seekThumbnailsFlow

    override suspend fun setDeviceOptimization(optimization: DeviceOptimization) {
        prefs.edit().putString(KEY_DEVICE_OPTIMIZATION, optimization.name).apply()
        deviceOptimizationFlow.value = optimization
    }

    override suspend fun setSeekThumbnails(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SEEK_THUMBNAILS, enabled).apply()
        seekThumbnailsFlow.value = enabled
    }

    override suspend fun setToken(token: String?) {
        tokenStore.token = token
        tokenFlow.value = token
    }

    override suspend fun setCatalogProvider(provider: CatalogProvider) {
        prefs.edit().putString(KEY_PROVIDER, provider.name).apply()
        catalogProviderFlow.value = provider
    }

    override suspend fun setMaxBufferSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_BUFFER, seconds.coerceIn(MIN_BUFFER, MAX_BUFFER)).apply()
        maxBufferFlow.value = seconds.coerceIn(MIN_BUFFER, MAX_BUFFER)
    }

    private companion object {
        const val KEY_RESUME_REWIND = "resume_rewind_seconds"
        const val KEY_SCREENSAVER = "screensaver_minutes"
        const val KEY_HIDE_SPOILERS = "hide_spoilers"
        const val KEY_BACKUP_DEBRID = "backup_debrid"
        const val KEY_AUDIO_DELAY = "audio_delay_ms"
        const val KEY_ASK_RATING = "ask_rating"
        const val KEY_PAUSE_INFO = "pause_info"
        const val KEY_TV_NAME = "tv_name"
        const val KEY_PROVIDER = "catalog_provider"
        const val KEY_DEVICE_OPTIMIZATION = "device_optimization"
        const val KEY_BUFFER = "max_buffer_seconds"
        const val KEY_SEEK_THUMBNAILS = "seek_thumbnails"
        const val KEY_LIGHTWEIGHT_UI = "lightweight_ui"
        const val KEY_SKIN = "app_skin"
        const val KEY_SOFT_BACKDROPS = "soft_backdrops"
        const val KEY_INTRO_ALWAYS = "intro_always"
        const val KEY_HIGH_RES_BACKDROPS = "high_res_backdrops"
        const val KEY_BILLBOARD_TRAILERS = "billboard_trailers"
        const val KEY_ONLY_RELEASED = "only_released"
        const val KEY_ADDONS_ONLY = "addons_only_sources"
        const val KEY_INFINITE_CATALOG = "infinite_catalog"
        const val KEY_SEARCH_QWERTY = "search_qwerty"
        const val KEY_AUTO_NEXT = "auto_next_episode"
        const val KEY_SWITCH_PICKED_SOURCE = "switch_from_picked_source"
        const val KEY_VIDEO_FIT = "video_fit"
        const val KEY_AUTO_SKIP_INTRO = "auto_skip_intro"
        const val KEY_SOFTWARE_AUDIO_DECODING = "software_audio_decoding"
        const val KEY_AUTO_SOFTWARE_AUDIO = "auto_software_audio"
        const val KEY_EXTERNAL_PLAYER = "external_player"
        const val KEY_VOICE_BOOST = "voice_boost"
        const val KEY_EQUALIZER = "equalizer_preset"
        const val KEY_SHOW_CAST = "show_cast"
        const val KEY_TRACKS_PANEL_CARD = "tracks_panel_card"
        const val KEY_PREFERRED_QUALITY = "preferred_quality"
        const val KEY_HOME_ROW_ITEM_LIMIT = "home_row_item_limit"
        const val KEY_DEBRID = "debrid_service"
        const val KEY_PROVIDERS_OFF = "source_providers_off"
        const val KEY_EXCLUDED_QUALITIES = "source_excluded_qualities"
        const val KEY_EXCLUDED_HDR_TYPES = "source_excluded_hdr_types"
        const val KEY_EXCLUDED_AUDIO_CODECS = "source_excluded_audio_codecs"
        const val KEY_BROKEN_SOURCES = "source_broken_ids"
        const val BROKEN_SOURCE_TTL_MS = 60L * 24 * 60 * 60 * 1000
        const val MIN_BUFFER = 20
        const val MAX_BUFFER = 100
    }
}
