package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.block.dungeonchest.DungeonChestQuickMove.Range;
import games.brennan.ediblebackpacks.menu.BackpackLayout;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChestQuickMoveTest {

    private static final int SLOTS = DungeonChestQuickMove.BACKPACK_START + BackpackLayout.MAX_SLOTS;
    private static final Range BACKPACK = new Range(49, 157, false);

    @Test
    void emeraldSlotKeepsItsNumberAndTheBackpackComesLast() {
        assertEquals(48, DungeonChestQuickMove.EMERALD);
        assertEquals(49, DungeonChestQuickMove.BACKPACK_START);
        assertEquals(157, SLOTS);
    }

    @Test
    void chestAndEmeraldsGoToTheInventoryThenTheBackpack() {
        for (int index : new int[] {0, 11, DungeonChestQuickMove.EMERALD}) {
            assertFalse(DungeonChestQuickMove.depositsFirst(index));
            assertEquals(List.of(new Range(12, 48, true), BACKPACK), DungeonChestQuickMove.ranges(index, SLOTS));
        }
    }

    @Test
    void inventoryGoesToTheChestThenTheBackpack() {
        for (int index : new int[] {12, 47}) {
            assertTrue(DungeonChestQuickMove.depositsFirst(index));
            assertEquals(List.of(BACKPACK), DungeonChestQuickMove.ranges(index, SLOTS));
        }
    }

    @Test
    void backpackGoesToTheChestThenTheInventory() {
        for (int index : new int[] {49, 156}) {
            assertTrue(DungeonChestQuickMove.depositsFirst(index));
            assertEquals(List.of(new Range(12, 48, false)), DungeonChestQuickMove.ranges(index, SLOTS));
        }
    }

    @Test
    void noRangeHoldsTheEmeraldSlotOrTheSlotItself() {
        for (int index = 0; index < SLOTS; index++) {
            for (Range to : DungeonChestQuickMove.ranges(index, SLOTS)) {
                assertFalse(to.start() <= DungeonChestQuickMove.EMERALD && DungeonChestQuickMove.EMERALD < to.end());
                assertFalse(to.start() <= index && index < to.end());
            }
        }
    }
}
