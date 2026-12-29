package com.shieldstream.tv.domain

import java.net.URI
import java.security.MessageDigest

data class StremioAddonMetadata(
    val name: String? = null,
    val logoUrl: String? = null,
)

data class StremioAddon(
    val id: String,
    val manifestUrl: String,
    val baseUrl: String?,
    val host: String,
) {
    val isValid: Boolean get() = baseUrl != null
}

object StremioAddons {
    // Espacios o saltos de línea; comas y punto y coma solo justo después de "manifest.json". Dentro de la URL son
    // parte de la configuración del addon ("providers=mejortorrent,wolfmax4k|language=spanish"): cortar ahí la rompía.
    private val separator = Regex("\\s+|(?<=manifest\\.json)[,;]+\\s*")

    fun parse(raw: String): List<StremioAddon> = raw.trim()
        .takeIf { it.isNotEmpty() }
        ?.split(separator)
        .orEmpty()
        .filter { it.isNotBlank() }
        .map { token ->
            val manifestUrl = token.trim()
            val base = baseUrl(manifestUrl)
            val idSource = base ?: manifestUrl
            StremioAddon(
                id = stableId(idSource),
                manifestUrl = manifestUrl,
                baseUrl = base,
                host = hostOf(manifestUrl),
            )
        }
        .distinctBy { it.id }

    fun serialize(addons: List<StremioAddon>): String = addons.joinToString(" ") { it.manifestUrl }

    fun baseUrl(manifestUrl: String): String? {
        val trimmed = manifestUrl.trim()
        // stremio:// no dice el protocolo: https salvo en la red de casa, donde los addons autoalojados van por http (#3).
        val normalized = if (trimmed.startsWith("stremio://")) {
            val rest = trimmed.removePrefix("stremio://")
            (if (isLocalHost(rest.substringBefore('/').substringBeforeLast(':'))) "http://" else "https://") + rest
        } else {
            trimmed
        }
        if (!normalized.startsWith("http") || !normalized.endsWith("/manifest.json")) return null
        return normalized.removeSuffix("/manifest.json")
    }

    /** IP privada (10.x, 172.16-31.x, 192.168.x), localhost o un nombre .local/.lan de la red de casa. */
    fun isLocalHost(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home")) return true
        val parts = h.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4) return false
        return parts[0] == 10 || parts[0] == 127 || (parts[0] == 192 && parts[1] == 168) ||
            (parts[0] == 172 && parts[1] in 16..31)
    }

    private fun hostOf(manifestUrl: String): String = runCatching {
        URI(manifestUrl).host?.removePrefix("www.") ?: "Invalid addon"
    }.getOrDefault("Invalid addon")

    private fun stableId(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .take(12)
        .joinToString("") { "%02x".format(it) }
}
