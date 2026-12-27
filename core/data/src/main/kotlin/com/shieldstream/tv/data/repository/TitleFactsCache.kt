package com.shieldstream.tv.data.repository

import android.content.Context
import android.util.Log
import com.shieldstream.tv.model.TitleFacts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Logo, edad, duración y géneros de los títulos que han salido en las filas. Se guardan en disco para que al abrir la
 * app las carátulas salgan ya con su logo, sin volver a pedirlos. Un archivo que no se lee es como no tener nada.
 */
internal class TitleFactsCache(
    context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val savedAt: Long, val facts: TitleFacts)

    private val file = File(context.filesDir, "home_cache/title_facts.json")
    private val entries = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > MAX_ENTRIES
    }
    private var loaded = false
    private var pendingSave: Job? = null

    /** Con [expired] también lo caducado: sin red, un logo de hace un mes es mejor que ninguno. */
    suspend fun get(key: String, expired: Boolean = false): TitleFacts? {
        load()
        return synchronized(entries) { entries[key] }?.takeIf { expired || now() - it.savedAt < MAX_AGE_MS }?.facts
    }

    fun put(key: String, facts: TitleFacts) {
        synchronized(entries) {
            entries[key] = Entry(now(), facts)
            // Llegan de golpe al bajar por las filas: se escribe una vez, cuando paran.
            pendingSave?.cancel()
            pendingSave = scope.launch {
                delay(SAVE_DELAY_MS)
                save()
            }
        }
    }

    private suspend fun load() {
        if (synchronized(entries) { loaded }) return
        withContext(Dispatchers.IO) {
            synchronized(entries) {
                if (loaded) return@synchronized
                loaded = true
                runCatching {
                    if (!file.isFile) return@runCatching
                    val json = JSONObject(file.readText())
                    val items = json.getJSONObject("items")
                    items.keys().forEach { key ->
                        val o = items.getJSONObject(key)
                        if (key !in entries) {
                            entries[key] = Entry(
                                savedAt = o.getLong("at"),
                                facts = TitleFacts(
                                    ageRating = o.text("age"),
                                    duration = o.text("duration"),
                                    genres = o.optJSONArray("genres")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                                    logoUrl = o.text("logo"),
                                    overview = o.text("overview"),
                                ),
                            )
                        }
                    }
                }.onFailure { Log.w(TAG, "No se pudieron leer los datos de las carátulas: ${it.message}") }
            }
        }
    }

    private fun save() {
        val text = synchronized(entries) {
            val items = JSONObject()
            entries.forEach { (key, entry) ->
                items.put(
                    key,
                    JSONObject().apply {
                        put("at", entry.savedAt)
                        putOpt("age", entry.facts.ageRating)
                        putOpt("duration", entry.facts.duration)
                        putOpt("logo", entry.facts.logoUrl)
                        putOpt("overview", entry.facts.overview)
                        put("genres", JSONArray(entry.facts.genres))
                    },
                )
            }
            JSONObject().put("items", items).toString()
        }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }.onFailure { Log.w(TAG, "No se pudieron guardar los datos de las carátulas: ${it.message}") }
    }

    private fun JSONObject.text(name: String): String? = if (has(name) && !isNull(name)) getString(name) else null

    private companion object {
        const val TAG = "TitleFactsCache"
        const val MAX_ENTRIES = 1_000
        const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
        const val SAVE_DELAY_MS = 4_000L
    }
}
