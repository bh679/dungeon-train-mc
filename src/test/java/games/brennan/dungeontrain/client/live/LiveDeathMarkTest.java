package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.net.relay.LiveFeedClient.StreamerDeath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LiveDeathMarkTest {

    private static final StreamerDeath DROWNED = new StreamerDeath("Ava drowned", null, null);

    private StreamerDeath waiting;
    private final List<String> sent = new ArrayList<>();
    private final LiveDeathMark mark = new LiveDeathMark(() -> {
        StreamerDeath d = waiting;
        waiting = null;
        return d;
    }, (token, death) -> sent.add(token + ":" + (death == null ? "" : death.text())));

    @Test
    @DisplayName("the message lands after the stream's end: held for it, sent once")
    void messageAfter() {
        mark.begin("t");
        mark.tick();
        assertEquals(List.of(), sent);
        waiting = DROWNED;
        mark.tick();
        mark.tick();
        mark.flush();
        assertEquals(List.of("t:Ava drowned"), sent);
    }

    @Test
    @DisplayName("already here: sent at once")
    void messageBefore() {
        waiting = DROWNED;
        mark.begin("t");
        assertEquals(List.of("t:Ava drowned"), sent);
    }

    @Test
    @DisplayName("no message: sent without it after a second, or when the stream ends")
    void noMessage() {
        mark.begin("t");
        for (int i = 1; i < LiveDeathMark.MAX_WAIT_TICKS; i++) mark.tick();
        assertEquals(List.of(), sent);
        mark.tick();
        assertEquals(List.of("t:"), sent);
        mark.begin("u");
        mark.flush();
        assertEquals(List.of("t:", "u:"), sent);
    }
}
