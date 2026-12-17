package com.shieldstream.tv.ui.component

import android.content.Context
import bambi.desktop.AppLifecycle

/** Reiniciar en el Mac lo decide Main: relanza el .app o recrea componente y navegación. */
@Suppress("UNUSED_PARAMETER")
fun restartApp(context: Context) = AppLifecycle.restart()
