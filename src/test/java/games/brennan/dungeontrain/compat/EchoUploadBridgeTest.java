package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The life length passed to DiscordPresence is the run summary's {@code runSec}: whole active seconds. */
class EchoUploadBridgeTest {

    @Test
    void wholeSecondsOfTrainTimeNeverNegative() {
        assertEquals(0L, EchoUploadBridge.runSec(0L));
        assertEquals(0L, EchoUploadBridge.runSec(19L));
        assertEquals(1L, EchoUploadBridge.runSec(20L));
        assertEquals(600L, EchoUploadBridge.runSec(12_019L));
        assertEquals(0L, EchoUploadBridge.runSec(-400L));
    }
}
