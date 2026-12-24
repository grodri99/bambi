package com.shieldstream.tv.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.shieldstream.tv.R
import com.shieldstream.tv.domain.DownloadsRepository
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Baja lo que haya en la cola de descargas, de una en una y por orden, retomando cada fichero donde se quedó (cabecera
 * Range). Un solo trabajo lleva toda la cola: antes había uno por descarga y los que esperaban su turno, sin
 * notificación, los paraba Android a los diez minutos y volvían cada vez más tarde (hasta horas).
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val downloads: DownloadsRepository,
    private val resolveStream: com.shieldstream.tv.domain.ResolveStreamUseCase,
    baseClient: OkHttpClient,
    private val texts: Texts,
) : CoroutineWorker(context, params) {

    private val client = baseClient.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    override suspend fun doWork(): Result {
        if (!ONE_AT_A_TIME.tryLock()) return Result.success() // ya hay otro llevando la cola
        try {
            while (true) {
                val next = downloads.downloads.value.filter { it.status == DownloadStatus.QUEUED }.minByOrNull { it.createdAt }
                    ?: return Result.success()
                if (!download(next)) return Result.retry()
            }
        } finally {
            // Por si el último cambio del aviso llegó con el servicio ya parado: no se queda colgado.
            runCatching { NotificationManagerCompat.from(applicationContext).cancel(NOTIFICATION_ID) }
            ONE_AT_A_TIME.unlock()
        }
    }

    private fun isRunning(id: String) = downloads.find(id)?.status == DownloadStatus.RUNNING

    private fun fail(id: String, message: String?) =
        downloads.update(id) { if (it.status == DownloadStatus.RUNNING) it.copy(status = DownloadStatus.FAILED, error = message) else it }

    /** False si no hay conexión y hay que esperar (la descarga vuelve a la cola); true para seguir con la siguiente. */
    private suspend fun download(d: Download): Boolean {
        runCatching { setForeground(foregroundInfo(d, 0)) }
        downloads.update(d.id) { if (it.status == DownloadStatus.QUEUED) it.copy(status = DownloadStatus.RUNNING, error = null) else it }
        var current = d
        var refreshed = false
        var failures = 0
        var reached = 0L
        try {
            while (isRunning(d.id)) {
                try {
                    // El enlace se pide ahora (no al ponerlo en cola) y, si caduca a medias, se pide otro una vez.
                    if (current.url.isBlank()) current = withFreshLink(current)
                    withContext(Dispatchers.IO) { transfer(current) }
                    return true
                } catch (e: LinkExpired) {
                    if (current.source == null || refreshed) {
                        fail(d.id, e.message ?: texts.get(StringsR.string.downloads_link_expired))
                        return true
                    }
                    refreshed = true
                    current = current.copy(url = "")
                } catch (e: IOException) {
                    Log.w(TAG, "Descarga interrumpida (${e.message}); se reintenta")
                    val file = File(d.filePath)
                    if ((file.parentFile?.usableSpace ?: Long.MAX_VALUE) < MIN_FREE_BYTES) {
                        fail(d.id, texts.get(StringsR.string.downloads_disk_full))
                        return true
                    }
                    // Mientras avance, los cortes no cuentan: un fichero grande puede sufrir muchos.
                    if (file.length() > reached) {
                        reached = file.length()
                        failures = 0
                        refreshed = false
                    }
                    if (++failures > LOCAL_RETRIES) {
                        if (runAttemptCount >= MAX_ATTEMPTS) {
                            fail(d.id, e.message)
                            return true
                        }
                        downloads.update(d.id) { if (it.status == DownloadStatus.RUNNING) it.copy(status = DownloadStatus.QUEUED) else it }
                        return false
                    }
                    delay(RETRY_MS * failures)
                }
            }
            return true // pausada o borrada mientras tanto
        } catch (e: CancellationException) {
            // Android ha parado el trabajo (sin red, por ejemplo): vuelve a la cola para cuando siga.
            downloads.update(d.id) { if (it.status == DownloadStatus.RUNNING) it.copy(status = DownloadStatus.QUEUED) else it }
            throw e
        }
    }

    private suspend fun withFreshLink(d: Download): Download {
        val source = d.source ?: throw LinkExpired()
        val terminal = resolveStream(source).first {
            it is com.shieldstream.tv.domain.ResolveState.Ready || it is com.shieldstream.tv.domain.ResolveState.Failed
        }
        val url = when (terminal) {
            is com.shieldstream.tv.domain.ResolveState.Ready -> terminal.url
            is com.shieldstream.tv.domain.ResolveState.Failed ->
                // Que el debrid no responda un momento no es que la fuente ya no exista.
                if (terminal.notCached || terminal.blocked) throw LinkExpired(terminal.message) else throw IOException(terminal.message)
            else -> throw LinkExpired()
        }
        downloads.update(d.id) { it.copy(url = url) }
        return d.copy(url = url)
    }

    private suspend fun transfer(d: Download) {
        val file = File(d.filePath)
        file.parentFile?.mkdirs()
        var have = if (file.exists()) file.length() else 0L
        val request = Request.Builder().url(d.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 416) {
                // Se pide desde donde se quedó y el servidor dice que ahí ya no hay nada: o está entero, o no es el mismo.
                val real = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                    ?: downloads.find(d.id)?.totalBytes?.takeIf { it > 0 }
                if (have > 0 && have == real) {
                    finish(d.id, have)
                    return
                }
                file.delete() // lo que hay no encaja con lo que da el servidor: de cero
                throw IOException("HTTP 416")
            }
            if (response.code in setOf(401, 403, 404, 410)) throw LinkExpired()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Sin contenido")
            if (have > 0 && response.code != 206) {
                // El servidor no permite retomar: se empieza de cero.
                have = 0
            }
            val total = when {
                response.code == 206 -> response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                else -> body.contentLength().takeIf { it > 0 }
            } ?: d.totalBytes
            downloads.update(d.id) { it.copy(totalBytes = total, downloadedBytes = have) }
            FileOutputStream(file, have > 0).use { out ->
                val buffer = ByteArray(BUFFER)
                val input = body.byteStream()
                var lastUi = 0L
                var lastNotice = 0L
                // A 35 MB/s se acumulan cientos de MB sin escribir y cualquier otro guardado (el progreso, los ajustes)
                // espera segundos detrás: se vuelca poco a poco para que el disco no se atasque.
                var unsynced = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    have += read
                    unsynced += read
                    if (unsynced >= SYNC_BYTES) {
                        unsynced = 0
                        runCatching { out.fd.sync() }
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastUi > UI_INTERVAL_MS) {
                        lastUi = now
                        if (!isRunning(d.id)) return // pausada o borrada
                        val done = have
                        downloads.update(d.id) { it.copy(downloadedBytes = done) }
                    }
                    if (now - lastNotice > NOTIFICATION_INTERVAL_MS && total > 0) {
                        lastNotice = now
                        updateNotice(d, ((have * 100) / total).toInt())
                    }
                }
            }
            if (total > 0 && have < total) throw IOException("Incompleto: $have de $total")
            finish(d.id, have)
        }
    }

    @android.annotation.SuppressLint("MissingPermission") // runCatching cubre el permiso de notificaciones denegado.
    private fun finish(id: String, bytes: Long) {
        downloads.update(id) { it.copy(status = DownloadStatus.DONE, downloadedBytes = bytes, totalBytes = maxOf(it.totalBytes, bytes)) }
        val d = downloads.find(id) ?: return
        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(
                id.hashCode(),
                NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle(texts.get(StringsR.string.downloads_finished))
                    .setContentText(listOfNotNull(d.title, d.episodeLabel).joinToString(" · "))
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    /**
     * El aviso se cambia directamente y no con setForeground: eso manda una orden al servicio y Android, al atenderla,
     * para la interfaz hasta que acaben los guardados pendientes. Con el disco ocupado por la propia descarga eran más
     * de 5 s y el sistema cerraba Bambi por no responder.
     */
    @android.annotation.SuppressLint("MissingPermission") // runCatching cubre el permiso de notificaciones denegado.
    private fun updateNotice(d: Download, percent: Int) {
        runCatching { NotificationManagerCompat.from(applicationContext).notify(NOTIFICATION_ID, progressNotification(d, percent)) }
    }

    private fun progressNotification(d: Download, percent: Int) = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_launcher)
        .setContentTitle(texts.get(StringsR.string.downloads_in_progress))
        .setContentText(listOfNotNull(d.title, d.episodeLabel).joinToString(" · "))
        .setProgress(100, percent, percent == 0)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .build()

    private fun foregroundInfo(d: Download, percent: Int): ForegroundInfo {
        createChannel()
        val notification = progressNotification(d, percent)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(CHANNEL_ID, texts.get(StringsR.string.downloads_title), NotificationManager.IMPORTANCE_LOW)
        NotificationManagerCompat.from(applicationContext).createNotificationChannel(channel)
    }

    private class LinkExpired(message: String? = null) : Exception(message)

    companion object {
        private const val TAG = "Downloads"
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 7301
        private const val BUFFER = 256 * 1024
        private const val SYNC_BYTES = 16L * 1024 * 1024
        private const val UI_INTERVAL_MS = 1_000L
        private const val NOTIFICATION_INTERVAL_MS = 5_000L
        private const val MAX_ATTEMPTS = 6
        private const val LOCAL_RETRIES = 4
        private const val RETRY_MS = 3_000L
        private const val MIN_FREE_BYTES = 50L * 1024 * 1024
        private val ONE_AT_A_TIME = Mutex()

        /** Hay un trabajo llevando la cola ahora mismo. */
        val isBusy: Boolean get() = ONE_AT_A_TIME.isLocked
    }
}
