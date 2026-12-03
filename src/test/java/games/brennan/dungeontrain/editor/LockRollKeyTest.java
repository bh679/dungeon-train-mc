package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.train.HalfCarriageSelection;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Half pair's second half rolls its lock groups at the first half's key, and nothing else. */
final class LockRollKeyTest {

    private static final long SEED = 0x5EEDL;
    private static final int ANCHOR = 40;
    private static final int GROUP = 3;
    private static final int LAST = ANCHOR + GROUP - 1;
    private static final int[] WEIGHTS = {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1};

    @Test
    @DisplayName("Without a scope the key is the input")
    void noScopeIsIdentity() {
        assertFalse(LockRollKey.isOpen());
        assertEquals(SEED, LockRollKey.seed(3, SEED, LAST));
        assertEquals(LAST, LockRollKey.index(3, SEED, LAST));
    }

    @Test
    @DisplayName("Under the pair scope, every lock group of the second half picks as the first half's")
    void secondHalfLockGroupsMatchFirst() {
        int[] first = new int[64];
        int[] firstZero = new int[64];
        for (int lock = 1; lock < first.length; lock++) {
            first[lock] = CarriageVariantBlocks.pickIndexFromLockGroup(lock, SEED, ANCHOR, WEIGHTS);
            firstZero[lock] = CarriageVariantBlocks.pickIndexFromLockGroupAllowZero(lock, SEED, ANCHOR, WEIGHTS);
        }
        int differedBefore = 0;
        for (int lock = 1; lock < first.length; lock++) {
            if (CarriageVariantBlocks.pickIndexFromLockGroup(lock, SEED, LAST, WEIGHTS) != first[lock]) differedBefore++;
        }
        assertTrue(differedBefore > 0, "the halves must differ without the scope, or this test proves nothing");
        try (LockRollKey.Scope pair = HalfCarriageSelection.pairScope(SEED, ANCHOR, GROUP)) {
            for (int lock = 1; lock < first.length; lock++) {
                assertEquals(first[lock], CarriageVariantBlocks.pickIndexFromLockGroup(lock, SEED, LAST, WEIGHTS),
                    "lock group " + lock);
                assertEquals(firstZero[lock],
                    CarriageVariantBlocks.pickIndexFromLockGroupAllowZero(lock, SEED, LAST, WEIGHTS), "allow-zero " + lock);
            }
        }
        assertFalse(LockRollKey.isOpen(), "the scope must close");
    }

    @Test
    @DisplayName("Unlocked cells keep their own roll under the scope")
    void positionRollsUntouched() {
        BlockPos pos = new BlockPos(2, 1, 3);
        int outside = CarriageVariantBlocks.pickIndexFromWeightsAllowZero(pos, SEED, LAST, WEIGHTS);
        try (LockRollKey.Scope pair = HalfCarriageSelection.pairScope(SEED, ANCHOR, GROUP)) {
            assertEquals(outside, CarriageVariantBlocks.pickIndexFromWeightsAllowZero(pos, SEED, LAST, WEIGHTS));
            assertEquals(LAST, LockRollKey.index(0, SEED, LAST), "lock id 0 is never remapped");
        }
    }

    @Test
    @DisplayName("Only the mapped key moves; another seed or index is left alone")
    void onlyMappedKeyMoves() {
        try (LockRollKey.Scope pair = LockRollKey.open().map(7L, 2, 9L, 1)) {
            assertEquals(9L, LockRollKey.seed(5, 7L, 2));
            assertEquals(1, LockRollKey.index(5, 7L, 2));
            assertEquals(8L, LockRollKey.seed(5, 8L, 2));
            assertEquals(3, LockRollKey.index(5, 7L, 3));
        }
        assertFalse(LockRollKey.isOpen());
    }
}
