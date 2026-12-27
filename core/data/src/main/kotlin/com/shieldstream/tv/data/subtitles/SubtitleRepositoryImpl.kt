package com.shieldstream.tv.data.subtitles

import com.shieldstream.tv.strings.R as StringsR
import android.content.Context
import android.os.Build
import android.util.Log
import com.shieldstream.tv.domain.SubtitleRepository
import com.shieldstream.tv.model.EpisodeNames
import com.shieldstream.tv.model.ExternalSubtitle
import com.shieldstream.tv.model.SubtitleFile
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.strings.subtitleLanguage
import com.shieldstream.tv.model.SubtitleQuery
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

internal fun hasConflictingLanguageName(language: String, release: String): Boolean =
    language == "es" && release.contains("portugu", ignoreCase = true)

internal fun mediaPart(name: String?): Int? = name?.let {
    Regex("(?:cd|disc|disk|part)\\s*0*(\\d+)", RegexOption.IGNORE_CASE)
        .find(it)?.groupValues?.get(1)?.toIntOrNull()
}

internal fun hasPartMismatch(release: String, playingFileName: String?): Boolean =
    mediaPart(release)?.let { it != mediaPart(playingFileName) } == true

internal fun movieArchiveCandidate(names: List<String>, playingFileName: String?): Int? {
    if (names.size <= 1) return 0
    val parts = names.map(::mediaPart)
    if (parts.all { it == null }) return 0
    val wanted = mediaPart(playingFileName) ?: return null
    return parts.indices.filter { parts[it] == wanted }.singleOrNull()
}

@Singleton
class SubtitleRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val http: SubtitleHttp,
    openSubtitles: OpenSubtitlesProvider,
    subDl: SubDlProvider,
    openSubtitlesCom: OpenSubtitlesComProvider,
    private val texts: Texts,
) : SubtitleRepository {

    // Podnapisi ya no responde (su dominio no existe): se deja fuera hasta que vuelva.
    private val providers: List<SubtitleProvider> = listOf(openSubtitlesCom, openSubtitles, subDl)

    override suspend fun search(query: SubtitleQuery): List<ExternalSubtitle> = coroutineScope {
        val answers = providers
            .filter { it.enabled }
            .map { provider ->
                async {
                    val found = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                        try {
                            provider.search(query)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "${provider.name}: ${e.message}")
                            null
                        }
                    }
                    provider.name to found
                }
            }
            .awaitAll()
        // «No hay subtítulos» solo si de verdad han contestado que no.
        if (answers.all { it.second.isNullOrEmpty() }) {
            answers.firstOrNull { it.second == null }?.let { (name, _) ->
                throw IOException("$name: ${texts.get(StringsR.string.data_not_responding_right_now)}")
            }
        }
        answers
            .flatMap { it.second.orEmpty() }
            .filterNot { sub -> hasConflictingLanguageName(sub.language, sub.release) }
            .map { sub ->
                val score = if (sub.release.isNotBlank() && query.fileName != null) {
                    similarity(sub.release, query.fileName!!)
                } else {
                    sub.matchScore
                }
                sub.copy(matchScore = score)
            }
            .distinctBy { it.provider to it.id }
            // El mismo subtítulo en el addon de Stremio y en OpenSubtitles.com: mejor el del addon (no gasta cupo).
            .let { all ->
                val viaAddon = all.filter { it.provider == "OpenSubtitles" }.mapTo(HashSet()) { it.release.lowercase() }
                all.filterNot { it.provider == "OpenSubtitles.com" && !it.hashMatch && it.release.lowercase() in viaAddon }
            }
            .sortedWith(
                compareByDescending<ExternalSubtitle> { it.hashMatch }
                    .thenBy { hasPartMismatch(it.release, query.fileName) }
                    .thenByDescending { it.matchScore }
                    .thenBy { it.hearingImpaired },
            )
    }

    override suspend fun download(subtitle: ExternalSubtitle, query: SubtitleQuery): SubtitleFile =
        withContext(Dispatchers.IO) {
            val url = providers.firstOrNull { it.name == subtitle.provider }?.downloadUrl(subtitle) ?: subtitle.downloadUrl
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            val raw = http.client.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "Descarga fallida (HTTP ${response.code})" }
                val body = response.body ?: error(texts.get(StringsR.string.data_empty_response))
                check(body.contentLength() <= SubtitleLimits.DOWNLOAD_BYTES) {
                    texts.get(StringsR.string.data_the_subtitle_download_is_too_large)
                }
                body.byteStream().use { it.readBounded(SubtitleLimits.DOWNLOAD_BYTES) }
            }

            val (bytes, ext) = unpack(raw, query)
            val text = decode(bytes, subtitle.language)
            val dir = File(context.cacheDir, "subs").apply { mkdirs() }
            val file = File(dir, "${subtitle.provider}_${subtitle.id.hashCode().toUInt()}.$ext")
            file.writeText(text, Charsets.UTF_8)

            SubtitleFile(
                path = file.absolutePath,
                mimeType = mimeFor(ext),
                language = subtitle.language,
                label = "${texts.subtitleLanguage(subtitle.language)} · ${subtitle.provider}" +
                    if (subtitle.hearingImpaired) " (SDH)" else "",
            )
        }

    /**
     * Muchos ZIP de webs españolas llevan los nombres en Latin-1 («Señor…»): leídos como UTF-8 fallaba el ZIP entero.
     * Los que sí son UTF-8 lo indican y se leen igual.
     */
    private fun zipStream(raw: ByteArray): ZipInputStream =
        if (Build.VERSION.SDK_INT >= 24) ZipInputStream(ByteArrayInputStream(raw), Charsets.ISO_8859_1)
        else ZipInputStream(ByteArrayInputStream(raw))

    private fun unpack(raw: ByteArray, query: SubtitleQuery): Pair<ByteArray, String> {
        if (raw.size > 4 && raw[0] == 'P'.code.toByte() && raw[1] == 'K'.code.toByte()) {
            val candidates = mutableListOf<Pair<String, ByteArray>>()
            var entries = 0
            var totalBytes = 0
            zipStream(raw).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    entries++
                    check(entries <= SubtitleLimits.ARCHIVE_ENTRIES) {
                        texts.get(StringsR.string.data_the_zip_contains_too_many_files)
                    }
                    val ext = entry.name.substringAfterLast('.', "").lowercase()
                    if (!entry.isDirectory && ext in SUPPORTED_EXTENSIONS) {
                        val bytes = zip.readBounded(SubtitleLimits.SUBTITLE_BYTES)
                        totalBytes += bytes.size
                        check(totalBytes <= SubtitleLimits.ARCHIVE_BYTES) {
                            texts.get(StringsR.string.data_the_decompressed_subtitles_are_too_large)
                        }
                        candidates += entry.name to bytes
                    }
                }
            }
            check(candidates.isNotEmpty()) { texts.get(StringsR.string.data_the_zip_has_no_compatible_subtitles_srt) }
            val episode = episodeMatch(candidates, query)
            check(query.media.season == null || candidates.size == 1 || episode != null) {
                texts.get(StringsR.string.data_zip_episode_mismatch, query.media.season.toString(), query.media.episode.toString())
            }
            val chosen = episode ?: if (query.media.season == null) {
                val index = movieArchiveCandidate(candidates.map { it.first }, query.fileName)
                check(index != null) { texts.get(StringsR.string.data_the_zip_has_ambiguous_movie_subtitles) }
                candidates[index]
            } else {
                candidates.first()
            }
            return chosen.second to chosen.first.substringAfterLast('.').lowercase()
        }
        if (raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()) {
            val bytes = GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBounded(SubtitleLimits.SUBTITLE_BYTES) }
            return bytes to guessExtension(bytes)
        }
        check(raw.size <= SubtitleLimits.SUBTITLE_BYTES) {
            texts.get(StringsR.string.data_the_subtitle_is_too_large)
        }
        return raw to guessExtension(raw)
    }

    private fun episodeMatch(candidates: List<Pair<String, ByteArray>>, query: SubtitleQuery): Pair<String, ByteArray>? {
        val s = query.media.season ?: return null
        val e = query.media.episode ?: return null
        return EpisodeNames.pick(candidates.map { it.first }, s, e)?.let(candidates::get)
    }

    private fun guessExtension(bytes: ByteArray): String {
        val head = String(bytes, 0, minOf(bytes.size, 400), Charsets.ISO_8859_1)
        return when {
            head.contains("[Script Info]") -> "ass"
            head.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("WEBVTT") -> "vtt"
            else -> "srt"
        }
    }

    private fun decode(bytes: ByteArray, language: String): String {
        val utf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = try {
            utf8.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName(LEGACY_CHARSETS[language] ?: "windows-1252"))
        }
        return text.removePrefix("\uFEFF")
    }

    private fun mimeFor(ext: String) = when (ext) {
        "ass", "ssa" -> "text/x-ssa"
        "vtt" -> "text/vtt"
        else -> "application/x-subrip"
    }

    private companion object {
        const val TAG = "Subtitles"
        const val PROVIDER_TIMEOUT_MS = 10_000L
        val SUPPORTED_EXTENSIONS = setOf("srt", "ass", "ssa", "vtt")
        val LEGACY_CHARSETS = mapOf(
            "ru" to "windows-1251", "uk" to "windows-1251", "bg" to "windows-1251",
            "pl" to "windows-1250", "cs" to "windows-1250", "hu" to "windows-1250", "ro" to "windows-1250",
            "el" to "windows-1253", "tr" to "windows-1254", "he" to "windows-1255", "ar" to "windows-1256",
        )
    }
}
