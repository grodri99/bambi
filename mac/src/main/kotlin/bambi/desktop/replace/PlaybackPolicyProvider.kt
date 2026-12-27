package com.shieldstream.tv.media

import com.shieldstream.tv.model.DeviceCapabilities
import com.shieldstream.tv.model.DeviceOptimization
import com.shieldstream.tv.model.PlaybackPolicy
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaybackPolicyProvider @Inject constructor(
    private val deviceCapabilities: DeviceCapabilityDetector,
) {
    val capabilities: DeviceCapabilities get() = deviceCapabilities.capabilities

    fun automatic(): PlaybackPolicy = capabilities.let { PlaybackPolicy.automatic(it.heapLimitBytes, it.totalRamBytes) }

    fun resolve(
        optimization: DeviceOptimization,
        customBufferSeconds: Int,
        seekThumbnails: Boolean?,
    ): PlaybackPolicy = when (optimization) {
        // Como el original: el modo de avance es una preferencia aparte; el automático solo pone el valor por defecto.
        DeviceOptimization.AUTOMATIC -> automatic().let { auto -> auto.copy(seekThumbnails = seekThumbnails ?: auto.seekThumbnails) }
        DeviceOptimization.CUSTOM -> PlaybackPolicy.custom(customBufferSeconds, seekThumbnails ?: true)
    }
}
