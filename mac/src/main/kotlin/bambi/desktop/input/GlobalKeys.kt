package bambi.desktop.input

import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.flow.MutableSharedFlow
import com.shieldstream.tv.ui.component.TopTab

/** Cambios de pestaña pedidos desde fuera de MainScreen (⌘F abre Buscar). */
object TabRequests {
    val flow = MutableSharedFlow<TopTab>(extraBufferCapacity = 1)
    fun request(tab: TopTab) { flow.tryEmit(tab) }
}

/** Mientras Buscar está en pantalla, teclear escribe en la consulta aunque el foco esté en otra parte (p. ej. la barra superior). */
object SearchTyping {
    class Target(val type: (Char) -> Unit, val backspace: () -> Unit)

    @Volatile var target: Target? = null
}

/**
 * Atajos de la ventana: Esc o ⌘[ vuelven, ⌘F busca, ⌘, abre Ajustes, ⌃⌘F pantalla completa.
 * Se prueban en la fase de «burbuja»: lo que una pantalla ya atendió (su propio Esc, un diálogo) no llega aquí.
 */
object GlobalKeys {
    class Actions(
        val back: () -> Boolean,
        val search: () -> Unit,
        val settings: () -> Unit,
        val clearFocus: () -> Unit,
        val moveFocus: (FocusDirection) -> Boolean = { false },
    )

    @Volatile var actions: Actions? = null
    @Volatile var toggleFullscreen: () -> Unit = {}

    fun handle(e: KeyEvent): Boolean {
        val a = actions ?: return false
        val up = e.type == KeyEventType.KeyUp
        if (e.type != KeyEventType.KeyDown && !up) return false
        val typing = SearchTyping.target
        if (typing != null && !up && !InputMode.textFieldFocused && !e.isMetaPressed && !e.isCtrlPressed) {
            val cp = e.utf16CodePoint
            if (e.key == Key.Backspace) { typing.backspace(); return true }
            if (cp >= 32 && cp != 127 && Character.isBmpCodePoint(cp) && !Character.isISOControl(cp)) { typing.type(cp.toChar()); return true }
        }
        return when {
            e.isCtrlPressed && e.isMetaPressed && e.key == Key.F -> { if (up) toggleFullscreen(); true }
            e.isMetaPressed && e.key == Key.F -> { if (up) a.search(); true }
            e.isMetaPressed && e.key == Key.Comma -> { if (up) a.settings(); true }
            e.isMetaPressed && e.key == Key.LeftBracket -> { if (up) a.back(); true }
            e.key == Key.Escape && !e.isMetaPressed -> {
                if (up) {
                    // Dentro de un campo de texto Esc solo lo suelta; no cambia de pantalla.
                    if (InputMode.textFieldFocused) a.clearFocus() else a.back()
                }
                true
            }
            // Flechas: Compose de escritorio no mueve el foco solo, como hace Android con el mando.
            !up && !e.isMetaPressed && !e.isCtrlPressed && !e.isAltPressed -> when (e.key) {
                Key.DirectionUp -> a.moveFocus(FocusDirection.Up)
                Key.DirectionDown -> a.moveFocus(FocusDirection.Down)
                Key.DirectionLeft -> a.moveFocus(FocusDirection.Left)
                Key.DirectionRight -> a.moveFocus(FocusDirection.Right)
                else -> false
            }
            else -> false
        }
    }
}
