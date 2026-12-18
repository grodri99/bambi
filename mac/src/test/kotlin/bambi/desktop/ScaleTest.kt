package bambi.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class ScaleTest {
    @Test fun full_hd_is_double() = assertEquals(2f, tvDensity(1920, 1080))
    @Test fun qhd_scales() = assertEquals(2.6666667f, tvDensity(2560, 1440))
    @Test fun narrow_window_is_limited_by_width() = assertEquals(1f, tvDensity(960, 800))
}
