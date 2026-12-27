package com.shieldstream.tv.settings.transfer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.settings.FocusCard
import com.shieldstream.tv.settings.SettingsMuted
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.BottomActionDialog
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.restartApp
import kotlinx.coroutines.delay

private fun megabytes(bytes: Long): String = "%.1f MB".format(java.util.Locale.US, bytes / (1024.0 * 1024.0))

/** Vacía cachés: imágenes, subtítulos, Inicio guardado y actualizaciones descargadas. No toca ajustes ni progreso. */
@Composable
internal fun ClearCacheCard(viewModel: MaintenanceViewModel = hiltViewModel()) {
    val size by viewModel.cacheBytes.collectAsStateWithLifecycle()
    val freed by viewModel.freedBytes.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshCacheSize() }
    FocusCard(onClick = viewModel::clearCache) { _ ->
        Column {
            Text(
                localizedStringResource(StringsR.string.settings_clear_cache),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )
            Text(
                freed?.let { localizedStringResource(StringsR.string.settings_clear_cache_done, megabytes(it)) }
                    ?: size?.let { localizedStringResource(StringsR.string.settings_clear_cache_summary, megabytes(it)) }
                    ?: localizedStringResource(StringsR.string.settings_clear_cache_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = SettingsMuted,
            )
        }
    }
}

/** Entrada al traspaso de configuración entre teles. */
@Composable
internal fun DeviceTransferCard(viewModel: MaintenanceViewModel = hiltViewModel()) {
    FocusCard(onClick = viewModel::openTransfer) { _ ->
        Column {
            Text(
                localizedStringResource(StringsR.string.settings_transfer),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )
            Text(
                localizedStringResource(StringsR.string.settings_transfer_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = SettingsMuted,
            )
        }
    }
    TransferDialog(viewModel)
}

@Composable
private fun TransferDialog(viewModel: MaintenanceViewModel) {
    val state by viewModel.transferState.collectAsStateWithLifecycle()
    if (state == TransferUiState.Closed) return
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(state::class) { first.requestFocusWithRetry() }
    BottomActionDialog(title = localizedStringResource(StringsR.string.settings_transfer), onDismiss = viewModel::closeTransfer) {
        Column(Modifier.padding(horizontal = 48.dp).widthIn(max = 900.dp)) {
            when (val s = state) {
                TransferUiState.Closed -> Unit
                TransferUiState.Choose -> {
                    Hint(localizedStringResource(StringsR.string.settings_transfer_choose))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TvButton(localizedStringResource(StringsR.string.settings_transfer_send), viewModel::send, Modifier.focusRequester(first))
                        TvButton(localizedStringResource(StringsR.string.settings_transfer_receive), viewModel::searchPeers)
                    }
                }
                is TransferUiState.Sending -> {
                    Hint(
                        if (s.done) localizedStringResource(StringsR.string.settings_transfer_sent)
                        else localizedStringResource(StringsR.string.settings_transfer_sending_hint),
                    )
                    Text(
                        s.code.chunked(3).joinToString(" "),
                        color = Color.White,
                        fontSize = 56.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 6.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    TvButton(localizedStringResource(StringsR.string.settings_transfer_close), viewModel::closeTransfer, Modifier.focusRequester(first))
                }
                is TransferUiState.Searching -> {
                    Hint(
                        if (s.peers.isEmpty()) localizedStringResource(StringsR.string.settings_transfer_searching)
                        else localizedStringResource(StringsR.string.settings_transfer_pick_device),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        s.peers.forEachIndexed { i, peer ->
                            TvButton(peer.name, { viewModel.pickPeer(peer) }, if (i == 0) Modifier.focusRequester(first) else Modifier)
                        }
                        TvButton(
                            localizedStringResource(StringsR.string.settings_transfer_close),
                            viewModel::closeTransfer,
                            if (s.peers.isEmpty()) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                }
                is TransferUiState.EnterCode -> {
                    Hint(
                        when (s.error) {
                            TransferError.WRONG_CODE -> localizedStringResource(StringsR.string.settings_transfer_wrong_code)
                            TransferError.EXPIRED -> localizedStringResource(StringsR.string.settings_transfer_expired)
                            null -> localizedStringResource(StringsR.string.settings_transfer_enter_code, s.peer.name)
                        },
                    )
                    Text(
                        (s.digits + "•".repeat(MaintenanceViewModel.CODE_LENGTH - s.digits.length)).chunked(3).joinToString(" "),
                        color = Color.White,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 6.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    DigitPad(onDigit = viewModel::typeDigit, onDelete = viewModel::deleteDigit, firstRequester = first)
                }
                is TransferUiState.Receiving -> Hint(localizedStringResource(StringsR.string.settings_transfer_receiving, s.peer.name))
                TransferUiState.Received -> {
                    Hint(localizedStringResource(StringsR.string.settings_transfer_received))
                    LaunchedEffect(Unit) {
                        delay(2_500)
                        restartApp(context)
                    }
                }
                is TransferUiState.Failed -> {
                    Hint(localizedStringResource(StringsR.string.settings_transfer_failed, s.message))
                    TvButton(localizedStringResource(StringsR.string.settings_transfer_close), viewModel::closeTransfer, Modifier.focusRequester(first))
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = SettingsMuted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 12.dp))
}

/** Teclado numérico para el mando (los de las teles no suelen tener números). */
@Composable
private fun DigitPad(onDigit: (Char) -> Unit, onDelete: () -> Unit, firstRequester: FocusRequester) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789", "0").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                row.forEach { d ->
                    TvButton(d.toString(), { onDigit(d) }, if (d == '1') Modifier.focusRequester(firstRequester).width(72.dp) else Modifier.width(72.dp))
                }
                if (row == "0") TvButton("⌫", onDelete, Modifier.width(72.dp))
            }
        }
    }
}
