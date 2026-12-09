package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChestMovesTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static List<ItemStack> empty(int size) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < size; i++) out.add(ItemStack.EMPTY);
        return out;
    }

    private static ItemStack of(Item item) {
        return new ItemStack(item);
    }

    /** Every item, counted across all three places: nothing may be made or lost. */
    private static int total(DungeonChestMoves.Result r) {
        int n = 0;
        for (List<ItemStack> list : List.of(r.chest(), r.worn(), r.main())) {
            for (ItemStack s : list) n += s.getCount();
        }
        return n;
    }

    @Test
    void takeAllWearsArmourIntoEmptySlotsAndPacksTheRest() {
        List<ItemStack> chest = empty(10);
        chest.set(0, of(Items.DIAMOND_HELMET));
        chest.set(3, of(Items.IRON_BOOTS));
        chest.set(4, of(Items.IRON_SWORD));
        chest.set(9, new ItemStack(Items.TRIAL_KEY, 3));
        List<ItemStack> worn = empty(4);
        worn.set(3, of(Items.LEATHER_BOOTS));
        List<ItemStack> main = empty(36);
        main.set(5, new ItemStack(Items.TRIAL_KEY, 2));

        DungeonChestMoves.Result r = DungeonChestMoves.takeAll(chest, worn, main);

        assertTrue(r.worn().get(0).is(Items.DIAMOND_HELMET));
        assertTrue(r.worn().get(3).is(Items.LEATHER_BOOTS), "worn boots stay on");
        assertTrue(r.main().get(0).is(Items.IRON_BOOTS), "chest boots go to the inventory instead");
        assertEquals(5, r.main().get(5).getCount(), "keys stack onto keys");
        for (ItemStack s : r.chest()) assertTrue(s.isEmpty());
        assertEquals(1 + 1 + 1 + 3 + 1 + 2, total(r));
    }

    @Test
    void takeAllLeavesWhatDoesNotFit() {
        List<ItemStack> chest = empty(10);
        chest.set(4, of(Items.IRON_SWORD));
        List<ItemStack> main = empty(36);
        for (int i = 0; i < 36; i++) main.set(i, new ItemStack(Items.STONE, 64));
        DungeonChestMoves.Result r = DungeonChestMoves.takeAll(chest, empty(4), main);
        assertTrue(r.chest().get(4).is(Items.IRON_SWORD));
    }

    @Test
    void storeAllPutsAwayArmourWeaponsToolsAndKeys() {
        List<ItemStack> worn = empty(4);
        worn.set(1, of(Items.IRON_CHESTPLATE));
        List<ItemStack> main = empty(36);
        main.set(0, of(Items.DIAMOND_SWORD));
        main.set(1, of(Items.BOW));
        main.set(2, of(Items.SHIELD));
        main.set(3, of(Items.IRON_PICKAXE));
        main.set(4, of(Items.BREAD));
        main.set(20, new ItemStack(Items.OMINOUS_TRIAL_KEY, 2));

        DungeonChestMoves.Result r = DungeonChestMoves.storeAll(empty(10), worn, main);

        assertTrue(r.chest().get(1).is(Items.IRON_CHESTPLATE));
        assertTrue(r.worn().get(1).isEmpty());
        assertTrue(r.chest().get(4).is(Items.DIAMOND_SWORD));
        assertTrue(r.chest().get(5).is(Items.BOW));
        assertTrue(r.main().get(2).is(Items.SHIELD), "only two weapon slots");
        assertTrue(r.chest().get(6).is(Items.IRON_PICKAXE));
        assertTrue(r.main().get(4).is(Items.BREAD));
        assertEquals(2, r.chest().get(9).getCount());
    }

    @Test
    void storeAllLeavesFilledSlotsAlone() {
        List<ItemStack> chest = empty(10);
        chest.set(6, of(Items.STONE_PICKAXE));
        List<ItemStack> main = empty(36);
        main.set(0, of(Items.DIAMOND_PICKAXE));
        DungeonChestMoves.Result r = DungeonChestMoves.storeAll(chest, empty(4), main);
        assertTrue(r.chest().get(6).is(Items.STONE_PICKAXE));
        assertTrue(r.main().get(0).is(Items.DIAMOND_PICKAXE));
    }

    @Test
    void swapTradesArmourAndHotbarGear() {
        List<ItemStack> chest = empty(10);
        chest.set(0, of(Items.NETHERITE_HELMET));
        chest.set(4, of(Items.DIAMOND_SWORD));
        chest.set(7, of(Items.DIAMOND_SHOVEL));
        chest.set(9, of(Items.TRIAL_KEY));
        List<ItemStack> worn = empty(4);
        worn.set(0, of(Items.IRON_HELMET));
        List<ItemStack> main = empty(36);
        main.set(0, of(Items.STONE_SWORD));
        main.set(1, of(Items.BREAD));

        DungeonChestMoves.Result r = DungeonChestMoves.swap(chest, worn, main);

        assertTrue(r.worn().get(0).is(Items.NETHERITE_HELMET));
        assertTrue(r.chest().get(0).is(Items.IRON_HELMET));
        assertTrue(r.main().get(0).is(Items.DIAMOND_SWORD));
        assertTrue(r.chest().get(4).is(Items.STONE_SWORD));
        assertTrue(r.main().get(1).is(Items.BREAD));
        assertTrue(r.main().get(2).is(Items.DIAMOND_SHOVEL), "no shovel held: it goes to an empty hotbar slot");
        assertTrue(r.chest().get(9).is(Items.TRIAL_KEY), "the key slot is left alone");
        assertEquals(7, total(r));
    }

    @Test
    void movesNeverChangeTheirInputs() {
        List<ItemStack> chest = empty(10);
        chest.set(4, of(Items.IRON_SWORD));
        List<ItemStack> main = empty(36);
        DungeonChestMoves.takeAll(chest, empty(4), main);
        assertTrue(chest.get(4).is(Items.IRON_SWORD));
        assertTrue(main.get(0).isEmpty());
    }
}
