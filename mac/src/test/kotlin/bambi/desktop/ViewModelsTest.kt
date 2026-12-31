package bambi.desktop

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import bambi.desktop.di.DaggerDesktopComponent
import bambi.desktop.di.DesktopModule
import bambi.desktop.secrets.InMemorySecretStore
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ViewModelsTest {
    @Test fun every_hilt_view_model_is_registered() {
        val dirs = listOf("../core/ui", "../feature/home", "../feature/details", "../feature/settings")
        val re = Regex("@HiltViewModel\\s+class\\s+(\\w+)")
        val declared = dirs.flatMap { File(it, "src/main/kotlin").walkTopDown().filter { f -> f.extension == "kt" }.toList() }
            .flatMap { re.findAll(it.readText()).map { m -> m.groupValues[1] }.toList() }.toSet()
            // De la app y del reproductor de la tele solo los que se copian (ver `stageCore`).
            .plus(listOf("NearbyArrivalViewModel", "PauseInfoViewModel", "HandoffViewModel"))
        assertTrue(declared.size >= 20, "no se encontraron los ViewModel: $declared")

        val root = Files.createTempDirectory("bambi-vm").toFile()
        try {
            val graph = DaggerDesktopComponent.builder()
                .desktopModule(DesktopModule(Context(File(root, "d"), File(root, "c")), InMemorySecretStore())).build()
            val registered = graph.viewModels().create(SavedStateHandle()).providers().keys.map { it.simpleName }.toSet()
            // PlayerSession es propio del Mac (el PlayerViewModel original no se compila).
            assertEquals(declared + "PlayerSession", registered)
        } finally {
            root.deleteRecursively()
        }
    }
}
