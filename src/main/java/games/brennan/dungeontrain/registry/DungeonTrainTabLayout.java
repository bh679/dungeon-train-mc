package games.brennan.dungeontrain.registry;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;

import java.util.ArrayList;
import java.util.List;

/**
 * How the Dungeon Train creative tab is laid out: each group starts at the left edge of a row, with
 * blank slots between the parts of a group, as the Stage Blocks tab does
 * ({@link games.brennan.dungeontrain.block.stage.StageBlocksTabLayout}).
 *
 * <p>This tab's contents vary (optional mods, potions that may be missing, perk items), so the rows
 * are not a fixed list of names: the tab records them as it builds ({@link Rows}), and the creative
 * screen pads its item list from that record ({@code mixin.client.CreativeStageBlocksLayoutMixin}).
 * A tab's own contents cannot hold blanks; the screen's list can.</p>
 */
public final class DungeonTrainTabLayout {

    /** Slots per row of the creative item grid. */
    public static final int COLUMNS = 9;

    /** The last build's rows: true is an item, false a blank slot. Written on the thread that builds. */
    private static volatile List<List<Boolean>> lastRows = List.of();

    private DungeonTrainTabLayout() {}

    /** Records rows while passing every item on to the tab's {@code output}. */
    public static final class Rows {
        private final CreativeModeTab.Output output;
        private final List<List<Boolean>> rows = new ArrayList<>();
        private List<Boolean> current = new ArrayList<>();

        public Rows(CreativeModeTab.Output output) {
            this.output = output;
        }

        /** Start a new row (a no-op on an empty one). */
        public Rows row() {
            if (!current.isEmpty()) rows.add(List.copyOf(current));
            current = new ArrayList<>();
            return this;
        }

        public Rows add(ItemLike item) {
            return add(new ItemStack(item));
        }

        public Rows add(ItemStack stack) {
            if (stack.isEmpty()) return this;
            if (current.size() == COLUMNS) row();
            output.accept(stack);
            current.add(true);
            return this;
        }

        /** Another mod's item, skipped when that mod is not loaded. */
        public Rows addIfPresent(Item item) {
            return item == net.minecraft.world.item.Items.AIR ? this : add(item);
        }

        /** A blank slot, unless the row is still empty or already ends in one. */
        public Rows gap() {
            if (current.isEmpty() || !current.get(current.size() - 1) || current.size() == COLUMNS) return this;
            current.add(false);
            return this;
        }

        /** Publish the rows for the screen to pad by. */
        public void finish() {
            row();
            List<List<Boolean>> trimmed = new ArrayList<>();
            for (List<Boolean> r : rows) {
                int end = r.size();
                while (end > 0 && !r.get(end - 1)) end--;
                if (end > 0) trimmed.add(List.copyOf(r.subList(0, end)));
            }
            lastRows = List.copyOf(trimmed);
        }
    }

    /**
     * {@code items} spread over the last recorded rows, {@code blank} in every gap and at the end of
     * each short row. Unchanged when the count does not match those rows, so a list is never
     * mis-aligned.
     */
    public static <T> List<T> padded(List<T> items, T blank) {
        return padded(lastRows, items, blank);
    }

    static <T> List<T> padded(List<List<Boolean>> rows, List<T> items, T blank) {
        int count = 0;
        for (List<Boolean> r : rows) for (boolean filled : r) if (filled) count++;
        if (count != items.size()) return items;
        List<T> out = new ArrayList<>(rows.size() * COLUMNS);
        int next = 0;
        for (List<Boolean> r : rows) {
            for (int i = 0; i < COLUMNS; i++) {
                out.add(i < r.size() && r.get(i) ? items.get(next++) : blank);
            }
        }
        return out;
    }
}
