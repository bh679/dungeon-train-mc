package games.brennan.dungeontrain.tribute;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TributeChestAccessTest {

    @Test
    void aLivingOwnerCanOnlyPutItemsIn() {
        assertEquals(TributeChestMenu.Mode.DEPOSIT, TributeChestAccess.aliveMode());
    }

    @Test
    void deathVisitWithAKitNeverLetsItemsOut() {
        assertEquals(TributeChestMenu.Mode.DEPOSIT, TributeChestAccess.visitMode(true, true));
        assertEquals(TributeChestMenu.Mode.LOOK, TributeChestAccess.visitMode(true, false));
    }

    @Test
    void deathVisitWithoutAKitIsFullAccess() {
        assertEquals(TributeChestMenu.Mode.FULL, TributeChestAccess.visitMode(false, true));
        assertEquals(TributeChestMenu.Mode.FULL, TributeChestAccess.visitMode(false, false));
    }
}
