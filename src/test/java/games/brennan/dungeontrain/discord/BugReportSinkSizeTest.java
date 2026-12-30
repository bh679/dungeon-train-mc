package games.brennan.dungeontrain.discord;

import games.brennan.dungeontrain.net.BugReportLogsPacket.LogBlob;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BugReportSinkSizeTest {

    private static LogBlob blob(int bytes) {
        return new LogBlob("latest.log.gz", new byte[bytes]);
    }

    @Test
    void theClientsBiggestSetFitsAndAFullPacketDoesNot() {
        int fourMb = 4 * 1024 * 1024;
        assertTrue(BugReportSink.fits(null));
        assertTrue(BugReportSink.fits(List.of()));
        assertTrue(BugReportSink.fits(List.of(blob(fourMb), blob(fourMb))));
        assertFalse(BugReportSink.fits(List.of(blob(fourMb), blob(fourMb), blob(1))));
    }
}
