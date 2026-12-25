package games.brennan.dungeontrain.train.engine;

import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Which build an engine turns into a drifting one: its own carriage, or the whole Group carriage. */
class EngineConversionTest {

    private static final CarriageDims DIMS = new CarriageDims(9, 7, 7);
    private static final CarriageDims GROUP_BOX = new CarriageDims(27, 7, 7);
    private static final BlockPos RUN = new BlockPos(100, 64, 200);
    private static final int ANCHOR = 24;

    @AfterEach
    void forget() {
        EngineConversion.clear();
    }

    private static EngineConversion.Target targetFor(int slot) {
        return EngineConversion.target(EngineConversion.candidate(ANCHOR + slot), ANCHOR, slot, RUN, DIMS);
    }

    @Test
    void anEngineAnywhereInAGroupCarriageTakesTheWholeRun() {
        EngineConversion.rememberGroup(ANCHOR, 3, GROUP_BOX, "stone", "boxcarcenter");
        for (int slot = 0; slot < 3; slot++) {
            assertEquals(new EngineConversion.Target(ANCHOR, RUN, GROUP_BOX, "carriage_group"), targetFor(slot));
        }
        assertEquals("stone", EngineConversion.candidate(ANCHOR + 2).stageId());
        assertEquals("boxcarcenter", EngineConversion.candidate(ANCHOR + 2).variantId());
    }

    @Test
    void aGroupCarriageIsNotRememberedPastItsOwnRun() {
        EngineConversion.rememberGroup(ANCHOR, 3, GROUP_BOX, "stone", "cargo");
        assertNull(EngineConversion.candidate(ANCHOR - 1));
        assertNull(EngineConversion.candidate(ANCHOR + 3));
    }

    @Test
    void anOrdinaryCarriageTakesOnlyItself() {
        EngineConversion.remember(ANCHOR + 1, "stone", "windowed");
        assertEquals(new EngineConversion.Target(ANCHOR + 1, RUN.offset(9, 0, 0), DIMS, "carriage"), targetFor(1));
        assertNull(EngineConversion.candidate(ANCHOR));
    }

    @Test
    void anOrdinaryCarriageRememberedLaterReplacesTheGroupOne() {
        EngineConversion.rememberGroup(ANCHOR, 3, GROUP_BOX, "stone", "cargo");
        EngineConversion.remember(ANCHOR, "stone", "windowed");
        assertEquals("carriage", targetFor(0).kind());
    }
}
