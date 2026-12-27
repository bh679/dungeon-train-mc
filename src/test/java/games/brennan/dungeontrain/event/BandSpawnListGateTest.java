package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.BandSpawnListGate.Rule;
import org.junit.jupiter.api.Test;

import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The band rules {@link BandSpawnListGate} applies at the spawn list and the late handlers repeat. */
class BandSpawnListGateTest {

    private static final BooleanSupplier YES = () -> true;
    private static final BooleanSupplier NO = () -> false;
    private static final BooleanSupplier NEVER_ASKED = () -> fail("asked outside the band");

    @Test
    void netherBandRefusesAmbientSpawns() {
        assertTrue(BandSpawnListGate.netherRefuses(true, NO, NO, NO));
    }

    @Test
    void netherBandKeepsItsLushCaves() {
        assertFalse(BandSpawnListGate.netherRefuses(true, YES, NO, NO));
    }

    @Test
    void netherBandKeepsADeeperDarkCoresOwnBiomes() {
        assertFalse(BandSpawnListGate.netherRefuses(true, NO, YES, NO));
    }

    @Test
    void netherBandKeepsAFortress() {
        assertFalse(BandSpawnListGate.netherRefuses(true, NO, NO, YES));
    }

    @Test
    void outsideTheNetherBandNothingIsRefusedOrLookedUp() {
        assertFalse(BandSpawnListGate.netherRefuses(false, NEVER_ASKED, NEVER_ASKED, NEVER_ASKED));
    }

    @Test
    void theStructureLookupIsSkippedOnceABiomeExempts() {
        assertFalse(BandSpawnListGate.netherRefuses(true, YES, NEVER_ASKED, NEVER_ASKED));
    }

    @Test
    void netherListKeepsOnlyTheMobsThatAlreadyGetThrough() {
        assertTrue(BandSpawnListGate.netherListKeeps(net.minecraft.world.entity.EntityType.STRIDER));
        assertTrue(BandSpawnListGate.netherListKeeps(net.minecraft.world.entity.EntityType.ZOMBIFIED_PIGLIN));
        assertFalse(BandSpawnListGate.netherListKeeps(net.minecraft.world.entity.EntityType.GHAST));
        assertFalse(BandSpawnListGate.netherListKeeps(net.minecraft.world.entity.EntityType.ZOMBIE));
    }

    @Test
    void endBandKeepsItsNativesEvenWhereOtherBandsMeetIt() {
        assertEquals(Rule.END_NATIVES, BandSpawnListGate.bandRule(true, NEVER_ASKED, NEVER_ASKED));
    }

    @Test
    void upsideDownBandRefusesEverything() {
        assertEquals(Rule.NOTHING, BandSpawnListGate.bandRule(false, YES, NO));
    }

    @Test
    void spheresBandRefusesEverything() {
        assertEquals(Rule.NOTHING, BandSpawnListGate.bandRule(false, NO, YES));
    }

    @Test
    void plainOverworldIsOpen() {
        assertEquals(Rule.OPEN, BandSpawnListGate.bandRule(false, NO, NO));
    }
}
