package games.brennan.dungeontrain.archivebot.archive;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * What an Archive Bot asks a player for in exchange for one print: {@code amount} of one item, with
 * {@code have} handed in so far. One request per player, the same at every bot; a new one is rolled as
 * soon as it is met. Immutable.
 *
 * @param item   item id, e.g. {@code minecraft:paper}; empty for "no request yet"
 * @param amount how many the bot wants
 * @param have   how many have been handed in towards it
 */
public record ArchivePrintRequest(String item, int amount, int have) {

    public static final ArchivePrintRequest NONE = new ArchivePrintRequest("", 0, 0);

    /** One kind of request: the item and how many the bot may ask for (inclusive). */
    public record Kind(Item item, int min, int max) {
        public String id() {
            return BuiltInRegistries.ITEM.getKey(item).toString();
        }
    }

    /** Every request a bot can make; one is picked at random, then an amount in its range. */
    public static final List<Kind> KINDS = List.of(
        new Kind(Items.BOOK, 20, 64),
        new Kind(Items.WRITTEN_BOOK, 8, 16),
        new Kind(Items.WRITABLE_BOOK, 4, 12),
        new Kind(Items.INK_SAC, 3, 12),
        new Kind(Items.GLOW_INK_SAC, 1, 3),
        new Kind(Items.PAPER, 32, 128),
        new Kind(Items.LEATHER, 32, 128));

    public ArchivePrintRequest {
        item = item == null ? "" : item;
        amount = Math.max(0, amount);
        have = Math.max(0, Math.min(have, amount));
    }

    public static ArchivePrintRequest roll(RandomSource random) {
        Kind k = KINDS.get(random.nextInt(KINDS.size()));
        return new ArchivePrintRequest(k.id(), k.min() + random.nextInt(k.max() - k.min() + 1), 0);
    }

    /** True for an item some request could ask for. */
    public static boolean isRequestable(ItemStack stack) {
        for (Kind k : KINDS) if (stack.is(k.item())) return true;
        return false;
    }

    /** A request this version understands: a known kind and an amount in its range. */
    public boolean valid() {
        for (Kind k : KINDS) {
            if (k.id().equals(item)) return amount >= k.min() && amount <= k.max();
        }
        return false;
    }

    public boolean wants(ItemStack stack) {
        if (!valid() || stack.isEmpty()) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return item.equals(id.toString());
    }

    public int remaining() {
        return amount - have;
    }

    public boolean met() {
        return valid() && have >= amount;
    }

    /** {@code n} more handed in (capped at the amount). */
    public ArchivePrintRequest withAdded(int n) {
        return n <= 0 ? this : new ArchivePrintRequest(item, amount, have + n);
    }
}
