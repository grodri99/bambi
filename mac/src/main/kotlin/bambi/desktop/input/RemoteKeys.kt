package bambi.desktop.input

import android.view.KeyEvent as AndroidKey
import bambi.desktop.player.ActivePlayer
import java.awt.Component
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.awt.event.KeyEvent
import javax.swing.SwingUtilities

/** Teclas que llegan del móvil: flechas, OK y Atrás van a la ventana de Bambi; las de reproducción, al vídeo abierto. */
object RemoteKeys {
    private const val SEEK_MS = 10_000L

    /** Tecla del Mac equivalente, o null si no se manda como tecla. */
    fun awtKey(androidKey: Int): Int? = when (androidKey) {
        AndroidKey.KEYCODE_DPAD_UP -> KeyEvent.VK_UP
        AndroidKey.KEYCODE_DPAD_DOWN -> KeyEvent.VK_DOWN
        AndroidKey.KEYCODE_DPAD_LEFT -> KeyEvent.VK_LEFT
        AndroidKey.KEYCODE_DPAD_RIGHT -> KeyEvent.VK_RIGHT
        AndroidKey.KEYCODE_DPAD_CENTER -> KeyEvent.VK_ENTER
        AndroidKey.KEYCODE_BACK -> KeyEvent.VK_ESCAPE
        else -> null
    }

    fun press(androidKey: Int) = SwingUtilities.invokeLater {
        val key = awtKey(androidKey)
        if (key != null) {
            target()?.let { send(it, key) }
        } else {
            val player = ActivePlayer.session ?: return@invokeLater
            when (androidKey) {
                AndroidKey.KEYCODE_MEDIA_PLAY_PAUSE -> player.togglePause()
                AndroidKey.KEYCODE_MEDIA_REWIND -> player.seekBy(-SEEK_MS)
                AndroidKey.KEYCODE_MEDIA_FAST_FORWARD -> player.seekBy(SEEK_MS)
            }
        }
    }

    /** Lo que tiene el foco en Bambi, o lo último que lo tuvo si hay otra app delante. */
    private fun target(): Component? = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner
        ?: Window.getWindows().firstOrNull { it.isVisible }?.mostRecentFocusOwner

    private fun send(to: Component, key: Int) {
        for (type in listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
            val char = if (key == KeyEvent.VK_ENTER) '\n' else KeyEvent.CHAR_UNDEFINED
            to.dispatchEvent(KeyEvent(to, type, System.currentTimeMillis(), 0, key, char))
        }
    }
}
