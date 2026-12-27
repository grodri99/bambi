package bambi.desktop

import android.content.Context
import bambi.desktop.di.DaggerDesktopComponent
import bambi.desktop.di.DesktopComponent
import bambi.desktop.di.DesktopModule
import bambi.desktop.secrets.InMemorySecretStore
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import org.junit.Test

class DesktopComponentTest {
    @Test fun component_builds_every_repository() {
        val root = Files.createTempDirectory("bambi-di").toFile()
        try {
            val ctx = Context(File(root, "data"), File(root, "cache"))
            val c = DaggerDesktopComponent.builder()
                .desktopModule(DesktopModule(ctx, InMemorySecretStore())).build()
            val getters = DesktopComponent::class.java.methods.filter { it.parameterCount == 0 }
            assertEquals(31, getters.size)
            getters.forEach { assertNotNull(it.invoke(c), it.name) }
            assertSame(c.tokenStore(), c.tokenStore())
        } finally {
            root.deleteRecursively()
        }
    }
}
