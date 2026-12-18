package android.content

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * SharedPreferences sobre un JSON con tipos explícitos ({"t":"i","v":3}).
 * Escritura atómica: temporal, copia del anterior a `.bak` y ATOMIC_MOVE.
 */
class JsonPreferences(private val file: File) : SharedPreferences {
    private val lock = Any()
    private val data = LinkedHashMap<String, Any>()
    private val bak = File(file.path + ".bak")
    /** Un principal ilegible no se copia encima de la copia buena. */
    private var mainIsGood = false

    init {
        file.parentFile?.mkdirs()
        val main = readFile(file)
        mainIsGood = main != null
        data.putAll(main ?: readFile(bak) ?: emptyMap())
    }

    override val all: Map<String, *> get() = synchronized(lock) { LinkedHashMap(data) }
    override fun getString(key: String, defValue: String?) = synchronized(lock) { data[key] as? String ?: defValue }

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?) =
        synchronized(lock) { (data[key] as? Set<String>)?.toSet() ?: defValues }

    override fun getInt(key: String, defValue: Int) = synchronized(lock) { data[key] as? Int ?: defValue }
    override fun getLong(key: String, defValue: Long) = synchronized(lock) { data[key] as? Long ?: defValue }
    override fun getFloat(key: String, defValue: Float) = synchronized(lock) { data[key] as? Float ?: defValue }
    override fun getBoolean(key: String, defValue: Boolean) = synchronized(lock) { data[key] as? Boolean ?: defValue }
    override fun contains(key: String) = synchronized(lock) { key in data }
    override fun edit(): SharedPreferences.Editor = EditorImpl()

    /** Espera a que termine el guardado en segundo plano. */
    fun flush() { saver.submit {}.get() }

    private val saver = Executors.newSingleThreadExecutor { r -> Thread(r, "prefs-" + file.name).apply { isDaemon = true } }

    private fun save() {
        val json = synchronized(lock) { encode(data) }
        synchronized(fileLock) { writeAtomic(json) }
    }

    private fun writeAtomic(json: String) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json)
        if (mainIsGood && file.exists()) Files.copy(file.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        mainIsGood = true
    }

    private val fileLock = Any()

    private inner class EditorImpl : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private var cleared = false

        private fun put(k: String, v: Any?) = apply { changes[k] = v }
        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, values: Set<String>?) = put(key, values?.toSet())
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = put(key, null)
        override fun clear() = apply { cleared = true; changes.clear() }

        private fun merge() = synchronized(lock) {
            if (cleared) data.clear()
            changes.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
        }

        override fun apply() {
            merge()
            saver.submit { runCatching { save() } }
        }

        override fun commit(): Boolean {
            merge()
            return runCatching { saver.submit { save() }.get() }.isSuccess
        }
    }

    private companion object {
        fun encode(map: Map<String, Any>): String = buildJsonObject {
            map.forEach { (k, v) ->
                put(k, buildJsonObject {
                    when (v) {
                        is String -> { put("t", "s"); put("v", v) }
                        is Set<*> -> { put("t", "ss"); putJsonArray("v") { v.forEach { add(JsonPrimitive(it as String)) } } }
                        is Int -> { put("t", "i"); put("v", v) }
                        is Long -> { put("t", "l"); put("v", v) }
                        is Float -> { put("t", "f"); put("v", v.toDouble()) }
                        is Boolean -> { put("t", "b"); put("v", v) }
                    }
                })
            }
        }.toString()

        fun readFile(f: File): Map<String, Any>? = runCatching {
            if (!f.exists()) return null
            val out = LinkedHashMap<String, Any>()
            Json.parseToJsonElement(f.readText()).jsonObject.forEach { (k, e) ->
                val o = e.jsonObject
                val v = o.getValue("v")
                out[k] = when (o.getValue("t").jsonPrimitive.content) {
                    "s" -> v.jsonPrimitive.content
                    "ss" -> v.jsonArray.map { it.jsonPrimitive.content }.toSet()
                    "i" -> v.jsonPrimitive.content.toInt()
                    "l" -> v.jsonPrimitive.content.toLong()
                    "f" -> v.jsonPrimitive.content.toDouble().toFloat()
                    "b" -> v.jsonPrimitive.content.toBooleanStrict()
                    else -> error("tipo desconocido")
                }
            }
            out
        }.getOrNull()
    }
}
