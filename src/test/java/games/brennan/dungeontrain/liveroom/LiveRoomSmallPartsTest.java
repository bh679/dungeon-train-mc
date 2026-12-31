package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.LiveRoomGates.Rider;
import games.brennan.dungeontrain.liveroom.LiveRoomGates.Verdict;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The gates, the backoff, the relay address and the match keys. */
class LiveRoomSmallPartsTest {

    private static final Rider ADULT = new Rider(false, true, false);
    private static final Rider KID = new Rider(true, true, false);
    private static final Rider NO_CONSENT = new Rider(false, false, false);
    private static final Rider FREE_PLAY = new Rider(false, true, true);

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
        assertEquals(Verdict.KID_MODE, LiveRoomGates.check(false, true, List.of(new Rider(true, false, false))));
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
    @DisplayName("one Free Play rider keeps the whole party solo: shared rooms are for Ranked worlds only")
    void freePlay() {
        assertEquals(Verdict.FREE_PLAY, LiveRoomGates.check(false, true, List.of(FREE_PLAY)));
        assertEquals(Verdict.FREE_PLAY, LiveRoomGates.check(false, true, List.of(ADULT, FREE_PLAY, ADULT)));
        assertFalse(Verdict.FREE_PLAY.allowed());
    }

    @Test
    @DisplayName("mixed parties: any one rider who fails a rule closes the gate for all, Free Play named first")
    void mixedParties() {
        assertEquals(Verdict.KID_MODE, LiveRoomGates.check(false, true, List.of(ADULT, KID)));
        assertEquals(Verdict.NO_CONSENT, LiveRoomGates.check(false, true, List.of(ADULT, NO_CONSENT)));
        assertEquals(Verdict.FREE_PLAY, LiveRoomGates.check(false, true, List.of(KID, FREE_PLAY, NO_CONSENT)));
        assertEquals(Verdict.FREE_PLAY, LiveRoomGates.check(false, true, List.of(new Rider(true, false, true))));
        assertEquals(Verdict.KID_MODE, LiveRoomGates.check(false, true, List.of(NO_CONSENT, KID)));
        assertEquals(Verdict.OFF_RECORD_WORLD, LiveRoomGates.check(true, true, List.of(FREE_PLAY, KID)));
        assertEquals(Verdict.NO_RELAY, LiveRoomGates.check(false, false, List.of(FREE_PLAY)));
    }

    @Test
    @DisplayName("not knowing is a no")
    void unknownIsNotAllowed() {
        assertFalse(Verdict.UNKNOWN.allowed());
        assertFalse(Verdict.UNKNOWN.why().isEmpty());
    }

    @Test
    @DisplayName("a look's carriage comes from one place, read once when the lookup is made")
    void strength() {
        assertEquals(40, LiveRoomStrength.carriage(40).now());
        LiveRoomRequest request = new LiveRoomRequest("garden", "abc123", StubRelay.FIT, LiveRoomStrength.carriage(40),
            List.of(UUID.randomUUID()), "t", false, () -> true);
        assertEquals(40, request.strength().now());
        assertFalse(request.toString().contains("t,"));
    }


    @Test
    @DisplayName("the room key ignores the room's name; the build key is the low 32 bits of the packet code hash")
    void keys() {
        List<UUID> party = List.of(UUID.randomUUID(), UUID.randomUUID());
        LiveRoomRequest request = new LiveRoomRequest("garden", "bf62e4849ed8", StubRelay.FIT, LiveRoomStrength.carriage(40), party, "t", false, () -> true);
        assertEquals(request.roomKey(), new LiveRoomRequest("garden", "zzz", StubRelay.FIT, LiveRoomStrength.carriage(7), List.of(), "u", false, () -> true).roomKey());
        assertEquals(request.roomKey(), new LiveRoomRequest("library", "bf62e4849ed8", StubRelay.FIT, LiveRoomStrength.carriage(40), party, "t", true, () -> true).roomKey(),
            "any room can be joined: the name is not in the key");
        assertEquals(StubRelay.FIT.key(), request.roomKey());
        assertNotEquals(request.roomKey(), new LiveRoomRequest("garden", "bf62e4849ed8", new LiveRoomFit(9, 7, 8, 1), LiveRoomStrength.carriage(40), party, "t", false, () -> true).roomKey());
        assertEquals(0xe4849ed8, request.buildKey());
        assertEquals(0xabc123, new LiveRoomRequest("garden", "abc123", StubRelay.FIT, LiveRoomStrength.carriage(40), party, "t", false, () -> true).buildKey());
        assertNotEquals(request.buildKey(), new LiveRoomRequest("garden", "bf62e4849ed9", StubRelay.FIT, LiveRoomStrength.carriage(40), party, "t", false, () -> true).buildKey());
        assertEquals("not hex".hashCode(), new LiveRoomRequest("garden", "not hex", StubRelay.FIT, LiveRoomStrength.carriage(40), party, "t", false, () -> true).buildKey());
        assertEquals(2, request.partySize());
    }

    @Test
    @DisplayName("a request's text form never shows its ticket")
    void ticketStaysOutOfText() {
        String text = new LiveRoomRequest("garden", "abc123", StubRelay.FIT, LiveRoomStrength.carriage(40), List.of(), "dtr1.secret.signature", false, () -> true).toString();
        assertFalse(text.contains("secret"), text);
        assertTrue(text.contains("garden"), text);
    }

    @Test
    @DisplayName("a ticket is the relay's kind of text or it is nothing")
    void tickets() {
        assertEquals(Optional.of("dtr1.abc-_.def"), LiveRoomTicket.usable("  dtr1.abc-_.def\n"));
        for (String bad : new String[] {null, "", "   ", "abc.def", "dtr1.has space", "dtr1.caf\u00e9", "dtr1." + "x".repeat(600)}) {
            assertEquals(Optional.empty(), LiveRoomTicket.usable(bad), String.valueOf(bad));
        }
    }

    @Test
    @DisplayName("the size key: same size and same blocks are equal, any one part different is not")
    void sizeKey() {
        LiveRoomFit fit = new LiveRoomFit(9, 7, 7, 0x1234_5678);
        assertEquals(fit.key(), new LiveRoomFit(9, 7, 7, 0x1234_5678).key());
        assertNotEquals(fit.key(), new LiveRoomFit(10, 7, 7, 0x1234_5678).key(), "length");
        assertNotEquals(fit.key(), new LiveRoomFit(9, 8, 7, 0x1234_5678).key(), "width");
        assertNotEquals(fit.key(), new LiveRoomFit(9, 7, 8, 0x1234_5678).key(), "height");
        assertNotEquals(fit.key(), new LiveRoomFit(9, 7, 7, 0x1234_5679).key(), "block list");
        assertNotEquals(fit.key(), new LiveRoomFit(7, 9, 7, 0x1234_5678).key(), "length and width swapped");
        assertNotEquals(new LiveRoomFit(7, 7, 9, 1).key(), new LiveRoomFit(7, 9, 7, 1).key(), "width and height swapped");
        // Pinned: this number is what two builds must agree on, so a change here stops old and new pairing.
        assertEquals(0xca68c0f2, new LiveRoomFit(9, 7, 7, 1).key());
    }

    @Test
    @DisplayName("the block list number: order handed in does not matter; a block, a property or a value more does")
    void blockListHash() {
        String stone = LiveRoomBlockList.line("minecraft:stone", java.util.Map.of());
        String stairs = LiveRoomBlockList.line("minecraft:oak_stairs",
            java.util.Map.of("half", List.of("top", "bottom"), "facing", List.of("north", "south")));
        assertEquals("minecraft:stone[]", stone);
        assertEquals("minecraft:oak_stairs[facing=north,south;half=top,bottom]", stairs, "properties in name order");
        int both = LiveRoomBlockList.hash(List.of(stone, stairs));
        assertEquals(both, LiveRoomBlockList.hash(List.of(stairs, stone)));
        assertNotEquals(both, LiveRoomBlockList.hash(List.of(stone)));
        assertNotEquals(both, LiveRoomBlockList.hash(List.of(stone, stairs, LiveRoomBlockList.line("othermod:lamp", java.util.Map.of()))));
        assertNotEquals(both, LiveRoomBlockList.hash(List.of(stone, LiveRoomBlockList.line("minecraft:oak_stairs",
            java.util.Map.of("half", List.of("top", "bottom"), "facing", List.of("north", "south", "east"))))), "one value more");
        assertNotEquals(both, LiveRoomBlockList.hash(List.of(stone, LiveRoomBlockList.line("minecraft:oak_stairs",
            java.util.Map.of("half", List.of("top", "bottom"), "facing", List.of("north", "south"), "waterlogged", List.of("true", "false"))))),
            "one property more");
        assertNotEquals(LiveRoomBlockList.hash(List.of("ab", "c")), LiveRoomBlockList.hash(List.of("a", "bc")), "lines do not run together");
    }
}
