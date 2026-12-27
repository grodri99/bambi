package android.app

/** En Android pulsa teclas en las ventanas de la propia app; aquí las manda a la ventana de Bambi (el móvil como mando). */
class Instrumentation {
    fun sendKeyDownUpSync(keyCode: Int) = bambi.desktop.input.RemoteKeys.press(keyCode)
}
