package androidx.compose.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf

/** El contexto de escritorio lo pone Main (con las carpetas de datos). */
val LocalContext = staticCompositionLocalOf<android.content.Context> { error("Falta el contexto de la aplicación") }
