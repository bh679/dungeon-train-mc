package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.liveroom.LiveRoomTicketRoute.Busy;
import games.brennan.dungeontrain.liveroom.LiveRoomTicketRoute.Closed;
import games.brennan.dungeontrain.liveroom.LiveRoomTicketRoute.Issued;
import games.brennan.dungeontrain.liveroom.LiveRoomTicketRoute.NotAllowed;
import games.brennan.dungeontrain.liveroom.LiveRoomTicketRoute.Refused;
import games.brennan.dungeontrain.liveroom.LiveRoomTicketRoute.TryLater;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The room ticket call: what is asked, and what every answer means. */
class LiveRoomTicketRouteTest {

    private static final String TICKET = "dtr1.body.signature";

    @Test
    @DisplayName("the request carries a bare uuid, the name and the proof, and nothing else")
    void body() {
        JsonObject body = JsonParser.parseString(LiveRoomTicketRoute.body(
            UUID.fromString("00000000-0000-0000-0000-0000000000aa"), "Host", "dtp1.pass")).getAsJsonObject();

        assertEquals("000000000000000000000000000000aa", body.get("uuid").getAsString());
        assertEquals("Host", body.get("name").getAsString());
        assertEquals("dtp1.pass", body.get("serverId").getAsString());
        assertEquals(3, body.size());
    }

    @Test
    @DisplayName("a 200 with a ticket and its end is a ticket")
    void issued() {
        Issued issued = assertInstanceOf(Issued.class, LiveRoomTicketRoute.read(200,
            "{\"ok\":true,\"ticket\":\"" + TICKET + "\",\"expiresAt\":1798623468000}", null));

        assertEquals(TICKET, issued.ticket());
        assertEquals(1_798_623_468_000L, issued.expiresAtMs());
        assertFalse(issued.toString().contains(TICKET), "a ticket must never be printed");
    }

    @Test
    @DisplayName("a 200 that holds no usable ticket is a refusal, never a ticket")
    void brokenOk() {
        for (String body : new String[] {
            "", "not json", "[]", "{\"ok\":false,\"ticket\":\"" + TICKET + "\",\"expiresAt\":5}",
            "{\"ok\":true,\"expiresAt\":5}", "{\"ok\":true,\"ticket\":\"nope\",\"expiresAt\":5}",
            "{\"ok\":true,\"ticket\":\"" + TICKET + "\"}", "{\"ok\":true,\"ticket\":\"" + TICKET + "\",\"expiresAt\":\"soon\"}",
            "{\"ok\":true,\"ticket\":7,\"expiresAt\":5}", "{\"ok\":\"true\",\"ticket\":\"" + TICKET + "\",\"expiresAt\":5}"}) {
            assertInstanceOf(Refused.class, LiveRoomTicketRoute.read(200, body, null), body);
        }
        assertInstanceOf(Refused.class, LiveRoomTicketRoute.read(200, null, null));
    }

    @Test
    @DisplayName("403 is a proof the relay does not take")
    void notProven() {
        assertInstanceOf(NotAllowed.class, LiveRoomTicketRoute.read(403, "{\"error\":\"not_proven\"}", null));
    }

    @Test
    @DisplayName("404 and 405 mean live rooms are closed on this relay")
    void closed() {
        assertInstanceOf(Closed.class, LiveRoomTicketRoute.read(404, "{\"error\":\"live_rooms_closed\"}", null));
        assertInstanceOf(Closed.class, LiveRoomTicketRoute.read(404, "<html>Not Found</html>", null));
        assertInstanceOf(Closed.class, LiveRoomTicketRoute.read(405, "", null));
    }

    @Test
    @DisplayName("429 waits as long as the relay says, 20 s when it does not say, never over 30 s")
    void busy() {
        assertEquals(new Busy(7), LiveRoomTicketRoute.read(429, "{\"error\":\"rate_limited\"}", "7"));
        assertEquals(new Busy(20), LiveRoomTicketRoute.read(429, "", null));
        assertEquals(new Busy(20), LiveRoomTicketRoute.read(429, "", "Wed, 30 Dec 2026 12:00:00 GMT"));
        assertEquals(new Busy(30), LiveRoomTicketRoute.read(429, "", "900"));
        assertEquals(new Busy(1), LiveRoomTicketRoute.read(429, "", "0"));
        assertEquals(new Busy(1), LiveRoomTicketRoute.read(429, "", "-5"));
    }

    @Test
    @DisplayName("no answer and every 5xx may be asked again")
    void tryLater() {
        assertEquals(new TryLater(0), LiveRoomTicketRoute.read(0, "", null));
        assertEquals(new TryLater(503), LiveRoomTicketRoute.read(503, "{\"error\":\"tickets_unavailable\"}", null));
        assertEquals(new TryLater(500), LiveRoomTicketRoute.read(500, "{\"error\":\"ticket_failed\"}", null));
        assertEquals(new TryLater(502), LiveRoomTicketRoute.read(502, "<html>Bad Gateway</html>", null));
    }

    @Test
    @DisplayName("any other answer is a refusal that keeps the relay's own word")
    void refused() {
        assertEquals(new Refused(400, "bad_request"), LiveRoomTicketRoute.read(400, "{\"error\":\"bad_request\"}", null));
        assertEquals(new Refused(413, "body_too_large"), LiveRoomTicketRoute.read(413, "{\"error\":\"body_too_large\"}", null));
        assertEquals(new Refused(426, "version_mismatch"), LiveRoomTicketRoute.read(426, "{\"error\":\"version_mismatch\"}", null));
        assertEquals(new Refused(418, ""), LiveRoomTicketRoute.read(418, "teapot", null));
    }

    @Test
    @DisplayName("the next ticket is asked for a minute before the end, never sooner than 30 s after arriving")
    void renewAfter() {
        long now = 1_798_623_168_000L;
        assertEquals(240_000, LiveRoomTicketRoute.renewAfterMs(now, now + 300_000));
        assertEquals(30_000, LiveRoomTicketRoute.renewAfterMs(now, now + 70_000));
        // Clocks that disagree: a ticket that looks already over, or dated far ahead.
        assertEquals(30_000, LiveRoomTicketRoute.renewAfterMs(now, now - 5_000));
        assertEquals(LiveRoomTicketRoute.MOST_LIFE_MS - 60_000, LiveRoomTicketRoute.renewAfterMs(now, now + 3_600_000));
    }
}
