package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.provenance.ItemProvenance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A listing's emerald price: one number of emeralds, beside or instead of the item ask. It shows in the
 * 8 slots as real stacks ({@link #stacks}: 596 = 64 blocks, 2 blocks, 2 emeralds) and the buyer pays it
 * there, in emeralds and emerald blocks mixed as they like (a block is 9). Only plain ones are money; a
 * renamed emerald is just an item. The Riding Trader's fee is separate: the seller pays it from the
 * inventory when listing, and it takes blocks too ({@link #plan}).
 *
 * <p>The relay's cap ({@code LIMITS.MAX_PRICE} in dp-relay market-validate.js) is {@link #MAX}, and it
 * knows plain emeralds by the same two hashes ({@link #EMERALD_HASH}, {@link #BLOCK_HASH}).</p>
 */
public final class EmeraldPrice {

    public static final int PER_BLOCK = 9;
    public static final int STACK = 64;
    /** Every one of the 8 slots a full stack of blocks. */
    public static final int MAX = 8 * STACK * PER_BLOCK;
    /**
     * {@code MarketWire.componentHash} of a plain emerald and a plain emerald block: how a payment's
     * money is told from its items. dp-relay market-validate.js EMERALD_VALUE carries the same two.
     */
    public static final String EMERALD_HASH = "1381086560";
    public static final String BLOCK_HASH = "180575279";
    private static final String EMERALD_ID = "minecraft:emerald";
    private static final String BLOCK_ID = "minecraft:emerald_block";

    private EmeraldPrice() {}

    /**
     * A plain emerald or emerald block: no name, lore or other component. DT's first-holder history
     * ({@link ItemProvenance#TAG}) doesn't count, as in {@code MarketWire.componentHash}.
     */
    public static boolean isPlain(ItemStack s) {
        if (s == null || s.isEmpty() || !(s.is(Items.EMERALD) || s.is(Items.EMERALD_BLOCK))) return false;
        var patch = s.getComponentsPatch();
        if (patch.isEmpty()) return true;
        if (patch.size() != 1) return false;
        var data = patch.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return false;
        var tag = data.get().copyTag();
        return tag.getAllKeys().stream().allMatch(ItemProvenance.TAG::equals);
    }

    /** What a stack is worth in emeralds: its count, nine times for blocks; 0 for anything else. */
    public static int valueOf(ItemStack s) {
        if (!isPlain(s)) return 0;
        return s.is(Items.EMERALD_BLOCK) ? s.getCount() * PER_BLOCK : s.getCount();
    }

    public static int clamp(long price) {
        return (int) Math.max(0, Math.min(MAX, price));
    }

    /** Blocks shown for {@code price}: none up to a stack, else every whole block. */
    public static int blocksShown(int price) {
        return price > STACK ? price / PER_BLOCK : 0;
    }

    /** Loose emeralds shown for {@code price}: all of it up to a stack, else what is left after the blocks. */
    public static int looseShown(int price) {
        return price > STACK ? price % PER_BLOCK : Math.max(0, price);
    }

    /** {@code price} as real stacks: blocks in stacks of 64, then the loose emeralds. */
    public static List<ItemStack> stacks(int price) {
        List<ItemStack> out = new ArrayList<>();
        int blocks = blocksShown(price);
        while (blocks > 0) {
            int n = Math.min(STACK, blocks);
            out.add(new ItemStack(Items.EMERALD_BLOCK, n));
            blocks -= n;
        }
        int loose = looseShown(price);
        while (loose > 0) {
            int n = Math.min(STACK, loose);
            out.add(new ItemStack(Items.EMERALD, n));
            loose -= n;
        }
        return out;
    }

    /** What a payment row (item id, component hash, count) is worth in emeralds; 0 when it isn't money. */
    public static long moneyValue(String id, String hash, int count) {
        if (EMERALD_ID.equals(id) && EMERALD_HASH.equals(hash)) return count;
        if (BLOCK_ID.equals(id) && BLOCK_HASH.equals(hash)) return (long) count * PER_BLOCK;
        return 0;
    }

    /** {@code price} as ask display rows ({@code id, count, hash, name}) in {@link #stacks} order. */
    public static List<com.google.gson.JsonObject> rows(int price) {
        List<com.google.gson.JsonObject> out = new ArrayList<>();
        for (ItemStack s : stacks(price)) {
            boolean block = s.is(Items.EMERALD_BLOCK);
            com.google.gson.JsonObject r = new com.google.gson.JsonObject();
            r.addProperty("id", block ? BLOCK_ID : EMERALD_ID);
            r.addProperty("count", s.getCount());
            r.addProperty("hash", block ? BLOCK_HASH : EMERALD_HASH);
            r.addProperty("name", block ? "Block of Emerald" : "Emerald");
            r.addProperty("key", block ? "block.minecraft.emerald_block" : "item.minecraft.emerald");
            out.add(r);
        }
        return out;
    }

    /** The biggest price up to {@code price} whose {@link #stacks} fit in {@code slots} slots. */
    public static int fitting(int price, int slots) {
        if (slots <= 0 || price <= 0) return 0;
        int p = Math.min(clamp(price), slots * STACK * PER_BLOCK);
        if (stacks(p).size() > slots) p -= p % PER_BLOCK; // drop the loose emeralds: whole blocks fit
        return stacks(p).size() <= slots ? p : 0;
    }

    /** How a payment comes out of an inventory: blocks and loose emeralds taken, and the change given back. */
    public record Take(int blocks, int loose, int change) {}

    /**
     * Pay {@code price} from {@code blocksHave} blocks and {@code looseHave} loose emeralds: whole blocks
     * first, then loose emeralds, breaking one more block (change back) only when the loose ones run out.
     * Null when the two together aren't enough.
     */
    @Nullable
    public static Take plan(int blocksHave, int looseHave, int price) {
        if (price <= 0) return new Take(0, 0, 0);
        if ((long) blocksHave * PER_BLOCK + looseHave < price) return null;
        int blocks = Math.min(blocksHave, price / PER_BLOCK);
        int need = price - blocks * PER_BLOCK;
        int loose = Math.min(looseHave, need);
        need -= loose;
        int change = 0;
        if (need > 0) {
            int more = (need + PER_BLOCK - 1) / PER_BLOCK;
            blocks += more;
            change = more * PER_BLOCK - need;
        }
        return new Take(blocks, loose, change);
    }

    /** The emeralds a list of stacks is worth (plain emeralds and blocks only). */
    public static long valueOf(Iterable<ItemStack> stacks) {
        long n = 0;
        for (ItemStack s : stacks) n += valueOf(s);
        return n;
    }
}
