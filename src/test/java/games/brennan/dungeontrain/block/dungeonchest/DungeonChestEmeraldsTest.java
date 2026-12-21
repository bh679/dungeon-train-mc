package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChestEmeraldsTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** The bank plus what came out, in emeralds. */
    private static long worth(DungeonChestEmeralds.Taken t) {
        long out = t.out().is(Items.EMERALD_BLOCK)
            ? (long) t.out().getCount() * DungeonChestEmeralds.EMERALDS_PER_BLOCK
            : t.out().getCount();
        return t.bank() + out;
    }

    @Test
    void aStackOrLessComesOutAsEmeralds() {
        var one = DungeonChestEmeralds.take(1000, 1);
        assertTrue(one.out().is(Items.EMERALD));
        assertEquals(1, one.out().getCount());
        assertEquals(999, one.bank());

        var stack = DungeonChestEmeralds.take(1000, 64);
        assertTrue(stack.out().is(Items.EMERALD));
        assertEquals(64, stack.out().getCount());
        assertEquals(936, stack.bank());
    }

    @Test
    void moreThanAStackComesOutAsEmeraldBlocks() {
        var half = DungeonChestEmeralds.take(200, 100);
        assertTrue(half.out().is(Items.EMERALD_BLOCK));
        assertEquals(11, half.out().getCount(), "100 emeralds pay for 11 blocks");
        assertEquals(200 - 99, half.bank(), "the odd emerald stays banked");
        assertEquals(200, worth(half));
    }

    @Test
    void emeraldBlocksStopAtAStack() {
        var all = DungeonChestEmeralds.take(30_000, 30_000);
        assertTrue(all.out().is(Items.EMERALD_BLOCK));
        assertEquals(64, all.out().getCount());
        assertEquals(30_000 - 64 * 9, all.bank());
        assertEquals(30_000, worth(all));
    }

    @Test
    void blocksTakenAndPutBackLeaveTheSameCount() {
        var t = DungeonChestEmeralds.take(1000, 1000);
        assertEquals(1000, t.bank() + DungeonChestEmeralds.worth(t.out()));
    }

    @Test
    void theBankHoldsMoreThanAnyInt() {
        long huge = Integer.MAX_VALUE * 3L;
        var t = DungeonChestEmeralds.take(huge, Integer.MAX_VALUE);
        assertEquals(64, t.out().getCount());
        assertEquals(huge, worth(t));
    }

    @Test
    void takingFromASmallOrEmptyBankTakesWhatThereIs() {
        var small = DungeonChestEmeralds.take(10, 64);
        assertEquals(10, small.out().getCount());
        assertEquals(0, small.bank());
        assertTrue(DungeonChestEmeralds.take(0, 5).out().isEmpty());
    }

    @Test
    void onlyEmeraldsAndTheirBlocksBank() {
        assertTrue(DungeonChestEmeralds.banks(new ItemStack(Items.EMERALD, 64)));
        assertTrue(DungeonChestEmeralds.banks(new ItemStack(Items.EMERALD_BLOCK)));
        assertFalse(DungeonChestEmeralds.banks(new ItemStack(Items.DIAMOND)));
        assertFalse(DungeonChestEmeralds.banks(new ItemStack(Items.DIAMOND_BLOCK)));
        assertFalse(DungeonChestEmeralds.banks(ItemStack.EMPTY));
    }

    @Test
    void aBlockIsWorthNineEmeralds() {
        assertEquals(64, DungeonChestEmeralds.worth(new ItemStack(Items.EMERALD, 64)));
        assertEquals(9, DungeonChestEmeralds.worth(new ItemStack(Items.EMERALD_BLOCK)));
        assertEquals(576, DungeonChestEmeralds.worth(new ItemStack(Items.EMERALD_BLOCK, 64)));
        assertEquals(0, DungeonChestEmeralds.worth(new ItemStack(Items.DIAMOND_BLOCK, 64)));
    }
}
