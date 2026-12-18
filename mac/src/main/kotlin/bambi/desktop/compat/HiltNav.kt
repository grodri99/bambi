package androidx.hilt.navigation.compose

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel

@Composable
inline fun <reified VM : ViewModel> hiltViewModel(key: String? = null): VM =
    bambi.desktop.di.desktopViewModel(VM::class.java, key)
