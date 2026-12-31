package com.shieldstream.tv.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.domain.DownloadsRepository
import com.shieldstream.tv.model.StorageOption
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.Choice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject
import com.shieldstream.tv.strings.R as StringsR

// Ajustes → carpeta de descargas.

@HiltViewModel
class DownloadStorageViewModel @Inject constructor(
    private val downloads: DownloadsRepository,
) : ViewModel() {
    private val _options = MutableStateFlow(downloads.storageOptions())
    val options: StateFlow<List<StorageOption>> = _options.asStateFlow()
    val selected: StateFlow<String?> = downloads.storagePath

    /** Vuelve a mirar qué discos hay (por si se acaba de enchufar o quitar un USB). */
    fun refresh() {
        _options.value = downloads.storageOptions()
    }

    fun select(path: String) {
        refresh()
        // El disco puede haberse quitado con el panel abierto.
        if (_options.value.any { it.path == path }) downloads.selectStorage(path)
    }
}

/** Ajustes → Carpeta de descargas: memoria interna o un USB/tarjeta, con el espacio libre de cada uno. */
@Composable
internal fun DownloadStorageSetting(viewModel: DownloadStorageViewModel = hiltViewModel()) {
    val options by viewModel.options.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }
    val index = options.indexOfFirst { it.path == selected }.coerceAtLeast(0)
    val free: @Composable (StorageOption) -> String = {
        localizedStringResource(StringsR.string.downloads_storage_free, storageGb(it.freeBytes), storageGb(it.totalBytes))
    }
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.downloads_storage),
        help = listOfNotNull(
            localizedStringResource(StringsR.string.downloads_storage_hint),
            options.getOrNull(index)?.let { free(it) },
            localizedStringResource(StringsR.string.downloads_storage_note),
        ).joinToString("\n"),
        choices = options.map { Choice(it.label, free(it)) },
        selected = index,
        onSelect = { viewModel.select(options[it].path) },
    )
}

private fun storageGb(bytes: Long): String = String.format(Locale.getDefault(), "%.1f GB", bytes / 1_073_741_824.0)
