package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The Dungeon Chest's emerald slot: a count with no limit, shown and clicked like a normal slot. Emeralds go
 * in whole, however many; a take of a stack or less comes out as emeralds, a bigger one as diamond blocks
 * ({@link #EMERALDS_PER_BLOCK} emeralds each, at most {@link #STACK} blocks), the rest staying banked. Blocks
 * of emerald go in too, as the {@link #EMERALDS_PER_BLOCK} emeralds each is made of.
 *
 * <p>Pure functions; each returns a fresh {@link Taken}. Nothing is made or lost: the bank plus what came out,
 * counted in emeralds, is the same before and after.</p>
 */
public final class DungeonChestEmeralds {

    /** A stack: the most emeralds, or diamond blocks, one take gives. */
    public static final int STACK = 64;
    /** What one diamond block costs from the bank, and what one block of emerald adds to it. */
    public static final int EMERALDS_PER_BLOCK = 9;

    /** The bank after a take, and what came out of it. */
    public record Taken(long bank, ItemStack out) {}

    private DungeonChestEmeralds() {}

    /**
     * Whether {@code stack} can be banked: emeralds or blocks of them, but not hacked ones, whose flag would be
     * lost in the count and come back out clean.
     */
    public static boolean banks(ItemStack stack) {
        return (stack.is(Items.EMERALD) || stack.is(Items.EMERALD_BLOCK)) && !HackedItem.isHacked(stack);
    }

    /** How many emeralds {@code stack} adds to the bank, 0 if it can't be banked. */
    public static int worth(ItemStack stack) {
        if (!banks(stack)) return 0;
        return stack.is(Items.EMERALD_BLOCK) ? stack.getCount() * EMERALDS_PER_BLOCK : stack.getCount();
    }

    /**
     * Takes {@code amount} emeralds' worth from {@code bank}: up to a stack as emeralds; more than a stack as
     * diamond blocks, as many as the amount pays for, at most a stack of them.
     */
    public static Taken take(long bank, int amount) {
        long want = Math.min(amount, bank);
        if (want <= 0) return new Taken(Math.max(bank, 0), ItemStack.EMPTY);
        if (want <= STACK) return new Taken(bank - want, new ItemStack(Items.EMERALD, (int) want));
        int blocks = (int) Math.min(STACK, want / EMERALDS_PER_BLOCK);
        return new Taken(bank - (long) blocks * EMERALDS_PER_BLOCK, new ItemStack(Items.DIAMOND_BLOCK, blocks));
    }
}
