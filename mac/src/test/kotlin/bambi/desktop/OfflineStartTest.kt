package bambi.desktop

import android.content.Context
import bambi.desktop.di.DesktopModule
import bambi.desktop.secrets.InMemorySecretStore
import bambi.desktop.testing.DaggerOfflineComponent
import bambi.desktop.testing.TestNetworkModule
import com.shieldstream.tv.home.HomeUiState
import com.shieldstream.tv.home.HomeViewModel
import com.shieldstream.tv.model.HomeFilter
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineStartTest {
    @Test fun home_without_network_shows_error() {
        // El cliente falla en cada petición, como un Mac sin conexión.
        val failing = OkHttpClient.Builder().addInterceptor { throw IOException("sin conexión") }.build()
        val root = Files.createTempDirectory("bambi-off").toFile()
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            val ctx = Context(File(root, "d"), File(root, "c"))
            val secrets = InMemorySecretStore(mapOf("tmdb_key" to "clave-de-prueba"))
            val graph = DaggerOfflineComponent.builder()
                .desktopModule(DesktopModule(ctx, secrets)).testNetworkModule(TestNetworkModule(failing)).build()
            val vm = graph.viewModels().create(SavedStateHandle()).providers()[HomeViewModel::class.java]!!.get() as HomeViewModel
            val states = vm.uiState
            vm.load(HomeFilter.ALL)
            val deadline = System.currentTimeMillis() + 10_000
            while (states.value !is HomeUiState.Error && System.currentTimeMillis() < deadline) Thread.sleep(50)
            assertTrue(states.value is HomeUiState.Error, "estado: ${states.value}")
        } finally {
            Dispatchers.resetMain()
            root.deleteRecursively()
        }
    }
}
