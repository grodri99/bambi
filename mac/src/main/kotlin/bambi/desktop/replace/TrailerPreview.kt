package com.shieldstream.tv.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Sin WebView en el Mac: la portada se queda con el arte estático (el tráiler se abre en el navegador). */
internal fun isWebViewAvailable(): Boolean = false

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun TrailerPreview(videoKey: String, modifier: Modifier = Modifier) = Unit
