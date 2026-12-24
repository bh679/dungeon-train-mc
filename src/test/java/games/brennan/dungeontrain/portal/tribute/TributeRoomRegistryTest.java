package games.brennan.dungeontrain.portal.tribute;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomRegistryTest {

    private static final String OWNER = "0123456789abcdef0123456789abcdef";

    @AfterEach
    void forget() {
        TributeRoomRegistry.clear();
    }

    @Test
    void ownerSurvivesTheServerStopping() {
        TributeRoomRegistry.noteOwner(12, OWNER);
        Map<Integer, String> saved = Map.of(12, OWNER);
        TributeRoomRegistry.clear();
        assertEquals(OWNER, TributeRoomRegistry.ownerFor(12, null, saved::get),
            "a room recalled after a restart is still its owner's");
    }

    @Test
    void savedOwnerIsKeptForTheRestOfTheSession() {
        assertEquals(OWNER, TributeRoomRegistry.ownerFor(12, null, key -> OWNER));
        assertEquals(OWNER, TributeRoomRegistry.ownerFor(12, null, key -> null));
    }

    @Test
    void thisSessionsOwnerComesBeforeTheSavedOne() {
        TributeRoomRegistry.noteOwner(12, OWNER);
        assertEquals(OWNER, TributeRoomRegistry.ownerFor(12, null, key -> "somebodyelse"));
    }

    @Test
    void aStrangersRoomIsTheStrangers() {
        TributeRoomRegistry.noteOwner(12, OWNER);
        assertEquals("stranger", TributeRoomRegistry.ownerFor(12, "stranger", key -> OWNER));
    }

    @Test
    void nobodyRecordedIsNobody() {
        assertNull(TributeRoomRegistry.ownerFor(12, null, key -> null));
        assertNull(TributeRoomRegistry.ownerFor(12, null, key -> ""));
        assertNull(TributeRoomRegistry.ownerFor(13, null, Map.of(12, OWNER)::get), "another pair's owner is not this one's");
    }
}
