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
    void swapTradesArmourAndHotbarGear() {
        List<ItemStack> chest = empty(DungeonChestSlots.SIZE);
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
        assertTrue(r.chest().get(9).is(Items.TRIAL_KEY), "the key slots are left alone");
        assertEquals(7, total(r));
    }

    @Test
    void movesNeverChangeTheirInputs() {
        List<ItemStack> chest = empty(DungeonChestSlots.SIZE);
        chest.set(4, of(Items.IRON_SWORD));
        List<ItemStack> main = empty(36);
        DungeonChestMoves.swap(chest, empty(4), main);
        assertTrue(chest.get(4).is(Items.IRON_SWORD));
        assertTrue(main.get(0).isEmpty());
    }
}
