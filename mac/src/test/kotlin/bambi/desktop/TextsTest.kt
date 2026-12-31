package bambi.desktop

import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.strings.AndroidText
import com.shieldstream.tv.strings.DesktopTexts
import com.shieldstream.tv.strings.R
import com.shieldstream.tv.strings.TextResources
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Test

class TextsTest {
    private val texts = DesktopTexts()

    @After fun reset() { Lang.current = AppLanguage.ES }

    private fun ids(kind: Class<*>) = kind.declaredFields.filter { it.type == Int::class.javaPrimitiveType && !it.name.startsWith("$") }

    @Test fun every_id_has_both_languages() {
        val en = TextResources.tables.getValue("en")
        val es = TextResources.tables.getValue("es")
        assertEquals(en.strings.keys, es.strings.keys)
        assertEquals(en.plurals.keys, es.plurals.keys)
        // Cada constante de R apunta a una cadena existente en los dos idiomas.
        ids(R.string::class.java).forEach { f ->
            val name = TextResources.stringName(f.getInt(null))
            assertEquals(f.name, name)
            assertTrue(name in es.strings && name in en.strings, name)
        }
        assertEquals(ids(R.string::class.java).size, en.strings.size)
        assertEquals(ids(R.plurals::class.java).size, en.plurals.size)
        assertTrue(en.strings.size > 900)
    }

    @Test fun format_arguments() {
        Lang.current = AppLanguage.ES
        assertEquals("1 episodios nuevos · Último: X", texts.get(R.string.app_new_episodes_notification, 1, "X"))
    }

    @Test fun plural_one_and_other() {
        Lang.current = AppLanguage.EN
        assertEquals("New episode", texts.quantity(R.plurals.poster_new_episodes, 1))
        assertEquals("3 new episodes", texts.quantity(R.plurals.poster_new_episodes, 3, 3))
    }

    @Test fun android_escapes() {
        assertEquals("it's", AndroidText.decode("it\\'s"))
        assertEquals("a\nb", AndroidText.decode("a\\nb"))
        assertEquals("100%%", AndroidText.decode("100%%"))
        assertEquals("a <b> & c", AndroidText.decode("a <![CDATA[<b>]]> &amp; c"))
        assertEquals("a b", AndroidText.decode("  a\n     b  "))
        assertEquals("  a  b ", AndroidText.decode("\"  a  b \""))
        // "%%" pasa por String.format: sale un solo "%".
        Lang.current = AppLanguage.EN
        assertEquals("50%", texts.get(R.string.subtitle_size_value, 50))
    }

    @Test fun language_change_applies() {
        Lang.current = AppLanguage.EN
        val en = texts.get(R.string.app_new_episodes)
        Lang.current = AppLanguage.ES
        assertEquals("Nuevos episodios", texts.get(R.string.app_new_episodes))
        assertTrue(en != "Nuevos episodios")
    }
}
