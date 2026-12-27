package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LowDiskSpaceWarningTest {

    @Test
    @DisplayName("Both chat warnings end in an [x] that opens Options at the Low Storage Warning row")
    void chatLineLinksToTheSetting() {
        for (boolean critical : new boolean[] {false, true}) {
            var line = LowDiskSpaceWarning.chatLine(critical, "3.2 GB");
            assertTrue(line.getString().endsWith(" [x]"), line.getString());
            assertEquals(List.of(List.of("options", "PERFORMANCE", "LOW_DISK_WARNING")), ChatClickValues.of(line));
        }
        assertEquals(ClientOptionsTab.Row.LOW_DISK_WARNING, ClientOptionsTab.rowNamed("LOW_DISK_WARNING"));
        assertTrue(ClientOptionsTab.rowsFor(ClientOptionsTab.PERFORMANCE, false, false, false)
                .contains(ClientOptionsTab.Row.LOW_DISK_WARNING));
    }
}
