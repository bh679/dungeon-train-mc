package games.brennan.dungeontrain.archivebot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The synced state byte is a contract with the renderer: fixed values, unknown bytes read as IDLE. */
class ArchiveBotStateTest {

    @Test
    void bytesAreFixed() {
        assertEquals(0, ArchiveBotState.IDLE.id());
        assertEquals(1, ArchiveBotState.WALKING.id());
        assertEquals(2, ArchiveBotState.SCANNING.id());
        assertEquals(3, ArchiveBotState.RECEIVING.id());
        assertEquals(4, ArchiveBotState.INTERACT.id());
        assertEquals(5, ArchiveBotState.ERROR.id());
        assertEquals(6, ArchiveBotState.THINKING.id());
    }

    @Test
    void roundTripsAndUnknownIsIdle() {
        for (ArchiveBotState s : ArchiveBotState.values()) assertEquals(s, ArchiveBotState.byId(s.id()));
        assertEquals(ArchiveBotState.IDLE, ArchiveBotState.byId((byte) 42));
        assertEquals(ArchiveBotState.IDLE, ArchiveBotState.byId((byte) -1));
    }
}
