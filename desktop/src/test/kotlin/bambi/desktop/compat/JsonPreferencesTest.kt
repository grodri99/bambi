package bambi.desktop.compat

import android.content.Context
import java.io.File
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

class JsonPreferencesTest {
    private lateinit var root: File
    private fun ctx() = Context(File(root, "data"), File(root, "cache"))

    @Before fun setUp() { root = Files.createTempDirectory("bambi-prefs").toFile() }
    @After fun tearDown() { root.deleteRecursively() }

    @Test fun all_types_survive_reopen() {
        val c = ctx()
        c.getSharedPreferences("p", 0).edit().putString("s", "hola ñ").putStringSet("ss", setOf("a", "b"))
            .putInt("i", 7).putLong("l", 1L shl 40).putFloat("f", 1.5f).putBoolean("b", true).commit()
        val p = ctx().getSharedPreferences("p", 0)
        assertEquals("hola ñ", p.getString("s", null))
        assertEquals(setOf("a", "b"), p.getStringSet("ss", null))
        assertEquals(7, p.getInt("i", 0))
        assertEquals(1L shl 40, p.getLong("l", 0))
        assertEquals(1.5f, p.getFloat("f", 0f))
        assertTrue(p.getBoolean("b", false))
    }

    @Test fun same_name_returns_same_instance() {
        val c = ctx()
        assertSame(c.getSharedPreferences("x", 0), c.getSharedPreferences("x", 0))
    }

    @Test fun clear_then_put_keeps_only_new() {
        val c = ctx()
        val p = c.getSharedPreferences("p", 0)
        p.edit().putString("old", "1").commit()
        p.edit().clear().putString("new", "2").apply()
        c.flush()
        val q = ctx().getSharedPreferences("p", 0)
        assertEquals(setOf("new"), q.all.keys)
    }

    @Test fun corrupt_file_recovers_previous_copy() {
        val c = ctx()
        val p = c.getSharedPreferences("profiles", 0)
        p.edit().putString("a", "1").commit()
        p.edit().putString("b", "2").commit()
        val f = File(root, "data/prefs/profiles.json")
        f.writeText(f.readText().take(5))
        val q = ctx().getSharedPreferences("profiles", 0)
        assertEquals("1", q.getString("a", null))
    }

    @Test fun saving_after_recovery_keeps_the_good_copy() {
        val p = ctx().getSharedPreferences("profiles", 0)
        p.edit().putString("a", "1").commit()
        p.edit().putString("b", "2").commit()
        val f = File(root, "data/prefs/profiles.json")
        f.writeText("{\"a")
        ctx().getSharedPreferences("profiles", 0).edit().putString("c", "3").commit()
        assertTrue(File(f.path + ".bak").readText().contains("\"a\""))
        assertTrue(!File(f.path + ".bak").readText().endsWith("{\"a"))
    }

    @Test fun concurrent_edits_are_not_lost() {
        val c = ctx()
        val p = c.getSharedPreferences("p", 0)
        (0 until 8).map { t -> thread { repeat(100) { i -> p.edit().putInt("k${t}_$i", i).apply() } } }.forEach { it.join() }
        c.flush()
        assertEquals(800, ctx().getSharedPreferences("p", 0).all.size)
    }
}
