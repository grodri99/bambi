package android.net

import java.io.File
import java.net.URI
import java.net.URLDecoder

/** Subconjunto de android.net.Uri que usan las fuentes originales. */
class Uri private constructor(private val text: String, private val uri: URI?) {
    val host: String?
        get() = uri?.host ?: Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://(?:[^/@?#]*@)?([^/:?#]+)").find(text)?.groupValues?.get(1)
    val pathSegments: List<String>
        get() = (uri?.rawPath ?: "").split('/').filter { it.isNotEmpty() }.map { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }

    override fun toString() = text
    override fun equals(other: Any?) = other is Uri && other.text == text
    override fun hashCode() = text.hashCode()

    companion object {
        private const val UNRESERVED = "_-!.~'()*"

        fun encode(s: String): String = buildString {
            for (b in s.toByteArray(Charsets.UTF_8)) {
                val c = (b.toInt() and 0xFF).toChar()
                if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in UNRESERVED) append(c)
                else append('%').append("%02X".format(b.toInt() and 0xFF))
            }
        }

        /** Tolerante: los caracteres no válidos (espacios, acentos) se codifican en vez de lanzar. */
        fun parse(s: String): Uri {
            val fixed = buildString {
                for (b in s.toByteArray(Charsets.UTF_8)) {
                    val c = (b.toInt() and 0xFF).toChar()
                    if (b >= 0 && c > ' ' && c !in "\"<>\\^`{|}") append(c)
                    else append('%').append("%02X".format(b.toInt() and 0xFF))
                }
            }
            return Uri(s, runCatching { URI(fixed) }.getOrNull())
        }

        fun fromFile(file: File): Uri {
            val path = file.absoluteFile.path.split('/').joinToString("/") { encode(it) }
            return parse("file://$path")
        }
    }
}
