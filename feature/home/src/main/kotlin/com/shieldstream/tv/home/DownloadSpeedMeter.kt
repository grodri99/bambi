package com.shieldstream.tv.home

import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus

/** Velocidad (bytes/s) de lo que se está bajando, suavizada para que el número no baile. */
class DownloadSpeedMeter {
    private data class Sample(val at: Long, val bytes: Long, val speed: Double)

    private val samples = HashMap<String, Sample>()

    /** Llamar cada segundo, más o menos. Solo salen las que tienen ya una velocidad medida. */
    fun update(downloads: List<Download>, now: Long): Map<String, Long> {
        val running = downloads.filter { it.status == DownloadStatus.RUNNING }
        samples.keys.retainAll(running.map { it.id }.toSet())
        running.forEach { d ->
            val previous = samples[d.id]
            val elapsed = now - (previous?.at ?: now)
            samples[d.id] = when {
                previous == null || d.downloadedBytes < previous.bytes -> Sample(now, d.downloadedBytes, 0.0)
                elapsed < MIN_INTERVAL_MS -> previous
                else -> {
                    val instant = (d.downloadedBytes - previous.bytes) * 1000.0 / elapsed
                    val speed = if (previous.speed <= 0.0) instant else previous.speed * (1 - WEIGHT) + instant * WEIGHT
                    Sample(now, d.downloadedBytes, speed)
                }
            }
        }
        return samples.filterValues { it.speed >= 1.0 }.mapValues { it.value.speed.toLong() }
    }

    private companion object {
        const val MIN_INTERVAL_MS = 500L
        const val WEIGHT = 0.3
    }
}

/** Minutos que faltan (mínimo 1), o null si aún no se puede saber. */
internal fun minutesLeft(download: Download, bytesPerSecond: Long?): Int? {
    val left = download.totalBytes - download.downloadedBytes
    if (bytesPerSecond == null || bytesPerSecond <= 0 || download.totalBytes <= 0 || left <= 0) return null
    val minutes = (left / bytesPerSecond + 59) / 60
    return minutes.coerceAtLeast(1).takeIf { it < 100 * 60 }?.toInt()
}

/** En marcha: primero la que se baja y luego la cola en su orden real. */
internal fun pendingDownloads(downloads: List<Download>): List<Download> =
    downloads.filter { !it.isDone }.sortedWith(
        compareBy<Download> { if (it.status == DownloadStatus.RUNNING) 0 else if (it.isActive) 1 else 2 }.thenBy { it.createdAt },
    )

/** Terminadas: lo último arriba, con los episodios de cada serie juntos y en orden. */
internal fun finishedDownloads(downloads: List<Download>): List<Download> =
    downloads.filter { it.isDone }
        .groupBy { it.itemId }.values
        .sortedByDescending { group -> group.maxOf { it.createdAt } }
        .flatMap { group -> group.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 })) }
