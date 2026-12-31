package bambi.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.hilt.navigation.compose.hiltViewModel
import com.shieldstream.tv.home.AmbientScreen
import com.shieldstream.tv.home.AmbientViewModel
import kotlinx.coroutines.delay

/** Último uso del teclado o el ratón y, con el salvapantallas a la vista, quién lo quita (el AmbientGate de la tele). */
object AmbientGate {
    @Volatile private var lastInput = System.nanoTime()
    @Volatile var dismiss: (() -> Unit)? = null

    fun touched() { lastInput = System.nanoTime() }
    fun idleMs(): Long = (System.nanoTime() - lastInput) / 1_000_000

    /** Ratón: devuelve true si solo ha servido para quitar el salvapantallas. */
    fun onPointer(): Boolean {
        touched()
        val hide = dismiss ?: return false
        hide()
        return true
    }

    /** Teclas: con el salvapantallas a la vista la primera solo lo quita, y al soltarla (si no, Esc volvería atrás). */
    fun onKey(released: Boolean): Boolean {
        touched()
        val hide = dismiss ?: return false
        if (released) hide()
        return true
    }
}

/** Salvapantallas de Bambi tras [idleLimitMs] sin tocar nada (0 = nunca), solo donde [allowed] y con la ventana delante. */
@Composable
fun AmbientOverlay(
    idleLimitMs: Long,
    allowed: Boolean,
    checkEveryMs: Long = 5_000,
    content: @Composable () -> Unit = { AmbientScreen(hiltViewModel<AmbientViewModel>().slides) },
) {
    var visible by remember { mutableStateOf(false) }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(idleLimitMs, allowed, focused) {
        visible = false
        if (idleLimitMs <= 0 || !allowed || !focused) return@LaunchedEffect
        AmbientGate.touched()
        while (true) {
            delay(checkEveryMs)
            if (AmbientGate.idleMs() >= idleLimitMs) visible = true
        }
    }
    if (!visible) return
    DisposableEffect(Unit) {
        AmbientGate.dismiss = { visible = false }
        onDispose { AmbientGate.dismiss = null }
    }
    content()
}

/** Donde no sale: vídeos y pantallas con un QR o una clave que hay que tener a la vista. */
internal val NO_SCREENSAVER_ROUTES = setOf(
    "player", "setup", "setup_again", "phone_setup", "phone_setup_again", "phone_config", "phone_remote", "trakt_connect/{id}",
    "year",
)
