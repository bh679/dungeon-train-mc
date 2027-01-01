package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveRecentDeathsTest {

    private static final long T0 = 1_000_000L;

    private static List<String> names(LiveRecentDeaths d, long now) {
        return d.recent("Me", now).stream().map(LiveRecentDeaths.Entry::name).toList();
    }

    @Test
    @DisplayName("newest first, gone after five minutes")
    void window() {
        LiveRecentDeaths d = new LiveRecentDeaths();
        d.add(1, "Steve", T0);
        d.add(2, "Alex", T0 + 1000);
        assertEquals(List.of("Alex", "Steve"), names(d, T0 + LiveRecentDeaths.WINDOW_MS));
        assertEquals(List.of("Alex"), names(d, T0 + LiveRecentDeaths.WINDOW_MS + 1));
    }

    @Test
    @DisplayName("never this player; one entry per name, their latest death")
    void selfAndRepeats() {
        LiveRecentDeaths d = new LiveRecentDeaths();
        d.add(1, "Steve", T0);
        d.add(2, "me", T0);
        d.add(3, "STEVE", T0);
        assertEquals(List.of(3L), d.recent("Me", T0).stream().map(LiveRecentDeaths.Entry::seq).toList());
    }

    @Test
    @DisplayName("honoured, deleted and cleared deaths are not offered; the list is capped")
    void removal() {
        LiveRecentDeaths d = new LiveRecentDeaths();
        for (int i = 1; i <= 12; i++) d.add(i, "P" + i, T0);
        assertEquals(LiveRecentDeaths.MAX_LISTED, names(d, T0).size());
        assertEquals("P12", names(d, T0).getFirst());
        d.remove(12);
        assertEquals("P11", names(d, T0).getFirst());
        d.clear();
        assertEquals(List.of(), names(d, T0));
    }

    @Test
    @DisplayName("a button lasts until its death closes, inside the relay's 8 minutes, and a listed name has time left")
    void closes() {
        LiveRecentDeaths.Entry steve = new LiveRecentDeaths.Entry(1, "Steve", 1_000_000L);
        assertTrue(steve.openForMs(1_000_000L + 3 * 60 * 1000) > 0);
        assertEquals(1, steve.openForMs(1_000_000L + LiveRecentDeaths.CLOSES_MS - 1));
        assertEquals(0, steve.openForMs(1_000_000L + LiveRecentDeaths.CLOSES_MS));
        assertTrue(LiveRecentDeaths.CLOSES_MS < 8 * 60 * 1000);
        assertTrue(LiveRecentDeaths.CLOSES_MS - LiveRecentDeaths.WINDOW_MS >= 2 * 60 * 1000);
    }
}
