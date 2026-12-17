package com.shieldstream.tv.media

import com.shieldstream.tv.model.DeviceCapabilities
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.VideoCodec
import javax.inject.Inject
import javax.inject.Singleton

/** En el Mac el motor (libmpv) decodifica todo y convierte el HDR: se declara todo admitido. */
@Singleton
class DeviceCapabilityDetector @Inject constructor() {
    val capabilities: DeviceCapabilities = DeviceCapabilities(
        model = "Mac",
        heapLimitBytes = Runtime.getRuntime().maxMemory(),
        hardwareVideoCodecs = setOf(VideoCodec.H264, VideoCodec.HEVC, VideoCodec.VP9, VideoCodec.AV1),
        supportedHdr = setOf(HdrType.HDR10, HdrType.HLG, HdrType.DOLBY_VISION),
    )
}
