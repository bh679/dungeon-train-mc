package games.brennan.dungeontrain.echo;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whose photo an echo's journal takes ({@link RemoteEchoEncounters#takesPhoto}). */
class EchoPhotoOwnerTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    private static EchoEncounter asked() {
        EchoEncounter enc = new EchoEncounter(UUID.randomUUID(), null, OTHER, "Source", OWNER, 3, 0L, null);
        enc.lastPhotoRequestTick = 40L;
        return enc;
    }

    @Test
    void onlyTheEchosOwnPlayerMaySendIt() {
        assertTrue(RemoteEchoEncounters.takesPhoto(asked(), OWNER));
        assertFalse(RemoteEchoEncounters.takesPhoto(asked(), OTHER));
    }

    @Test
    void aPhotoNobodyAskedForIsNotTaken() {
        EchoEncounter enc = asked();
        enc.lastPhotoRequestTick = Long.MIN_VALUE;
        assertFalse(RemoteEchoEncounters.takesPhoto(enc, OWNER));
    }

    @Test
    void theFirstPhotoStays() {
        EchoEncounter enc = asked();
        enc.photo = new byte[] {1};
        assertFalse(RemoteEchoEncounters.takesPhoto(enc, OWNER));
    }
}
