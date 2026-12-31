package androidx.compose.ui.platform

/**
 * La vista de Android que hay detrás de un diálogo. En el Mac no hay: `SidePanel` la usa para quitar el oscurecido del
 * sistema, y aquí se quita en las propiedades del diálogo (ver `stageCore` en build.gradle.kts).
 */
class View {
    val parent: Any? get() = null
}

object LocalView {
    val current: View = View()
}
