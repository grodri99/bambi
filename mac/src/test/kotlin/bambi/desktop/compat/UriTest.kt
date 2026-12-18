package bambi.desktop.compat

import android.net.Uri
import java.io.File
import kotlin.test.assertEquals

class UriTest {
    @org.junit.Test fun encode_matches_android() {
        assertEquals("a%20b%2F%C3%B1%26%2B", Uri.encode("a b/ñ&+"))
    }

    @org.junit.Test fun parse_with_spaces_does_not_throw() {
        val u = Uri.parse("https://torrentio.strem.fun/resolve/a b/ñ.mkv")
        assertEquals("torrentio.strem.fun", u.host)
        assertEquals(listOf("resolve", "a b", "ñ.mkv"), u.pathSegments)
    }

    @org.junit.Test fun from_file_roundtrip() {
        assertEquals("file:///tmp/a%20b.png", Uri.fromFile(File("/tmp/a b.png")).toString())
    }
}
