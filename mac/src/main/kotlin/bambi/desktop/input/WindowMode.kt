package bambi.desktop.input

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Estado de pantalla completa de la ventana: lo escribe Main y lo lee el reproductor. */
object WindowMode {
    var fullscreen by mutableStateOf(false)
}
