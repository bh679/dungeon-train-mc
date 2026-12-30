package games.brennan.dungeontrain.world;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AutosaveFileTimesTest {

    @Test
    void theLineTakesTheListenersOutOfThePlayerFile() {
        long ms = 1_000_000L;
        assertEquals("[DT-AutoSave] on the server thread: player file 700 ms, chests and other listeners 50 ms, "
                + "stats 40 ms, advancements 3 ms, disk space check 6 ms; last in the background: "
                + "player file 812 ms, disk space check none",
            AutosaveFileTimes.format(new long[] {750 * ms, 50 * ms, 40 * ms, 3 * ms, 6 * ms}, 812, -1));
    }

    @Test
    void deferredTextArrivesOnceWhole() throws IOException {
        List<String> got = new ArrayList<>();
        DeferredTextWriter writer = new DeferredTextWriter(got::add);
        writer.write("{\"a\":");
        writer.flush();
        writer.write("1}");
        assertTrue(got.isEmpty(), "nothing leaves before the close");
        writer.close();
        writer.close();
        assertEquals(List.of("{\"a\":1}"), got);
    }
}
