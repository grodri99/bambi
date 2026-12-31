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

/** Abre una dirección web en el navegador del sistema; los fallos se ignoran. */
fun openInBrowser(url: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
        .onFailure { runCatching { ProcessBuilder("open", url).start() } }
}

/** Contexto de escritorio: las carpetas se inyectan para que las pruebas no toquen las reales. */
open class Context(val dataDir: File, val cacheRoot: File) {
    val filesDir: File = File(dataDir, "files").also { it.mkdirs() }
    val cacheDir: File = cacheRoot.also { it.mkdirs() }
    val applicationContext: Context get() = this
    val applicationInfo = ApplicationInfo()
    val packageName: String = "com.shieldstream.tv"
    val assets: AssetManager = AssetManager()
    val resources: android.content.res.Resources = android.content.res.Resources()
    val contentResolver: ContentResolver = ContentResolver()
    val packageManager: android.content.pm.PackageManager = android.content.pm.PackageManager(this)
    @Volatile var versionName: String = "dev"

    /** Solo las acciones de ver una dirección tienen efecto: se abren en el navegador. */
    fun startActivity(intent: Intent) {
        val uri = intent.data?.toString() ?: return
        if (intent.action == Intent.ACTION_VIEW && (uri.startsWith("http://") || uri.startsWith("https://"))) openInBrowser(uri)
    }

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

    /** Nombres de las preferencias guardadas (la copia de seguridad las lista así en vez de leer shared_prefs/). */
    fun sharedPreferencesNames(): List<String> = prefsDir.listFiles().orEmpty()
        .map { it.name }.filter { it.endsWith(".json") }
        .map { java.net.URLDecoder.decode(it.removeSuffix(".json").replace("%%", "%"), "UTF-8") }

    private val nsd by lazy { android.net.nsd.NsdManager() }

    open fun getSystemService(name: String): Any? = if (name == NSD_SERVICE) nsd else null

    /** Espera a que terminen todos los guardados pendientes (cierre de la app, pruebas). */
    fun flush() = open.values.forEach { it.flush() }

    private fun fileNameFor(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]")) { "%%%02X".format(it.value[0].code) } + ".json"

    companion object {
        const val MODE_PRIVATE = 0
        const val NSD_SERVICE = "servicediscovery"
    }
}

class Intent(val action: String? = null, val data: android.net.Uri? = null) {
    var flags: Int = 0
    fun addFlags(f: Int): Intent { flags = flags or f; return this }

    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_ACTIVITY_CLEAR_TASK = 0x00008000
    }
}

/** Solo para `Settings.Global.getString`. */
class ContentResolver

class ActivityNotFoundException(message: String? = null) : RuntimeException(message)
