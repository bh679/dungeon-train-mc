package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomShareToldTest {

    private static final String A = "a".repeat(32);
    private static final String B = "b".repeat(32);

    @Test
    void eachAccountIsToldItsOwnAnswer() {
        List<String> told = TributeRoomShareTold.with(List.of(), A, false);
        assertFalse(TributeRoomShareTold.needsTelling(told, A, false));
        assertTrue(TributeRoomShareTold.needsTelling(told, B, false), "a second account on the same folder still needs telling");
        assertFalse(TributeRoomShareTold.needsTelling(told, B, true), "never told: the relay shares by default");
    }

    @Test
    void aNewAnswerReplacesTheOld() {
        List<String> told = TributeRoomShareTold.with(TributeRoomShareTold.with(List.of(), A, false), A, true);
        assertEquals(List.of(A + "=true"), told);
        assertEquals(Optional.of(true), TributeRoomShareTold.told(told, A));
        assertEquals(Optional.empty(), TributeRoomShareTold.told(told, B));
    }

    @Test
    void theOldSingleAnswerIsTheFirstAccountsOnly() {
        List<String> seeded = TributeRoomShareTold.seeded(List.of(), A, false);
        assertEquals(List.of(A + "=false"), seeded);
        assertTrue(TributeRoomShareTold.needsTelling(TributeRoomShareTold.seeded(seeded, B, false), B, false));
    }
}
