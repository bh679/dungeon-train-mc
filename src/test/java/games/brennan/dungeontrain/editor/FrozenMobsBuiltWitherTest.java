package games.brennan.dungeontrain.editor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards {@link FrozenMobs#shouldFreezeBuilt}: only a wither just assembled from blocks, in editor
 * space, while Mobs is Blocks, is frozen as it joins the level.
 */
final class FrozenMobsBuiltWitherTest {

    private static final int BUILT = FrozenMobs.BUILT_WITHER_CHARGE_TICKS;

    @Test
    void builtInEditorSpaceWhileBlocksIsFrozen() {
        assertTrue(FrozenMobs.shouldFreezeBuilt(false, false, BUILT, true, true));
    }

    @Test
    void liveModeLeavesItVanilla() {
        assertFalse(FrozenMobs.shouldFreezeBuilt(false, false, BUILT, true, false));
    }

    @Test
    void outsideEditorSpaceLeavesItVanilla() {
        assertFalse(FrozenMobs.shouldFreezeBuilt(false, false, BUILT, false, true));
    }

    @Test
    void witherThatWasNotJustBuiltIsLeftAlone() {
        assertFalse(FrozenMobs.shouldFreezeBuilt(false, false, 0, true, true));
        assertFalse(FrozenMobs.shouldFreezeBuilt(false, false, BUILT - 1, true, true));
    }

    @Test
    void savedOrAlreadyFrozenWitherIsLeftAlone() {
        assertFalse(FrozenMobs.shouldFreezeBuilt(true, false, BUILT, true, true));
        assertFalse(FrozenMobs.shouldFreezeBuilt(false, true, BUILT, true, true));
    }
}
