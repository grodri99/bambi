package android.content.res

import java.io.FileNotFoundException
import java.io.InputStream

/**
 * Lee `assets/` del classpath. Dentro de un jar no se puede listar una carpeta,
 * así que la compilación genera `assets/.index` con una ruta por línea.
 */
class AssetManager(private val loader: ClassLoader = AssetManager::class.java.classLoader) {
    private val index: List<String> by lazy {
        loader.getResourceAsStream("assets/.index")?.bufferedReader()?.use { r ->
            r.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        }.orEmpty()
    }

    fun open(path: String): InputStream =
        loader.getResourceAsStream("assets/" + path.trim('/')) ?: throw FileNotFoundException(path)

    fun list(path: String): Array<String>? {
        val prefix = path.trim('/').let { if (it.isEmpty()) "" else "$it/" }
        val children = index.filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix).substringBefore('/') }
            .distinct()
        return children.toTypedArray()
    }
}

/** Las imágenes de la app se leen por su id (ver `ResIndex`); el objeto solo hace falta para la firma de Android. */
class Resources
