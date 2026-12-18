package bambi.desktop

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GlobalBackTest {
    @Test fun global_back_is_hidden_on_player_and_root_routes() {
        assertFalse(showGlobalBack("player")); assertFalse(showGlobalBack("main")); assertFalse(showGlobalBack(null))
        assertTrue(showGlobalBack("details")); assertTrue(showGlobalBack("settings"))
    }
}
