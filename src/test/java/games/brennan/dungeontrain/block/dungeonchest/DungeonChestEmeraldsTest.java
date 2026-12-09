package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChestEmeraldsTest {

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

    private static List<ItemStack> full(int size) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < size; i++) out.add(new ItemStack(Items.DIRT, 64));
        return out;
    }

    /** Emeralds held, in the bank, on the cursor and in the inventory. */
    private static long total(DungeonChestEmeralds.Result r) {
        long n = r.bank() + (r.carried().is(Items.EMERALD) ? r.carried().getCount() : 0);
        for (ItemStack s : r.main()) if (s.is(Items.EMERALD)) n += s.getCount();
        return n;
    }

    @Test
    void depositBanksTheWholeStackPastAnyStackSize() {
        var r = DungeonChestEmeralds.deposit(Integer.MAX_VALUE, new ItemStack(Items.EMERALD, 64), empty(36));
        assertEquals(Integer.MAX_VALUE + 64L, r.bank());
        assertTrue(r.carried().isEmpty());
    }

    @Test
    void depositRefusesEverythingButEmeralds() {
        var r = DungeonChestEmeralds.deposit(10, new ItemStack(Items.DIAMOND, 3), empty(36));
        assertEquals(10, r.bank());
        assertEquals(3, r.carried().getCount());
        assertFalse(DungeonChestEmeralds.banks(new ItemStack(Items.EMERALD_BLOCK)));
    }

    @Test
    void clickTakesOneOntoTheCursor() {
        var r = DungeonChestEmeralds.takeOne(5, ItemStack.EMPTY, empty(36));
        assertEquals(4, r.bank());
        assertEquals(1, r.carried().getCount());
        var again = DungeonChestEmeralds.takeOne(r.bank(), r.carried(), r.main());
        assertEquals(3, again.bank());
        assertEquals(2, again.carried().getCount());
        var none = DungeonChestEmeralds.takeOne(0, ItemStack.EMPTY, empty(36));
        assertTrue(none.carried().isEmpty());
        var holdingOther = DungeonChestEmeralds.takeOne(5, new ItemStack(Items.DIRT), empty(36));
        assertEquals(5, holdingOther.bank());
    }

    @Test
    void shiftClickTakesOneStackAndShiftDoubleClickFillsTheInventory() {
        var stack = DungeonChestEmeralds.takeStacks(1000, 1, ItemStack.EMPTY, empty(36));
        assertEquals(936, stack.bank());
        assertEquals(64, stack.main().get(0).getCount());
        assertEquals(1000, total(stack));

        List<ItemStack> main = full(36);
        main.set(5, ItemStack.EMPTY);
        main.set(9, ItemStack.EMPTY);
        var all = DungeonChestEmeralds.takeAll(1000, ItemStack.EMPTY, main);
        assertEquals(1000 - 128, all.bank(), "two empty slots: two stacks, the rest stays banked");
        assertEquals(1000, total(all));
    }

    @Test
    void takingFromASmallBankTakesWhatThereIs() {
        var r = DungeonChestEmeralds.takeAll(10, ItemStack.EMPTY, empty(36));
        assertEquals(0, r.bank());
        assertEquals(10, r.main().get(0).getCount());
    }

    @Test
    void movesNeverChangeTheirInputs() {
        List<ItemStack> main = empty(36);
        ItemStack cursor = new ItemStack(Items.EMERALD, 3);
        DungeonChestEmeralds.takeAll(100, cursor, main);
        DungeonChestEmeralds.deposit(100, cursor, main);
        assertTrue(main.get(0).isEmpty());
        assertEquals(3, cursor.getCount());
    }
}
