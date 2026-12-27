package bambi.desktop.replace

import com.shieldstream.tv.domain.DownloadEnqueueResult
import com.shieldstream.tv.domain.DownloadsRepository
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.StorageOption
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Las descargas no existen en la versión de Mac: siempre "sin almacenamiento". */
@Singleton
class DownloadsRepositoryDesktop @Inject constructor() : DownloadsRepository {
    override val downloads: StateFlow<List<Download>> = MutableStateFlow(emptyList<Download>()).asStateFlow()
    override val storagePath: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()
    override fun storageOptions(): List<StorageOption> = emptyList()
    override fun selectStorage(path: String) = Unit
    override fun availableBytes(): Long = 0L
    override fun enqueue(download: Download, expectedBytes: Long): DownloadEnqueueResult = DownloadEnqueueResult.NoStorage
    override fun find(id: String): Download? = null
    override fun localFileFor(id: String): String? = null
    override fun pause(id: String) = Unit
    override fun resume(id: String) = Unit
    override fun delete(id: String) = Unit
    override fun update(id: String, transform: (Download) -> Download) = Unit
}
