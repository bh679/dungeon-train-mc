package games.brennan.dungeontrain.tribute.stash;

import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class StashOfferTest {

    private static final int SWORD_SLOT = 4, TRIAL_KEY_SLOT = DungeonChestSlots.FIRST_KEY_SLOT;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static List<ItemStack> empty() {
        return Collections.nCopies(DungeonChestSlots.SIZE, ItemStack.EMPTY);
    }

    private static List<ItemStack> holding(int slot, ItemStack stack) {
        List<ItemStack> out = new ArrayList<>(empty());
        out.set(slot, stack);
        return out;
    }

    private static List<ItemStack> of(Item... items) {
        List<ItemStack> out = new ArrayList<>();
        for (Item item : items) out.add(new ItemStack(item));
        return out;
    }

    @Test
    @DisplayName("an empty chest asks about any gear, key or emerald, and nothing else")
    void emptyChest() {
        for (Item item : List.of(Items.IRON_SWORD, Items.STONE_PICKAXE, Items.GOLDEN_BOOTS, Items.TRIAL_KEY, Items.EMERALD)) {
            assertTrue(StashOffer.shouldAsk(empty(), 0, of(item)), item.toString());
        }
        assertFalse(StashOffer.shouldAsk(empty(), 0, of(Items.DIRT, Items.BREAD, Items.ELYTRA)));
        assertFalse(StashOffer.shouldAsk(empty(), 0, List.of()));
    }

    @Test
    @DisplayName("a chest with something in it asks about keys and emeralds only")
    void stockedChest() {
        List<ItemStack> kept = holding(SWORD_SLOT, new ItemStack(Items.IRON_SWORD));
        assertFalse(StashOffer.shouldAsk(kept, 0, of(Items.DIAMOND_SWORD, Items.IRON_HELMET)));
        assertTrue(StashOffer.shouldAsk(kept, 0, of(Items.EMERALD)));
        assertTrue(StashOffer.shouldAsk(kept, 0, of(Items.TRIAL_KEY)));
        assertFalse(StashOffer.shouldAsk(empty(), 5, of(Items.DIAMOND_SWORD)), "banked emeralds count as not empty");
    }

    @Test
    @DisplayName("a key the chest has no room for is not asked about")
    void fullKeySlot() {
        ItemStack stack = new ItemStack(Items.TRIAL_KEY);
        assertTrue(StashOffer.shouldAsk(holding(TRIAL_KEY_SLOT, stack.copyWithCount(stack.getMaxStackSize() - 1)), 0, of(Items.TRIAL_KEY)));
        assertFalse(StashOffer.shouldAsk(holding(TRIAL_KEY_SLOT, stack.copyWithCount(stack.getMaxStackSize())), 0, of(Items.TRIAL_KEY)));
    }

    @Test
    @DisplayName("with little room the most wanted are shown, in chest order")
    void fitting() {
        int oneRow = StashOffer.LABEL_H + StashOffer.SLOT + StashOffer.GROUP_GAP;
        List<Integer> groups = List.of(0, 0, 0, 1, 1);
        assertEquals(List.of(0, 1, 2, 3, 4), StashOffer.fitting(groups, List.of(4, 3, 2, 1, 0), new StashOffer.Room(3, 2 * oneRow)));
        assertEquals(List.of(3, 4), StashOffer.fitting(groups, List.of(4, 3, 2, 1, 0), new StashOffer.Room(3, oneRow)));
        assertEquals(List.of(1, 2, 4), StashOffer.fitting(groups, List.of(4, 2, 1, 3, 0), new StashOffer.Room(2, 2 * oneRow))
            .stream().filter(i -> i != 3).toList());
        assertEquals(List.of(), StashOffer.fitting(groups, List.of(0, 1, 2, 3, 4), new StashOffer.Room(3, 0)));
    }

    @Test
    @DisplayName("items move on the stash screen only when leaving the first ever run")
    void firstEverRun() {
        assertTrue(StashOffer.isFirstEverRun(0, false), "abandoned before any death");
        assertTrue(StashOffer.isFirstEverRun(1, true), "died: this run already counted");
        assertFalse(StashOffer.isFirstEverRun(1, false), "abandoned the second run");
        assertFalse(StashOffer.isFirstEverRun(2, true), "died in the second run");
    }

    @Test
    @DisplayName("only items on you or in the Ender Chest ask; the Tribute Chest and room chests are kept anyway")
    void asksOnlyForItemsAtRisk() {
        List<ItemStack> outside = of(Items.EMERALD, Items.IRON_SWORD);
        for (StashSources.Source kept : List.of(StashSources.Source.TRIBUTE_CHEST, StashSources.Source.OTHER_CHESTS)) {
            assertFalse(StashOffer.shouldAsk(empty(), 0, List.of(kept, kept), outside), kept.toString());
        }
        for (StashSources.Source atRisk : List.of(StashSources.Source.ON_YOU, StashSources.Source.ENDER_CHEST)) {
            assertTrue(StashOffer.shouldAsk(empty(), 0, List.of(StashSources.Source.OTHER_CHESTS, atRisk), outside), atRisk.toString());
        }
        assertFalse(StashOffer.shouldAsk(empty(), 0, List.of(StashSources.Source.OTHER_CHESTS, StashSources.Source.ON_YOU),
            of(Items.EMERALD, Items.DIRT)), "only dirt on you");
    }
}
