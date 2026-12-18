package bambi.desktop.update

import bambi.desktop.di.DesktopModule
import com.shieldstream.tv.data.update.UpdateRepositoryImpl
import com.shieldstream.tv.domain.AppVersion
import com.shieldstream.tv.domain.UpdateState
import com.shieldstream.tv.strings.DesktopTexts
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Properties

class MacUpdatesTest {
    private fun rel(tag: String, asset: String?, draft: Boolean = false) =
        """{"tag_name":"$tag","draft":$draft,"html_url":"https://github.com/o/r/releases/tag/$tag","body":"notas $tag",
           "assets":[${asset?.let { """{"name":"$it","size":5,"browser_download_url":"https://x/$it"}""" } ?: ""}]}"""

    private val list = "[" + listOf(
        rel("v1.0.9", "Bambi-1.0.9.apk"),
        rel("windows-1.0.9-beta", "Bambi-Windows-Setup-1.0.9.exe"),
        rel("mac-1.0.3", null),
        rel("mac-1.0.2", "Bambi-Mac-1.0.2.zip", draft = true),
        rel("mac-1.0.1", "Bambi-Mac-1.0.1.zip"),
        rel("mac-1.0.0", "Bambi-Mac-1.0.0.zip"),
    ).joinToString(",") + "]"

    @Test fun picks_the_newest_published_mac_release() {
        val u = UpdateRepositoryImpl.newestMac(list)!!
        assertEquals("1.0.1", u.version)
        assertEquals("https://github.com/o/r/releases/tag/mac-1.0.1", u.apkUrl)
        assertEquals("notas mac-1.0.1", u.notes)
        assertNull(UpdateRepositoryImpl.newestMac("[" + rel("v2.0.0", "Bambi.apk") + "]"))
    }

    private class Rig(scope: TestScope, version: String, var body: () -> String = { "[]" }) {
        val opened = mutableListOf<String>()
        val repo = UpdateRepositoryImpl(
            AppVersion(version, false, "o/r"), DesktopTexts(), File.createTempFile("upd", ".json").apply { delete() },
            fetch = { body() }, open = { opened += it }, scope = scope.backgroundScope,
        )
    }

    @Test fun newer_mac_release_is_offered_and_opens_its_page() = runTest {
        val r = Rig(this, "1.0.0") { list }
        r.repo.check(manual = false); runCurrent()
        val s = r.repo.state.value as UpdateState.Available
        assertEquals("1.0.1", s.update.version)
        r.repo.downloadAndInstall()
        assertEquals(listOf("https://github.com/o/r/releases/tag/mac-1.0.1"), r.opened)
        assertTrue(r.repo.promptDismissed.value)
    }

    @Test fun same_version_is_up_to_date_and_auto_check_waits() = runTest {
        var calls = 0
        val r = Rig(this, "1.0.1") { calls++; list }
        r.repo.check(manual = false); runCurrent()
        assertEquals(UpdateState.UpToDate("1.0.1"), r.repo.state.value)
        r.repo.check(manual = false); runCurrent()
        assertEquals(1, calls)
        r.repo.check(manual = true); runCurrent()
        assertEquals(2, calls)
    }

    @Test fun network_failure_is_silent_unless_manual() = runTest {
        val r = Rig(this, "1.0.0") { error("sin red") }
        r.repo.check(manual = false); runCurrent()
        assertEquals(UpdateState.Idle, r.repo.state.value)
        r.repo.check(manual = true); runCurrent()
        assertTrue(r.repo.state.value is UpdateState.Failed)
    }

    @Test fun dev_builds_do_not_check() = runTest {
        var calls = 0
        val r = Rig(this, "dev") { calls++; list }
        r.repo.check(manual = true); runCurrent()
        assertEquals(UpdateState.Unsupported, r.repo.state.value)
        assertEquals(0, calls)
    }

    @Test fun trakt_own_app_wins_over_the_built_in_one() {
        val built = Properties().apply { setProperty("traktClientId", "del-autor"); setProperty("traktRedirectUri", "https://autor") }
        val none = File("/no/existe")
        assertEquals("del-autor", DesktopModule.traktCredentials(none, built).clientId)
        assertEquals("https://autor", DesktopModule.traktCredentials(none, built).redirectUri)
        val own = File.createTempFile("local", ".properties").apply { writeText("traktClientId= mio  \ntraktRedirectUri=https://mia\n") }
        val c = DesktopModule.traktCredentials(own, built)
        assertEquals("mio", c.clientId)
        assertEquals("https://mia", c.redirectUri)
        val blank = File.createTempFile("local", ".properties").apply { writeText("traktClientId=\n") }
        assertEquals("del-autor", DesktopModule.traktCredentials(blank, built).clientId)
        assertTrue(!DesktopModule.traktCredentials(none, Properties()).isConfigured)
    }
}
