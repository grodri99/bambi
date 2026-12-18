package com.shieldstream.tv.settings.transfer

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import com.shieldstream.tv.domain.BackupRepository
import com.shieldstream.tv.strings.R as StringsR
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Estado del panel «Llevar Bambi a otro dispositivo». */
sealed interface TransferUiState {
    data object Closed : TransferUiState
    data object Choose : TransferUiState
    data class Sending(val code: String, val done: Boolean) : TransferUiState
    data class Searching(val peers: List<TransferPeer>) : TransferUiState
    data class EnterCode(val peer: TransferPeer, val digits: String, val error: TransferError? = null) : TransferUiState
    data class Receiving(val peer: TransferPeer) : TransferUiState
    data object Received : TransferUiState
    data class Failed(val message: String) : TransferUiState
}

enum class TransferError { WRONG_CODE, EXPIRED }

@HiltViewModel
class MaintenanceViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backup: BackupRepository,
    private val transfer: DeviceTransfer,
) : ViewModel() {

    // ------------------------------------------------------------------------------------- caché
    private val _cacheBytes = MutableStateFlow<Long?>(null)
    val cacheBytes: StateFlow<Long?> = _cacheBytes.asStateFlow()
    private val _freedBytes = MutableStateFlow<Long?>(null)
    val freedBytes: StateFlow<Long?> = _freedBytes.asStateFlow()

    fun refreshCacheSize() {
        viewModelScope.launch {
            _cacheBytes.value = withContext(Dispatchers.IO) { backup.cacheSize() + imageCacheSize() }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) {
                val images = imageCacheSize()
                context.imageLoader.memoryCache?.clear()
                runCatching { context.imageLoader.diskCache?.clear() }
                backup.clearCaches() + images
            }
            _freedBytes.value = freed
            refreshCacheSize()
        }
    }

    private fun imageCacheSize(): Long = runCatching { context.imageLoader.diskCache?.size ?: 0L }.getOrDefault(0L)

    // ------------------------------------------------------------------------------------- traspaso
    private val _transfer = MutableStateFlow<TransferUiState>(TransferUiState.Closed)
    val transferState: StateFlow<TransferUiState> = _transfer.asStateFlow()

    fun openTransfer() { _transfer.value = TransferUiState.Choose }

    fun closeTransfer() {
        transfer.stopSending()
        transfer.stopDiscovery()
        _transfer.value = TransferUiState.Closed
    }

    fun send() {
        val code = runCatching { transfer.startSending() }.getOrElse {
            _transfer.value = TransferUiState.Failed(it.message ?: "")
            return
        }
        _transfer.value = TransferUiState.Sending(code, done = false)
        viewModelScope.launch {
            transfer.sent.collect { done ->
                val current = _transfer.value
                if (current is TransferUiState.Sending) _transfer.value = current.copy(done = done)
            }
        }
    }

    fun searchPeers() {
        transfer.startDiscovery()
        _transfer.value = TransferUiState.Searching(emptyList())
        viewModelScope.launch {
            transfer.peers.collect { peers ->
                if (_transfer.value is TransferUiState.Searching) _transfer.value = TransferUiState.Searching(peers)
            }
        }
    }

    fun pickPeer(peer: TransferPeer) { _transfer.value = TransferUiState.EnterCode(peer, "") }

    fun typeDigit(digit: Char) {
        val s = _transfer.value as? TransferUiState.EnterCode ?: return
        if (s.digits.length >= CODE_LENGTH) return
        val digits = s.digits + digit
        _transfer.value = s.copy(digits = digits, error = null)
        if (digits.length == CODE_LENGTH) receive(s.peer, digits)
    }

    fun deleteDigit() {
        val s = _transfer.value as? TransferUiState.EnterCode ?: return
        _transfer.value = s.copy(digits = s.digits.dropLast(1), error = null)
    }

    private fun receive(peer: TransferPeer, code: String) {
        _transfer.value = TransferUiState.Receiving(peer)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { transfer.receive(peer, code) }
            _transfer.value = when (result) {
                DeviceTransfer.ReceiveResult.Done -> {
                    transfer.stopDiscovery()
                    TransferUiState.Received
                }
                DeviceTransfer.ReceiveResult.WrongCode -> TransferUiState.EnterCode(peer, "", TransferError.WRONG_CODE)
                DeviceTransfer.ReceiveResult.Expired -> TransferUiState.EnterCode(peer, "", TransferError.EXPIRED)
                DeviceTransfer.ReceiveResult.Incompatible -> TransferUiState.Failed(context.getString(StringsR.string.settings_transfer_incompatible))
                is DeviceTransfer.ReceiveResult.Failed -> TransferUiState.Failed(result.message)
            }
        }
    }

    override fun onCleared() {
        transfer.stopSending()
        transfer.stopDiscovery()
        super.onCleared()
    }

    companion object {
        const val CODE_LENGTH = 6
    }
}
