package android.content

import android.content.pm.ApplicationInfo
import android.content.res.AssetManager
import java.io.File
import java.util.concurrent.ConcurrentHashMap

interface SharedPreferences {
    val all: Map<String, *>
    fun getString(key: String, defValue: String?): String?
    fun getStringSet(key: String, defValues: Set<String>?): Set<String>?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getFloat(key: String, defValue: Float): Float
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun contains(key: String): Boolean
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, values: Set<String>?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putFloat(key: String, value: Float): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun apply()
        fun commit(): Boolean
    }
}

/** Contexto de escritorio: las carpetas se inyectan para que las pruebas no toquen las reales. */
open class Context(val dataDir: File, val cacheRoot: File) {
    val filesDir: File = File(dataDir, "files").also { it.mkdirs() }
    val cacheDir: File = cacheRoot.also { it.mkdirs() }
    val applicationContext: Context get() = this
    val applicationInfo = ApplicationInfo()
    val packageName: String = "com.shieldstream.tv"
    val assets: AssetManager = AssetManager()

    private val prefsDir = File(dataDir, "prefs")
    private val open = ConcurrentHashMap<String, JsonPreferences>()

    fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        open.computeIfAbsent(name) { JsonPreferences(File(prefsDir, fileNameFor(name))) }

    fun deleteSharedPreferences(name: String): Boolean {
        val prefs = open.remove(name)
        prefs?.flush()
        val file = File(prefsDir, fileNameFor(name))
        val bak = File(prefsDir, fileNameFor(name) + ".bak")
        return (!file.exists() || file.delete()).also { bak.delete() }
    }

    /** Espera a que terminen todos los guardados pendientes (cierre de la app, pruebas). */
    fun flush() = open.values.forEach { it.flush() }

    private fun fileNameFor(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]")) { "%%%02X".format(it.value[0].code) } + ".json"

    companion object {
        const val MODE_PRIVATE = 0
    }
}
