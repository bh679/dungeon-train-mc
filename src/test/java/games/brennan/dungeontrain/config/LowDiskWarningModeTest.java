package games.brennan.dungeontrain.config;

import games.brennan.dungeontrain.util.DiskSpace.Level;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LowDiskWarningModeTest {

    @Test
    @DisplayName("Each mode shows exactly the warnings its label promises")
    void modesShowWhatTheySay() {
        check(LowDiskWarningMode.ALL, true, true, true, true);
        check(LowDiskWarningMode.CRITICAL_ONLY, false, false, true, true);
        check(LowDiskWarningMode.POPUP_ONLY, false, true, false, true);
        check(LowDiskWarningMode.OFF, false, false, false, false);
    }

    private static void check(LowDiskWarningMode mode, boolean lowChat, boolean lowPopup,
                              boolean criticalChat, boolean criticalPopup) {
        assertEquals(lowChat, mode.showsChat(Level.LOW), mode + " low chat");
        assertEquals(lowPopup, mode.showsPopup(Level.LOW), mode + " low popup");
        assertEquals(criticalChat, mode.showsChat(Level.CRITICAL), mode + " critical chat");
        assertEquals(criticalPopup, mode.showsPopup(Level.CRITICAL), mode + " critical popup");
        assertEquals(false, mode.showsChat(Level.OK) || mode.showsPopup(Level.OK), mode + " ok");
    }
}
