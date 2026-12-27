package com.shieldstream.tv.media

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import com.shieldstream.tv.model.DeviceCapabilities
import com.shieldstream.tv.model.VideoCodec
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceCapabilityDetector @Inject constructor(
    private val displayCapabilities: DisplayCapabilityDetector,
    @ApplicationContext private val context: Context,
) {
    private val staticCapabilities by lazy {
        DeviceCapabilities(
            model = Build.MODEL.ifBlank { "Android TV" },
            heapLimitBytes = Runtime.getRuntime().maxMemory(),
            hardwareVideoCodecs = hardwareVideoCodecs(),
            supportedHdr = emptySet(),
            totalRamBytes = totalRam(),
        )
    }

    val capabilities: DeviceCapabilities
        get() = staticCapabilities.copy(supportedHdr = displayCapabilities.supportedHdrTypes())

    private fun totalRam(): Long = runCatching {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        info.totalMem.takeIf { it > 0 }
    }.getOrNull() ?: Long.MAX_VALUE

    private fun hardwareVideoCodecs(): Set<VideoCodec> = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filterNot { it.isEncoder }
            .filterNot(::isSoftwareDecoder)
            .flatMap { codec -> runCatching { codec.supportedTypes.asList() }.getOrDefault(emptyList()) }
            .mapNotNull(VideoCodec::fromMimeType)
            .toSet()
    }.getOrDefault(emptySet())

    private fun isSoftwareDecoder(codec: android.media.MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return !codec.isHardwareAccelerated
        val name = codec.name.lowercase()
        return SOFTWARE_DECODER_PREFIXES.any(name::startsWith)
    }

    private companion object {
        val SOFTWARE_DECODER_PREFIXES = listOf("omx.google.", "c2.android.", "c2.dav1d.", "c2.lib")
    }
}
