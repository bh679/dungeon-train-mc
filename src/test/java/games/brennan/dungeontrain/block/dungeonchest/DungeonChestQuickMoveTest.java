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
    private static final Range BACKPACK = new Range(85, 193, false);

    @Test
    void emeraldSlotKeepsItsNumberAndTheBackpackComesLast() {
        assertEquals(48, DungeonChestQuickMove.EMERALD);
        assertEquals(49, DungeonChestQuickMove.MORE_SETS);
        assertEquals(85, DungeonChestQuickMove.BACKPACK_START);
        assertEquals(193, SLOTS);
    }

    @Test
    void chestAndEmeraldsGoToTheInventoryThenTheBackpack() {
        for (int index : new int[] {0, 11, DungeonChestQuickMove.EMERALD, 49, 84}) {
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
        for (int index : new int[] {85, 192}) {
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

    @Test
    void menuSlotsAndChestSlotsMatchUp() {
        int chest = 0;
        for (int index = 0; index < SLOTS; index++) {
            int slot = DungeonChestQuickMove.chestSlot(index);
            if (slot < 0) continue;
            assertEquals(chest++, slot);
            assertEquals(index, DungeonChestQuickMove.menuSlot(slot));
        }
        assertEquals(DungeonChestSlots.SIZE, chest);
    }

    @Test
    void theOpenSetIsFilledFirstAndOnlyOwnedSets() {
        List<Integer> one = DungeonChestQuickMove.depositOrder(0, 1);
        assertEquals(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11), one);
        assertEquals(one.size(), DungeonChestQuickMove.depositOrder(1, 1).size(), "a set still to buy takes nothing");
        assertFalse(DungeonChestQuickMove.depositOrder(1, 1).contains(12));
        List<Integer> second = DungeonChestQuickMove.depositOrder(1, 2);
        assertEquals(12, second.get(0));
        assertEquals(21, second.size());
        assertTrue(second.indexOf(9) < second.indexOf(0));
    }
}
