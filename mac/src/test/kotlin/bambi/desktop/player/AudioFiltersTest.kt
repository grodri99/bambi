package bambi.desktop.player

import com.shieldstream.tv.model.EqualizerPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFiltersTest {
    @Test fun nothing_when_both_are_off() = assertEquals("", AudioFilters.build(0, EqualizerPreset.OFF))

    @Test fun voice_boost_raises_the_middle_like_the_tv() {
        val f = AudioFilters.build(1, EqualizerPreset.OFF)
        assertTrue(f, f.startsWith("lavfi=[aformat=channel_layouts=stereo,pan=stereo|"))
        // Ganancia 1,6 en el centro, 1/√1,6 en los lados y normalizado (2/(g+1)): igual que VoiceBoostAudioProcessor.
        assertTrue(f, f.contains("c0=0.919*c0+0.311*c1|c1=0.311*c0+0.919*c1"))
    }

    @Test fun equalizer_uses_the_tv_curves_with_headroom() {
        val f = AudioFilters.build(0, EqualizerPreset.VOICES)
        assertTrue(f, f.startsWith("lavfi=[volume=-5.0dB,"))
        assertTrue(f, f.contains("equalizer=f=60:t=o:w=1:g=-4.0"))
        assertTrue(f, f.contains("equalizer=f=2500:t=o:w=1:g=5.0"))
        assertTrue(f, f.endsWith("]"))
    }
}
