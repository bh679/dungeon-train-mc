package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What sets cost and when the next one shows. */
class DungeonChestSetsTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static List<ItemStack> filled(int set, int columns) {
        List<ItemStack> out = new ArrayList<>(Collections.nCopies(DungeonChestSlots.SIZE, ItemStack.EMPTY));
        for (int i = 0; i < columns; i++) out.set(DungeonChestSlots.index(set, i), new ItemStack(Items.STICK));
        return out;
    }

    private static final List<ItemStack> EMPTY = List.copyOf(Collections.nCopies(DungeonChestSlots.SIZE, ItemStack.EMPTY));

    @Test
    void theNextSetShowsWhenTheLastIsFullOrTheBankCoversIt() {
        assertEquals(1, DungeonChestSets.shown(1, 1, EMPTY, 249));
        assertEquals(2, DungeonChestSets.shown(1, 1, EMPTY, 250));
        assertEquals(1, DungeonChestSets.shown(1, 1, filled(0, 8), 0));
        assertEquals(2, DungeonChestSets.shown(1, 1, filled(0, 9), 0));
        assertEquals(2, DungeonChestSets.shown(2, 2, filled(0, 9), 999), "the last set owned is the one to fill");
        assertEquals(3, DungeonChestSets.shown(2, 2, filled(1, 9), 0));
    }

    @Test
    void onlyOneMoreEverShowsAndItStays() {
        assertEquals(2, DungeonChestSets.shown(1, 1, filled(0, 9), 1_000_000));
        assertEquals(2, DungeonChestSets.shown(1, 2, EMPTY, 0));
        assertEquals(2, DungeonChestSets.shown(1, 5, EMPTY, 0));
        assertEquals(5, DungeonChestSets.shown(5, 5, EMPTY, 1_000_000));
    }

    @Test
    void aSetIsBoughtOnlyWhenShownAndCovered() {
        long[] prices = {0, 250, 1_000, 15_000, 150_000};
        for (int owned = 1; owned < DungeonChestSets.MAX; owned++) {
            assertEquals(prices[owned], DungeonChestSets.price(owned));
            assertTrue(DungeonChestSets.canBuy(owned, owned + 1, prices[owned]));
            assertFalse(DungeonChestSets.canBuy(owned, owned + 1, prices[owned] - 1));
            assertFalse(DungeonChestSets.canBuy(owned, owned, prices[owned]));
        }
        assertFalse(DungeonChestSets.canBuy(5, 5, Long.MAX_VALUE));
    }

    @Test
    void buyingSavesFirstOnlyForEmeraldsNotYetInTheFile() {
        assertFalse(DungeonChestMenu.savesBeforeBuying(false, 300, 300));
        assertFalse(DungeonChestMenu.savesBeforeBuying(false, 200, 300), "taken out since: still paid for from the file");
        assertTrue(DungeonChestMenu.savesBeforeBuying(false, 301, 300));
        assertTrue(DungeonChestMenu.savesBeforeBuying(true, 300, 300));
    }
}
