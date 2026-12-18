package com.shieldstream.tv.strings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.shieldstream.tv.model.Lang
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

interface Texts {
    fun get(id: Int, vararg formatArgs: Any): String
    fun quantity(id: Int, count: Int, vararg formatArgs: Any): String
}

/** Textos de un idioma, ya leídos de los JSON que genera `generateResources`. */
internal class TextTable(
    val strings: Map<String, String>,
    val plurals: Map<String, Map<String, String>>,
)

internal object TextResources {
    private fun load(code: String): TextTable {
        val raw = TextResources::class.java.getResourceAsStream("/strings/$code.json")
            ?.use { it.readBytes().decodeToString() } ?: error("Faltan los textos '$code'")
        val root = Json.parseToJsonElement(raw).jsonObject
        return TextTable(
            root.getValue("strings").jsonObject.mapValues { it.value.jsonPrimitive.content },
            root.getValue("plurals").jsonObject.mapValues { (_, v) -> v.jsonObject.mapValues { it.value.jsonPrimitive.content } },
        )
    }

    val tables: Map<String, TextTable> by lazy { mapOf("en" to load("en"), "es" to load("es")) }

    /** Mismo reparto de ids que la generación de R: cadenas ordenadas y luego plurales. */
    val stringNames: List<String> by lazy { tables.getValue("en").strings.keys.sorted() }
    val pluralNames: List<String> by lazy { tables.getValue("en").plurals.keys.sorted() }

    fun stringName(id: Int): String = stringNames.getOrNull(id - 1) ?: throw NoSuchElementException("Texto $id")
    fun pluralName(id: Int): String = pluralNames.getOrNull(id - 1 - stringNames.size) ?: throw NoSuchElementException("Plural $id")
}

/** Interpreta el texto de un XML de Android: comillas, espacios, escapes, entidades y CDATA. */
internal object AndroidText {
    fun decode(raw: String): String {
        val out = StringBuilder()
        var quoted = false
        var space = false
        fun put(c: Char) {
            if (space) { out.append(' '); space = false }
            out.append(c)
        }
        var pos = 0
        while (pos < raw.length) {
            val cdata = raw.indexOf("<![CDATA[", pos)
            val end = if (cdata < 0) raw.length else cdata
            val text = entities(raw.substring(pos, end))
            var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    c == '\\' && i + 1 < text.length -> {
                        i++
                        when (val n = text[i]) {
                            'n' -> put('\n')
                            't' -> put('\t')
                            'u' -> {
                                val hex = text.substring(i + 1, minOf(i + 5, text.length))
                                put(hex.toInt(16).toChar()); i += hex.length
                            }
                            else -> put(n)
                        }
                    }
                    c == '"' -> quoted = !quoted
                    c.isWhitespace() && !quoted -> if (out.isNotEmpty()) space = true
                    else -> put(c)
                }
                i++
            }
            if (cdata < 0) break
            val close = raw.indexOf("]]>", cdata).let { if (it < 0) raw.length else it }
            if (space) { out.append(' '); space = false }
            raw.substring(cdata + 9, close).forEach { out.append(it) }
            pos = minOf(close + 3, raw.length)
        }
        return out.toString()
    }

    private fun entities(s: String): String = Regex("&(#x?[0-9a-fA-F]+|amp|lt|gt|quot|apos);").replace(s) {
        when (val e = it.groupValues[1]) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
            else -> (if (e[1] == 'x') e.drop(2).toInt(16) else e.drop(1).toInt()).toChar().toString()
        }
    }
}

@Singleton
class DesktopTexts @Inject constructor() : Texts {
    private fun table(): TextTable = TextResources.tables.getValue(Lang.current.code)
    private fun fallback(): TextTable = TextResources.tables.getValue("en")

    private fun format(text: String, args: Array<out Any>): String =
        runCatching { String.format(Lang.current.locale, text, *args) }.getOrDefault(text)

    override fun get(id: Int, vararg formatArgs: Any): String {
        val name = TextResources.stringName(id)
        val raw = table().strings[name] ?: fallback().strings.getValue(name)
        return format(AndroidText.decode(raw), formatArgs)
    }

    override fun quantity(id: Int, count: Int, vararg formatArgs: Any): String {
        val name = TextResources.pluralName(id)
        val items = table().plurals[name] ?: fallback().plurals.getValue(name)
        val key = if (count == 1 && "one" in items) "one" else "other"
        return format(AndroidText.decode(items[key] ?: items.values.first()), formatArgs)
    }
}

@Composable
fun rememberTexts(): Texts = remember { DesktopTexts() }

@Composable
fun localizedStringResource(id: Int, vararg formatArgs: Any): String {
    val language = Lang.current
    return remember(language, id, formatArgs.toList()) { DesktopTexts().get(id, *formatArgs) }
}

@Composable
fun localizedPluralResource(id: Int, count: Int, vararg formatArgs: Any): String {
    val language = Lang.current
    return remember(language, id, count, formatArgs.toList()) { DesktopTexts().quantity(id, count, *formatArgs) }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class StringsModule {
    @Binds
    abstract fun bindTexts(implementation: DesktopTexts): Texts
}
