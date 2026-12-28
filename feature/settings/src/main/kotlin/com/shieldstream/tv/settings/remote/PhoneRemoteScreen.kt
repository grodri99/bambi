package com.shieldstream.tv.settings.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.ui.component.QrCode
import com.shieldstream.tv.settings.SettingsMuted
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.theme.AppColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PhoneRemoteViewModel @Inject constructor(private val server: PhoneRemoteServer) : ViewModel() {
    val url: StateFlow<String?> = server.url
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) { _failed.value = runCatching { server.start() }.isFailure }
    }

    fun disconnect() = server.stop()
}

/** Ajustes → Móvil como mando: el QR. Al salir sigue encendido, hasta desconectarlo o cerrar Bambi. */
@Composable
fun PhoneRemoteScreen(onDone: () -> Unit, viewModel: PhoneRemoteViewModel = hiltViewModel()) {
    val url by viewModel.url.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    val done = remember { FocusRequester() }
    LaunchedEffect(Unit) { done.requestFocusWithRetry() }
    Box(Modifier.fillMaxSize().background(AppColors.ScreenGradient).onBackKey(enabled = true) { onDone() }) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 72.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(localizedStringResource(StringsR.string.settings_remote), fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(14.dp))
                Text(
                    localizedStringResource(if (failed) StringsR.string.settings_phone_config_no_network else StringsR.string.settings_remote_hint),
                    style = MaterialTheme.typography.titleLarge,
                    color = SettingsMuted,
                )
                Spacer(Modifier.height(28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TvButton(localizedStringResource(StringsR.string.settings_done), onClick = onDone, modifier = Modifier.focusRequester(done))
                    if (url != null) {
                        TvButton(
                            localizedStringResource(StringsR.string.settings_remote_off),
                            onClick = {
                                viewModel.disconnect()
                                onDone()
                            },
                        )
                    }
                }
            }
            url?.let {
                Spacer(Modifier.width(48.dp))
                Box(Modifier.size(290.dp).background(Color.White, RoundedCornerShape(14.dp)).padding(16.dp)) {
                    QrCode(it, Modifier.fillMaxSize())
                }
            }
        }
    }
}
