package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.LiveRoomGates.Rider;
import games.brennan.dungeontrain.liveroom.LiveRoomGates.Verdict;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The gates, the backoff, the relay address and the match keys. */
class LiveRoomSmallPartsTest {

    private static final Rider ADULT = new Rider(false, true);
    private static final Rider KID = new Rider(true, true);
    private static final Rider NO_CONSENT = new Rider(false, false);

    @Test
    @DisplayName("adults who allowed internet access, on a live world with a relay set, may look")
    void allowed() {
        assertEquals(Verdict.ALLOWED, LiveRoomGates.check(false, true, List.of(ADULT)));
        assertEquals(Verdict.ALLOWED, LiveRoomGates.check(false, true, List.of(ADULT, ADULT, ADULT)));
        assertTrue(Verdict.ALLOWED.allowed());
    }

    @Test
    @DisplayName("an off-record world never looks, whoever rides")
    void offRecord() {
        assertEquals(Verdict.OFF_RECORD_WORLD, LiveRoomGates.check(true, true, List.of(ADULT)));
        assertEquals(Verdict.OFF_RECORD_WORLD, LiveRoomGates.check(true, false, List.of()));
    }

    @Test
    @DisplayName("no relay set, no lookup")
    void noRelay() {
        assertEquals(Verdict.NO_RELAY, LiveRoomGates.check(false, false, List.of(ADULT)));
    }

    @Test
    @DisplayName("an empty train does not look")
    void noRiders() {
        assertEquals(Verdict.NO_RIDERS, LiveRoomGates.check(false, true, List.of()));
    }

    @Test
    @DisplayName("one Kid mode rider keeps the whole party solo")
    void kid() {
        assertEquals(Verdict.KID_MODE, LiveRoomGates.check(false, true, List.of(KID)));
        assertEquals(Verdict.KID_MODE, LiveRoomGates.check(false, true, List.of(ADULT, ADULT, KID)));
        assertEquals(Verdict.KID_MODE, LiveRoomGates.check(false, true, List.of(new Rider(true, false))));
    }

    @Test
    @DisplayName("one rider without internet consent keeps the whole party solo")
    void consent() {
        assertEquals(Verdict.NO_CONSENT, LiveRoomGates.check(false, true, List.of(NO_CONSENT)));
        assertEquals(Verdict.NO_CONSENT, LiveRoomGates.check(false, true, List.of(ADULT, NO_CONSENT)));
    }

    @Test
    @DisplayName("every verdict but allowed says no, with a reason")
    void verdicts() {
        for (Verdict verdict : Verdict.values()) {
            assertEquals(verdict == Verdict.ALLOWED, verdict.allowed());
            assertFalse(verdict.why().isBlank());
        }
    }

    @Test
    @DisplayName("backoff doubles from 1 s to a 30 s ceiling, and starts over on reset")
    void backoff() {
        LiveRoomBackoff backoff = new LiveRoomBackoff();
        long[] expected = {1_000, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000, 30_000};
        for (long wait : expected) assertEquals(wait, backoff.next());
        backoff.reset();
        assertEquals(1_000, backoff.next());
        assertEquals(2_000, backoff.next());
    }

    @Test
    @DisplayName("backoff refuses nonsense limits")
    void backoffLimits() {
        assertThrows(IllegalArgumentException.class, () -> new LiveRoomBackoff(0, 10));
        assertThrows(IllegalArgumentException.class, () -> new LiveRoomBackoff(20, 10));
        LiveRoomBackoff flat = new LiveRoomBackoff(5, 5);
        assertEquals(5, flat.next());
        assertEquals(5, flat.next());
    }

    @Test
    @DisplayName("a relay address is host:port and nothing else")
    void relayAddress() {
        assertEquals(Optional.of(new LiveRoomRelayAddress("127.0.0.1", 47311)), LiveRoomRelayAddress.parse(" 127.0.0.1:47311 "));
        assertEquals(Optional.of(new LiveRoomRelayAddress("relay.example", 1)), LiveRoomRelayAddress.parse("relay.example:1"));
        for (String bad : new String[] {null, "", "   ", "host", "host:", ":47311", "host:0", "host:65536", "host:abc", "host:-1"}) {
            assertEquals(Optional.empty(), LiveRoomRelayAddress.parse(bad), String.valueOf(bad));
        }
    }

    @Test
    @DisplayName("Ranked and Free Play get different room keys, so the relay never pairs them")
    void modesNeverShareAKey() {
        List<UUID> one = List.of(UUID.randomUUID());
        LiveRoomRequest ranked = new LiveRoomRequest("garden", "abc123", false, 40, one);
        LiveRoomRequest freePlay = new LiveRoomRequest("garden", "abc123", true, 40, one);
        assertNotEquals(ranked.roomSetKey(), freePlay.roomSetKey());
        assertEquals(ranked.buildKey(), freePlay.buildKey());
    }

    @Test
    @DisplayName("the room key follows the room, the build key follows the packet code")
    void keys() {
        List<UUID> party = List.of(UUID.randomUUID(), UUID.randomUUID());
        LiveRoomRequest request = new LiveRoomRequest("garden", "abc123", false, 40, party);
        assertEquals(request.roomSetKey(), new LiveRoomRequest("garden", "zzz", false, 7, List.of()).roomSetKey());
        assertNotEquals(request.roomSetKey(), new LiveRoomRequest("library", "abc123", false, 40, party).roomSetKey());
        assertNotEquals(request.buildKey(), new LiveRoomRequest("garden", "abc124", false, 40, party).buildKey());
        assertEquals(2, request.partySize());
    }
}
