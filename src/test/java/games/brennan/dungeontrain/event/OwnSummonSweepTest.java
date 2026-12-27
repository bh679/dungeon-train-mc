package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnSummonSweepTest {

    private static final UUID ME = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SOMEONE_ELSE = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void myOwnMobIsSpared() {
        assertTrue(OwnSummonSweep.isOwn(ME, UUID.fromString(ME.toString())));
    }

    @Test
    void someoneElsesMobIsSwept() {
        assertFalse(OwnSummonSweep.isOwn(ME, SOMEONE_ELSE));
    }

    @Test
    void aMobNobodyOwnsIsSwept() {
        assertFalse(OwnSummonSweep.isOwn(ME, null));
    }
}
