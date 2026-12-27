package com.shieldstream.tv.data.repository.streams

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** Lo que importa del manifiesto de un addon para pedirle fuentes. */
internal data class AddonManifestInfo(
    val name: String? = null,
    /** Tipos para los que da fuentes ("movie", "series"…); null si no lo dice. */
    val streamTypes: Set<String>? = null,
    /** Prefijos de id que acepta para fuentes ("tt", "tmdb:"…); null si no lo dice. */
    val streamPrefixes: List<String>? = null,
)

private val manifestJson = Json { ignoreUnknownKeys = true; isLenient = true }

internal fun parseAddonManifest(raw: String): AddonManifestInfo {
    val root = runCatching { manifestJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return AddonManifestInfo()
    fun JsonObject.strings(key: String): List<String>? =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    val name = (root["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.ifBlank { null }
    val resources = root["resources"] as? JsonArray
    // "resources" puede ser ["stream", …] (tipos y prefijos arriba) o [{"name":"stream","types":[…],"idPrefixes":[…]}].
    val stream = resources?.firstNotNullOfOrNull { r ->
        (r as? JsonObject)?.takeIf { (it["name"] as? JsonPrimitive)?.contentOrNull == "stream" }
    }
    val declaresStream = stream != null || resources?.any { (it as? JsonPrimitive)?.contentOrNull == "stream" } == true
    if (resources != null && !declaresStream) return AddonManifestInfo(name, streamTypes = emptySet(), streamPrefixes = null)
    val types = (stream?.strings("types") ?: root.strings("types"))?.toSet()
    val prefixes = stream?.strings("idPrefixes") ?: root.strings("idPrefixes")
    return AddonManifestInfo(name, types, prefixes)
}

/**
 * Id con el que pedir fuentes a un addon: IMDb (`tt…:T:E`) salvo que el addon solo acepte TMDB (`tmdb:…:T:E`).
 * Null si el addon no da fuentes de ese tipo.
 */
internal fun addonStreamId(info: AddonManifestInfo?, type: String, imdbStreamId: String, tmdbId: String?): String? {
    if (info == null) return imdbStreamId
    val types = info.streamTypes
    if (types != null && type !in types) return null
    val prefixes = info.streamPrefixes.orEmpty()
    if (prefixes.isEmpty() || prefixes.any { imdbStreamId.startsWith(it) }) return imdbStreamId
    if (tmdbId != null && prefixes.any { it.startsWith("tmdb") }) {
        val episode = imdbStreamId.split(':').drop(1).takeIf { it.size == 2 }
        return (listOf("tmdb:$tmdbId") + episode.orEmpty()).joinToString(":")
    }
    return imdbStreamId
}
