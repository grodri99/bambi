package com.shieldstream.tv.settings.nearby

import com.shieldstream.tv.domain.Handoff
import com.shieldstream.tv.domain.NextEpisode
import com.shieldstream.tv.model.AudioCodec
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.PlaybackMedia
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.model.VideoCodec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom

/** Lo que se dicen dos teles, siempre cifrado: dentro van las fuentes, y algunas llevan la clave del debrid en la dirección. */
@Serializable
internal data class HelloDto(
    /** Lo que mandó quien pregunta: así se sabe que la respuesta es a esta pregunta. */
    val nonce: String,
    /** Cambia cada vez que la otra abre Bambi: lo grabado en otra ocasión no vale. */
    val session: String,
    val name: String,
    val state: String,
    val waiting: Boolean = false,
)

@Serializable
internal data class AskDto(val nonce: String, val session: String = "")

@Serializable
internal data class SendDto(val session: String, val handoff: HandoffDto)

@Serializable
internal data class ItemDto(
    val id: String,
    val imdbId: String? = null,
    val type: String,
    val title: String,
    val overview: String = "",
    val poster: String? = null,
    val backdrop: String? = null,
    val year: Int? = null,
    val rating: Float? = null,
    val genres: List<String> = emptyList(),
)

@Serializable
internal data class SourceDto(
    val id: String,
    val title: String,
    val infoHash: String,
    val fileIdx: Int? = null,
    val magnet: String = "",
    val quality: String,
    val hdr: String,
    val size: Long = 0,
    val seeders: Int? = null,
    val cached: Boolean = false,
    val directUrl: String? = null,
    val fileName: String? = null,
    val languages: List<String> = emptyList(),
    val video: String? = null,
    val audio: List<String> = emptyList(),
    val software: Boolean = false,
    val resolveUrl: String? = null,
    val debrid: String? = null,
    val provider: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val pack: Boolean = false,
)

@Serializable
internal data class NextDto(val showId: String, val season: Int, val episode: Int, val label: String)

@Serializable
internal data class HandoffDto(
    val item: ItemDto,
    val progressKey: String,
    val label: String,
    val originalTitle: String? = null,
    val hasMedia: Boolean = false,
    val season: Int? = null,
    val episode: Int? = null,
    val sources: List<SourceDto> = emptyList(),
    val next: NextDto? = null,
    val position: Long,
    val duration: Long,
    val trackKey: String? = null,
    val audio: String? = null,
    val subtitle: String? = null,
    val from: String = "",
)

internal fun Handoff.toDto() = HandoffDto(
    item = with(item) { ItemDto(id, imdbId, type.name, title, overview, posterUrl, backdropUrl, year, rating, genres) },
    progressKey = progressKey,
    label = label,
    originalTitle = media?.originalTitle,
    hasMedia = media != null,
    season = media?.season,
    episode = media?.episode,
    sources = sources.map {
        SourceDto(
            it.id, it.title, it.infoHash, it.fileIdx, it.magnet, it.quality.name, it.hdrType.name, it.sizeBytes, it.seeders, it.isCached,
            it.directUrl, it.fileName, it.languages, it.videoCodec?.name, it.audioCodecs.map { codec -> codec.name }, it.softwareDecode,
            it.resolveUrl, it.debrid, it.provider, it.season, it.episode, it.seasonPack,
        )
    },
    next = next?.let { NextDto(it.showId, it.season, it.episode, it.label) },
    position = positionMs,
    duration = durationMs,
    trackKey = trackKey,
    audio = audio,
    subtitle = subtitle,
    from = from,
)

internal fun HandoffDto.toHandoff(): Handoff {
    val catalogItem = with(item) {
        CatalogItem(id, imdbId, MediaType.valueOf(type), title, overview, poster, backdrop, year, rating, genres)
    }
    return Handoff(
        item = catalogItem,
        progressKey = progressKey,
        label = label,
        media = if (!hasMedia) null else PlaybackMedia(catalogItem.type, item.imdbId, item.title, originalTitle, item.year, season, episode),
        sources = sources.map {
            StreamSource(
                id = it.id,
                title = it.title,
                infoHash = it.infoHash,
                fileIdx = it.fileIdx,
                magnet = it.magnet,
                // Con versiones distintas puede haber valores que esta no conozca.
                quality = named(it.quality, Quality.entries) ?: Quality.UNKNOWN,
                hdrType = named(it.hdr, HdrType.entries) ?: HdrType.SDR,
                sizeBytes = it.size,
                seeders = it.seeders,
                isCached = it.cached,
                directUrl = it.directUrl,
                fileName = it.fileName,
                languages = it.languages,
                videoCodec = named(it.video, VideoCodec.entries),
                audioCodecs = it.audio.mapNotNullTo(HashSet()) { name -> named(name, AudioCodec.entries) },
                softwareDecode = it.software,
                resolveUrl = it.resolveUrl,
                debrid = it.debrid,
                provider = it.provider,
                season = it.season,
                episode = it.episode,
                seasonPack = it.pack,
            )
        },
        next = next?.let { NextEpisode(it.showId, it.season, it.episode, it.label) },
        positionMs = position,
        durationMs = duration,
        trackKey = trackKey,
        audio = audio,
        subtitle = subtitle,
        from = from,
    )
}

private fun <T : Enum<T>> named(name: String?, values: List<T>): T? = values.firstOrNull { it.name == name }

/**
 * Las teles de la misma casa se reconocen porque usan las mismas claves de debrid: de cada una sale, sin enseñarla, la
 * clave con la que hablan. Quien no la tenga ni entiende lo que se dicen ni puede mandar nada.
 */
internal class HomeKeys(secrets: Collection<String>) {
    val keys: List<ByteArray> = secrets.filter { it.length >= MIN_SECRET }.distinct().map { secret ->
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
            doFinal(LABEL)
        }
    }

    /** El texto y la clave con la que venía; null si es de otra casa. */
    fun open(message: ByteArray): Pair<String, ByteArray>? = keys.firstNotNullOfOrNull { key -> decrypt(message, key)?.let { it to key } }

    companion object {
        private const val MIN_SECRET = 16
        private val LABEL = "bambi nearby tvs v1".toByteArray()
        private const val IV_SIZE = 12

        fun encrypt(text: String, key: ByteArray): ByteArray {
            val iv = ByteArray(IV_SIZE).also(SecureRandom()::nextBytes)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            return iv + cipher.doFinal(text.toByteArray())
        }

        fun decrypt(message: ByteArray, key: ByteArray): String? {
            if (message.size <= IV_SIZE) return null
            return runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, message, 0, IV_SIZE))
                String(cipher.doFinal(message, IV_SIZE, message.size - IV_SIZE))
            }.getOrNull()
        }
    }
}

internal val NearbyJson = Json { ignoreUnknownKeys = true }
