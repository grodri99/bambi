package com.shieldstream.tv.data.repository

import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import android.content.Context
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.model.Profile
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.SubtitleAppearance
import com.shieldstream.tv.model.SubtitleColor
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.ProfileAvatars
import com.shieldstream.tv.model.ProfileTheme
import com.shieldstream.tv.model.SubtitlePreference
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cleanup: ProfileDataCleaner,
    private val texts: Texts,
) : ProfileRepository {

    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        // Un tema o color que esta versión no conoce no puede tirar la lista de perfiles entera.
        coerceInputValues = true
    }

    private val _profiles = MutableStateFlow(load())
    override val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _active = MutableStateFlow(
        _profiles.value.firstOrNull { it.id == prefs.getString(KEY_ACTIVE, null) } ?: _profiles.value.first(),
    )
    override val active: StateFlow<Profile> = _active.asStateFlow()

    override fun select(id: String) {
        val profile = _profiles.value.firstOrNull { it.id == id } ?: return
        prefs.edit().putString(KEY_ACTIVE, id).apply()
        _active.value = profile
    }

    override fun save(profile: Profile): Profile {
        val clean = profile.copy(
            name = profile.name.trim().take(MAX_NAME).ifEmpty { texts.get(StringsR.string.data_profile) },
            avatar = ProfileAvatars.safe(profile.avatar),
        )
        val list = _profiles.value
        val updated = if (list.any { it.id == clean.id }) {
            list.map { if (it.id == clean.id) clean else it }
        } else {
            if (list.size >= Profile.MAX) return clean
            list + clean
        }
        store(updated)
        if (_active.value.id == clean.id) _active.value = clean
        return clean
    }

    override fun draft(): Profile {
        val used = _profiles.value.map { it.avatar }.toSet()
        val avatar = ProfileAvatars.colors.indices.firstOrNull { it !in used } ?: 0
        return Profile(id = UUID.randomUUID().toString().take(8), name = "", avatar = avatar)
    }

    override fun delete(id: String) {
        val list = _profiles.value
        if (list.size <= 1 || list.none { it.id == id }) return
        val updated = list.filterNot { it.id == id }
        store(updated)
        cleanup.delete(id)
        if (_active.value.id == id) select(updated.first().id)
    }

    private fun store(list: List<Profile>) {
        prefs.edit().putString(KEY_LIST, json.encodeToString(list.map { StoredProfile.from(it) })).apply()
        _profiles.value = list
    }

    private fun load(): List<Profile> {
        val legacy = context.getSharedPreferences(AppLanguage.PREFS, Context.MODE_PRIVATE)
        val spanishFirst = legacy.getBoolean("spanish_first", !Lang.isEnglish)
        val spanishOnly = legacy.getBoolean("spanish_only_sources", false)
        val hiddenCategories = legacy.getStringSet("hidden_categories", emptySet()).orEmpty().toSet()
            .ifEmpty { Category.DEFAULT_HIDDEN }
        val stored = prefs.getString(KEY_LIST, null)?.let { raw ->
            runCatching { json.decodeFromString<List<StoredProfile>>(raw) }.getOrNull()
        }?.map { it.toProfile(spanishFirst, spanishOnly, hiddenCategories) }.orEmpty()
        if (stored.isNotEmpty()) {
            prefs.edit().putString(KEY_LIST, json.encodeToString(stored.map { StoredProfile.from(it) })).apply()
            return stored
        }
        val first = listOf(Profile(
            Profile.DEFAULT_ID, texts.get(StringsR.string.data_main), avatar = 0,
            spanishFirst = spanishFirst, spanishOnlySources = spanishOnly,
            hiddenCategories = hiddenCategories,
        ))
        prefs.edit().putString(KEY_LIST, json.encodeToString(first.map { StoredProfile.from(it) })).apply()
        return first
    }

    @Serializable
    private data class StoredProfile(
        val id: String,
        val name: String,
        val avatar: Int,
        val traktUser: String? = null,
        val pinHash: String? = null,
        val kids: Boolean = false,
        val spanishFirst: Boolean? = null,
        val spanishOnlySources: Boolean? = null,
        val hiddenCategories: Set<String>? = null,
        val subtitlePreference: SubtitlePreference? = null,
        val subtitleSizePercent: Int? = null,
        val subtitleVerticalPositionPercent: Int? = null,
        val subtitleTextColor: SubtitleColor? = null,
        val subtitleBackgroundColor: SubtitleColor? = null,
        val subtitleOutlineColor: SubtitleColor? = null,
        val subtitleApplyEmbeddedStyles: Boolean? = null,
        val subtitleFont: com.shieldstream.tv.model.SubtitleFont? = null,
        val subtitleEdge: com.shieldstream.tv.model.SubtitleEdge? = null,
        val subtitleScreenEdge: Boolean? = null,
        val subtitleHdrBrightness: Int? = null,
        val experimentalSubtitleSync: Boolean? = null,
        val matchContentFrameRate: Boolean? = null,
        val theme: ProfileTheme? = null,
        val avatarImage: String? = null,
        val homeRowOrder: List<String>? = null,
        val hiddenHomeRows: Set<String>? = null,
        val kidsMaxAge: Int? = null,
    ) {
        fun toProfile(legacyFirst: Boolean, legacyOnly: Boolean, legacyHidden: Set<String>) = Profile(
            id, name, avatar, traktUser, pinHash, kids,
            spanishFirst = spanishFirst ?: (kids || legacyFirst),
            spanishOnlySources = spanishOnlySources ?: (kids || legacyOnly),
            hiddenCategories = hiddenCategories ?: legacyHidden,
            subtitlePreference = subtitlePreference ?: SubtitlePreference.OFF,
            subtitleAppearance = SubtitleAppearance(
                sizePercent = subtitleSizePercent ?: 100,
                verticalPositionPercent = subtitleVerticalPositionPercent ?: 5,
                textColor = subtitleTextColor ?: SubtitleColor.WHITE,
                backgroundColor = subtitleBackgroundColor ?: SubtitleColor.TRANSPARENT,
                outlineColor = subtitleOutlineColor ?: SubtitleColor.BLACK,
                applyEmbeddedStyles = subtitleApplyEmbeddedStyles ?: true,
                font = subtitleFont ?: com.shieldstream.tv.model.SubtitleFont.DEFAULT,
                edge = subtitleEdge ?: com.shieldstream.tv.model.SubtitleEdge.OUTLINE,
                screenEdge = subtitleScreenEdge ?: false,
                hdrBrightnessPercent = subtitleHdrBrightness ?: 100,
            ).normalized(),
            experimentalSubtitleSync = experimentalSubtitleSync ?: true,
            matchContentFrameRate = matchContentFrameRate ?: true,
            theme = theme ?: ProfileTheme.BAMBI,
            avatarImage = avatarImage,
            homeRowOrder = homeRowOrder.orEmpty(),
            hiddenHomeRows = hiddenHomeRows.orEmpty(),
            kidsMaxAge = kidsMaxAge ?: com.shieldstream.tv.model.KidsAge.DEFAULT,
        )

        companion object {
            fun from(p: Profile) = StoredProfile(
                id = p.id,
                name = p.name,
                avatar = p.avatar,
                traktUser = p.traktUser,
                pinHash = p.pinHash,
                kids = p.kids,
                spanishFirst = p.spanishFirst,
                spanishOnlySources = p.spanishOnlySources,
                hiddenCategories = p.hiddenCategories,
                subtitlePreference = p.subtitlePreference,
                subtitleSizePercent = p.subtitleAppearance.sizePercent,
                subtitleVerticalPositionPercent = p.subtitleAppearance.verticalPositionPercent,
                subtitleTextColor = p.subtitleAppearance.textColor,
                subtitleBackgroundColor = p.subtitleAppearance.backgroundColor,
                subtitleOutlineColor = p.subtitleAppearance.outlineColor,
                subtitleApplyEmbeddedStyles = p.subtitleAppearance.applyEmbeddedStyles,
                subtitleFont = p.subtitleAppearance.font,
                subtitleEdge = p.subtitleAppearance.edge,
                subtitleScreenEdge = p.subtitleAppearance.screenEdge,
                subtitleHdrBrightness = p.subtitleAppearance.hdrBrightnessPercent,
                experimentalSubtitleSync = p.experimentalSubtitleSync,
                matchContentFrameRate = p.matchContentFrameRate,
                theme = p.theme,
                avatarImage = p.avatarImage,
                homeRowOrder = p.homeRowOrder,
                hiddenHomeRows = p.hiddenHomeRows,
                kidsMaxAge = p.kidsMaxAge,
            )
        }
    }

    private companion object {
        const val KEY_LIST = "list"
        const val KEY_ACTIVE = "active"
        const val MAX_NAME = 20
    }
}
