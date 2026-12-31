package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import games.brennan.dungeontrain.cheat.ServerTest;
import games.brennan.dungeontrain.liveroom.LiveRoomLookup.State;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The gates as the game asks them: {@link LiveRooms#lookup} on a world that must not look. */
class LiveRoomsGateTest {

    @AfterEach
    void liveWorldAgain() {
        ServerTest.setWorldForTests(false);
    }

    @Test
    @DisplayName("a Server Test world is answered solo, on the next tick, and no link is ever opened")
    void serverTestWorldNeverLooks() {
        ServerTest.setWorldForTests(true);
        List<State> heard = new ArrayList<>();
        LiveRoomLookup lookup = LiveRooms.lookup("garden", List::of, LiveRoomStrength.carriage(12), changed -> heard.add(changed.state()));

        assertEquals(State.SOLO, lookup.state());
        assertEquals(LiveRoomGates.Verdict.OFF_RECORD_WORLD.why(), lookup.reason());
        assertNull(lookup.session());
        assertEquals(List.of(), heard, "the listener never runs inside lookup");
        assertEquals("no link open", LiveRooms.status());

        LiveRooms.onServerTick(null);
        assertEquals(List.of(State.SOLO), heard);
        LiveRooms.onServerTick(null);
        assertEquals(List.of(State.SOLO), heard, "told once");
        lookup.cancel();
        assertEquals("no link open", LiveRooms.status());
        assertEquals(LiveRoomGates.Verdict.OFF_RECORD_WORLD, LiveRooms.gate(List.of()));
    }

    @Test
    @DisplayName("a live world with nobody aboard does not look either")
    void emptyTrainNeverLooks() {
        assertFalse(LiveRooms.gate(List.of()).allowed());
        LiveRoomLookup lookup = LiveRooms.lookup("garden", List::of, LiveRoomStrength.carriage(0), changed -> { });
        assertEquals(State.SOLO, lookup.state());
        assertEquals("no link open", LiveRooms.status());
        LiveRooms.onServerTick(null);
    }
}
