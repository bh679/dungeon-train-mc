package games.brennan.dungeontrain.tribute;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * What a player has put in their Tribute Chest this run and may still take back, by room key (a run can turn
 * Free Play, which opens another chest). Counted per item with its components, not per slot: what they put in
 * stacks with what was there before.
 *
 * <p>Kept on the player, not in the chest's file: it is saved and rolled back (a nap, a restored backup)
 * together with the inventory it answers for. The chest's own contents cap it ({@link TributeRunLedger}).</p>
 */
public record TributeRunDeposits(Map<String, List<Entry>> byKey) {

    /** {@code count} of one item; {@code item} is a single one of it. */
    public record Entry(ItemStack item, int count) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(in -> in.group(
            ItemStack.SINGLE_ITEM_CODEC.fieldOf("item").forGetter(Entry::item),
            Codec.INT.fieldOf("count").forGetter(Entry::count)
        ).apply(in, Entry::new));
    }

    public static final TributeRunDeposits NONE = new TributeRunDeposits(Map.of());

    public static final Codec<TributeRunDeposits> CODEC =
        Codec.unboundedMap(Codec.STRING, Entry.CODEC.listOf()).xmap(TributeRunDeposits::new, TributeRunDeposits::byKey);

    public TributeRunDeposits {
        byKey = Map.copyOf(byKey);
    }

    /** What was put in the chest under {@code key}. */
    public List<Entry> under(String key) {
        return byKey.getOrDefault(key, List.of());
    }

    /** A copy with each item under {@code key} passed through {@code map}, its count kept; itself when none changed. */
    public TributeRunDeposits mapped(String key, UnaryOperator<ItemStack> map) {
        List<Entry> was = under(key);
        List<Entry> now = was.stream().map(entry -> {
            ItemStack item = map.apply(entry.item());
            return item == entry.item() ? entry : new Entry(item, entry.count());
        }).toList();
        for (int i = 0; i < was.size(); i++) if (was.get(i) != now.get(i)) return with(key, now);
        return this;
    }

    /** A copy with {@code entries} as what was put in the chest under {@code key}. */
    public TributeRunDeposits with(String key, List<Entry> entries) {
        Map<String, List<Entry>> next = new HashMap<>(byKey);
        if (entries.isEmpty()) next.remove(key);
        else next.put(key, List.copyOf(entries));
        return new TributeRunDeposits(next);
    }
}
