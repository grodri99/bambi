package bambi.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Settings : Screen
    data class Detail(val poster: Poster) : Screen
}

private val Red = Color(0xFFE50914)

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Bambi",
        state = rememberWindowState(width = 1280.dp, height = 820.dp),
    ) {
        BambiApp()
    }
}

@Composable
fun BambiApp() {
    var config by remember { mutableStateOf(ConfigStore.load()) }
    val stack = remember {
        mutableStateListOf<Screen>(if (config.tmdbKey.isBlank()) Screen.Settings else Screen.Home)
    }
    val homeCache = remember { HomeCache() }
    val searchCache = remember { SearchCache() }

    fun go(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Red,
            onPrimary = Color.White,
            background = Color(0xFF0E0E12),
            surface = Color(0xFF16161C),
            onBackground = Color.White,
            onSurface = Color.White,
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF14141A)).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (stack.size > 1) {
                        TextButton(onClick = { stack.removeAt(stack.lastIndex) }) { Text("‹ Atrás") }
                    }
                    Text(
                        "BAMBI",
                        color = Red,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { go(Screen.Home) }) { Text("Inicio") }
                    TextButton(onClick = { go(Screen.Search) }) { Text("Buscar") }
                    TextButton(onClick = { go(Screen.Settings) }) { Text("Ajustes") }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (val screen = stack.last()) {
                        Screen.Home -> HomeScreen(config, homeCache) { stack.add(Screen.Detail(it)) }
                        Screen.Search -> SearchScreen(config, searchCache) { stack.add(Screen.Detail(it)) }
                        Screen.Settings -> SettingsScreen(config) { saved ->
                            config = saved
                            ConfigStore.save(saved)
                            go(Screen.Home)
                        }
                        is Screen.Detail -> DetailScreen(screen.poster, config)
                    }
                }
            }
        }
    }
}
