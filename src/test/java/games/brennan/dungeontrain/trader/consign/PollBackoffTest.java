package games.brennan.dungeontrain.trader.consign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PollBackoffTest {

    @Test
    void waitsLongerWhileNothingChanges() {
        PollBackoff b = new PollBackoff();
        assertEquals(60, b.interval());
        b.onRead(false);
        assertEquals(120, b.interval());
        b.onRead(false);
        assertEquals(240, b.interval());
        b.onRead(false);
        assertEquals(600, b.interval());
        b.onRead(false);
        assertEquals(600, b.interval());
    }

    @Test
    void aChangeOrAnActionGoesBackToTheShortestWait() {
        PollBackoff b = new PollBackoff();
        b.onRead(false);
        b.onRead(false);
        b.onRead(true);
        assertEquals(60, b.interval());
        b.onRead(false);
        b.reset();
        assertEquals(60, b.interval());
    }

    @Test
    void aFailedReadRetriesAtTheShortestWait() {
        PollBackoff b = new PollBackoff();
        b.onRead(false);
        b.onRead(false);
        b.onFailedRead();
        assertEquals(60, b.interval());
        b.onFailedRead();
        assertEquals(60, b.interval());
        b.onRead(false);
        assertEquals(120, b.interval());
    }
}
