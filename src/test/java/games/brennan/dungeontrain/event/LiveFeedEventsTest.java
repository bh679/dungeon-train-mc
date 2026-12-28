package games.brennan.dungeontrain.event;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The camcorder is consumed only when the feed is taken from the wearer. */
final class LiveFeedEventsTest {

    @Test
    @DisplayName("taking it off and death burn the camcorder; another streamer turns it into a TV; a failed start or a logout keeps it")
    void whichExitsBurn() {
        assertTrue(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.REMOVED));
        assertFalse(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.REPLACED));
        assertTrue(LiveFeedEvents.becomesTv(LiveFeedEvents.Exit.REPLACED));
        assertTrue(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.DIED));
        assertFalse(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.CUT_OFF));
        assertTrue(LiveFeedEvents.becomesTv(LiveFeedEvents.Exit.CUT_OFF));
        assertFalse(LiveFeedEvents.becomesTv(LiveFeedEvents.Exit.REMOVED));
        assertTrue(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.DISABLED));
        assertTrue(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.FREE_PLAY));
        assertTrue(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.MODERATED));
        assertTrue(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.BANNED));
        assertFalse(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.LEFT));
        assertFalse(LiveFeedEvents.burnsOn(LiveFeedEvents.Exit.FAILED));
    }

    @Test
    @DisplayName("a takeover demotes only the streamer the relay named; the other streamer here keeps going")
    void takeoverDemotesOnlyTheNamedStreamer() {
        UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();
        java.util.Map<UUID, String> two = new java.util.LinkedHashMap<>();
        two.put(alice, "Alice");
        two.put(bob, "Bob");
        assertEquals(java.util.Set.of(bob), LiveFeedEvents.demoted(two, "Bob"));
        assertEquals(java.util.Set.of(alice), LiveFeedEvents.demoted(two, "aLiCe"));
    }

    @Test
    @DisplayName("no name (a free or second channel) or a name not streaming here demotes nobody")
    void noNameDemotesNobody() {
        UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();
        java.util.Map<UUID, String> two = java.util.Map.of(alice, "Alice", bob, "Bob");
        assertEquals(java.util.Set.of(), LiveFeedEvents.demoted(two, ""));
        assertEquals(java.util.Set.of(), LiveFeedEvents.demoted(two, null));
        assertEquals(java.util.Set.of(), LiveFeedEvents.demoted(two, "Carol"));
        assertEquals(java.util.Set.of(), LiveFeedEvents.demoted(java.util.Map.of(), "Bob"));
    }

    @Test
    @DisplayName("Free Play can't go live on a live build; dev builds stay exempt for testing")
    void freePlayBlocksStreaming() {
        assertTrue(LiveFeedEvents.streamBlocked(false, true));
        assertFalse(LiveFeedEvents.streamBlocked(false, false));
        assertFalse(LiveFeedEvents.streamBlocked(true, true));
        assertFalse(LiveFeedEvents.streamBlocked(true, false));
    }

    @Test
    @DisplayName("the line says why: taken off, a TV now the next streamer has it, or the generic flare")
    void burnLineSaysWhy() {
        assertEquals("chat.dungeontrain.live.burns_removed", LiveFeedEvents.burnLineKey(LiveFeedEvents.Exit.REMOVED));
        assertEquals("chat.dungeontrain.live.becomes_tv_next_streamer", LiveFeedEvents.burnLineKey(LiveFeedEvents.Exit.REPLACED));
        assertEquals("chat.dungeontrain.live.becomes_tv_next_streamer", LiveFeedEvents.burnLineKey(LiveFeedEvents.Exit.CUT_OFF));
        assertEquals("chat.dungeontrain.live.headpiece_burns", LiveFeedEvents.burnLineKey(LiveFeedEvents.Exit.DIED));
        assertEquals("chat.dungeontrain.live.headpiece_burns", LiveFeedEvents.burnLineKey(LiveFeedEvents.Exit.FREE_PLAY));
        assertEquals("chat.dungeontrain.live.headpiece_burns", LiveFeedEvents.burnLineKey(LiveFeedEvents.Exit.DISABLED));
        assertEquals("chat.dungeontrain.live.burns_moderated", LiveFeedEvents.burnLineKey(LiveFeedEvents.Exit.MODERATED));
        assertEquals("chat.dungeontrain.live.burns_banned", LiveFeedEvents.burnLineKey(LiveFeedEvents.Exit.BANNED));
    }

    @Test
    @DisplayName("losing the channel names who took it; an unknown taker or the streamer's own name keeps the plain line")
    void takenLineNamesTheTaker() {
        assertEquals(Component.translatable("chat.dungeontrain.live.becomes_tv_taken_by", "Dev2"), LiveFeedEvents.takenLine("Dev", "Dev2"));
        Component plain = Component.translatable("chat.dungeontrain.live.becomes_tv_next_streamer");
        assertEquals(plain, LiveFeedEvents.takenLine("Dev", ""));
        assertEquals(plain, LiveFeedEvents.takenLine("Dev", " "));
        assertEquals(plain, LiveFeedEvents.takenLine("Dev", null));
        assertEquals(plain, LiveFeedEvents.takenLine("Dev", "dev"));
    }

    @Test
    @DisplayName("internet off on the consent card refuses the Live Eye; an unsynced or granted player goes on")
    void internetGate() {
        assertTrue(LiveFeedEvents.needsInternet(true, false));
        assertFalse(LiveFeedEvents.needsInternet(true, true));
        // Login sync not landed yet: let it start, the client checks its own consent.
        assertFalse(LiveFeedEvents.needsInternet(false, false));
    }
}
